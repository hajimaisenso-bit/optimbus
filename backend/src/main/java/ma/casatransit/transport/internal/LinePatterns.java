package ma.casatransit.transport.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.stream.Collectors;
import org.onebusaway.gtfs.model.ShapePoint;
import org.onebusaway.gtfs.model.Stop;
import org.onebusaway.gtfs.model.StopTime;
import org.onebusaway.gtfs.model.Trip;
import org.onebusaway.gtfs.serialization.GtfsReader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
class LinePatterns {
    record Occurrence(String id, int sequence, String name, Double lat, Double lon, int pickup, int dropoff) {}
    private record Key(String route, String direction, String destination, String shape, List<Occurrence> stops) {}
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    LinePatterns(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc = jdbc; this.json = json; }

    void store(UUID version, GtfsReader reader) {
        var entities = reader.getEntityStore();
        var shapes = entities.getAllEntitiesForType(ShapePoint.class).stream()
            .sorted(Comparator.comparingInt(ShapePoint::getSequence))
            .collect(Collectors.groupingBy(p -> p.getShapeId().getId()));
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM transport.route_pattern WHERE network_version_id=?)",
                Boolean.class, version))) {
            refreshMissingShapes(version, shapes);
            return;
        }
        var times = entities.getAllEntitiesForType(StopTime.class).stream().filter(t -> t.getTrip().getRoute().getType() == 3)
            .collect(Collectors.groupingBy(StopTime::getTrip));
        Map<Key, UUID> patterns = new HashMap<>();
        Map<String, UUID> trips = new HashMap<>();
        for (var entry : times.entrySet()) {
            Trip trip = entry.getKey();
            var rows = entry.getValue();
            rows.sort(Comparator.comparingInt(StopTime::getStopSequence));
            var stops = new ArrayList<Occurrence>(rows.size());
            for (var row : rows) {
                var location = row.getStop();
                stops.add(new Occurrence(location.getId().getId(), stops.size() + 1, location.getName(),
                    location instanceof Stop s && s.isLatSet() ? s.getLat() : null,
                    location instanceof Stop s && s.isLonSet() ? s.getLon() : null, row.getPickupType(), row.getDropOffType()));
            }
            if (stops.size() < 2) continue;
            var key = new Key(trip.getRoute().getId().getId(), trip.getDirectionId(), trip.getTripHeadsign(),
                trip.getShapeId() == null ? null : trip.getShapeId().getId(), stops);
            UUID pattern = patterns.computeIfAbsent(key, k -> {
                String stopIdsCsv = k.stops().stream().map(Occurrence::id).collect(Collectors.joining(","));
                String spec = "pattern:" + k.route() + "|" + (k.direction() == null ? "" : k.direction()) + "|"
                    + (k.destination() == null ? "" : k.destination()) + "|" + (k.shape() == null ? "" : k.shape())
                    + "|" + stopIdsCsv;
                UUID id = UUID.nameUUIDFromBytes(spec.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                var points = shapes.get(k.shape());
                var geometry = checkedCoordinates(k.stops(), points);
                jdbc.update("INSERT INTO transport.route_pattern VALUES (?,?,?,?,?,?,cast(? AS jsonb),cast(? AS jsonb)) ON CONFLICT (id) DO NOTHING",
                    id, version, k.route(), k.direction(), k.destination(), k.shape(), encode(k.stops()),
                    geometry == null ? null : encode(geometry));
                return id;
            });
            trips.put(trip.getId().getId(), pattern);
        }
        jdbc.batchUpdate("INSERT INTO transport.pattern_trip VALUES (?,?,?) ON CONFLICT DO NOTHING", trips.entrySet(), 512, (ps, trip) -> {
            ps.setObject(1, version); ps.setString(2, trip.getKey()); ps.setObject(3, trip.getValue());
        });
    }

    private void refreshMissingShapes(UUID version, Map<String, List<ShapePoint>> shapes) {
        record Missing(UUID id, String shape, List<Occurrence> stops) {}
        var missing = jdbc.query("""
            SELECT id,shape_id,stops FROM transport.route_pattern
            WHERE network_version_id=? AND coordinates IS NULL AND shape_id IS NOT NULL
            """, (rs, row) -> {
                try {
                    return new Missing(rs.getObject(1, UUID.class), rs.getString(2),
                        json.readerForListOf(Occurrence.class).readValue(rs.getString(3)));
                } catch (JsonProcessingException invalid) {
                    throw new java.sql.SQLException("Invalid stored stop occurrences", invalid);
                }
            }, version);
        for (var pattern : missing) {
            var coordinates = checkedCoordinates(pattern.stops(), shapes.get(pattern.shape()));
            if (coordinates != null) jdbc.update("UPDATE transport.route_pattern SET coordinates=cast(? AS jsonb) WHERE id=?",
                encode(coordinates), pattern.id());
        }
    }

    // Anchor occurrences in traversal order against real line segments, including sparsely sampled shapes.
    private List<double[]> checkedCoordinates(List<Occurrence> stops, List<ShapePoint> points) {
        if (points == null || points.size() < 2) return null;
        int segment = 0;
        double fraction = 0;
        for (var stop : stops) {
            if (stop.lat() == null || stop.lon() == null) return null;
            double lonScale = Math.cos(Math.toRadians(stop.lat()));
            while (segment < points.size() - 1) {
                var start = points.get(segment);
                var end = points.get(segment + 1);
                double x = (start.getLon() - stop.lon()) * lonScale;
                double y = start.getLat() - stop.lat();
                double dx = (end.getLon() - start.getLon()) * lonScale;
                double dy = end.getLat() - start.getLat();
                double squaredLength = dx * dx + dy * dy;
                double projected = squaredLength == 0 ? fraction : -(x * dx + y * dy) / squaredLength;
                double candidate = Math.clamp(projected, fraction, 1);
                if (111320 * Math.hypot(x + candidate * dx, y + candidate * dy) <= 100) {
                    fraction = candidate;
                    break;
                }
                segment++;
                fraction = 0;
            }
            if (segment == points.size() - 1) return null;
        }
        return points.stream().map(p -> new double[]{p.getLon(), p.getLat()}).toList();
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException invalid) { throw new IllegalArgumentException("Invalid route pattern", invalid); }
    }
}
