package ma.casatransit.scheduling;

import java.time.LocalDate;
import java.util.UUID;
import org.onebusaway.gtfs.model.*;
import org.onebusaway.gtfs.model.calendar.ServiceDate;
import org.onebusaway.gtfs.serialization.GtfsReader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ImportedTimetables {
    private final JdbcTemplate jdbc;

    public ImportedTimetables(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public void store(UUID revision, GtfsReader reader) {
        UUID plan = UUID.randomUUID();
        if (jdbc.update("INSERT INTO scheduling.imported_plan VALUES (?,?) ON CONFLICT (network_version_id) DO NOTHING",
                plan, revision) == 0) return;
        var entities = reader.getEntityStore();
        for (var calendar : entities.getAllEntitiesForType(ServiceCalendar.class)) {
            int days = calendar.getMonday() + 2 * calendar.getTuesday() + 4 * calendar.getWednesday()
                + 8 * calendar.getThursday() + 16 * calendar.getFriday() + 32 * calendar.getSaturday() + 64 * calendar.getSunday();
            jdbc.update("INSERT INTO scheduling.service_calendar VALUES (?,?,?,?,?)", plan, calendar.getServiceId().getId(),
                date(calendar.getStartDate()), date(calendar.getEndDate()), days);
        }
        var exceptions = entities.getAllEntitiesForType(ServiceCalendarDate.class);
        for (String id : exceptions.stream().map(e -> e.getServiceId().getId()).distinct().toList()) {
            jdbc.update("INSERT INTO scheduling.service_calendar VALUES (?,?,NULL,NULL,0) ON CONFLICT DO NOTHING", plan, id);
        }
        jdbc.batchUpdate("INSERT INTO scheduling.service_exception VALUES (?,?,?,?)", exceptions, 512, (ps, e) -> {
            ps.setObject(1, plan);
            ps.setString(2, e.getServiceId().getId());
            ps.setObject(3, date(e.getDate()));
            ps.setBoolean(4, e.getExceptionType() == 1);
        });
        var trips = entities.getAllEntitiesForType(Trip.class).stream().filter(t -> t.getRoute().getType() == 3).toList();
        jdbc.batchUpdate("INSERT INTO scheduling.imported_trip VALUES (?,?,?,?,?,?,?)", trips, 512, (ps, trip) -> {
            ps.setObject(1, plan);
            ps.setString(2, trip.getId().getId());
            ps.setString(3, trip.getServiceId().getId());
            ps.setString(4, trip.getRoute().getId().getId());
            ps.setString(5, trip.getDirectionId());
            ps.setString(6, trip.getTripHeadsign());
            ps.setString(7, trip.getShapeId() == null ? null : trip.getShapeId().getId());
        });
        var times = entities.getAllEntitiesForType(StopTime.class).stream().filter(t -> t.getTrip().getRoute().getType() == 3).toList();
        jdbc.batchUpdate("INSERT INTO scheduling.imported_stop_time VALUES (?,?,?,?,?,?,?,?,?)", times, 1024, (ps, time) -> {
            ps.setObject(1, plan);
            ps.setString(2, time.getTrip().getId().getId());
            ps.setInt(3, time.getStopSequence());
            ps.setString(4, time.getStop().getId().getId());
            ps.setObject(5, time.isArrivalTimeSet() ? time.getArrivalTime() : null);
            ps.setObject(6, time.isDepartureTimeSet() ? time.getDepartureTime() : null);
            ps.setInt(7, time.getPickupType());
            ps.setInt(8, time.getDropOffType());
            ps.setObject(9, time.isTimepointSet() ? time.getTimepoint() : null);
        });
    }

    private static LocalDate date(ServiceDate date) {
        return LocalDate.of(date.getYear(), date.getMonth(), date.getDay());
    }
}
