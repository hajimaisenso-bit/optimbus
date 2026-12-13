package ma.casatransit.simulation.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class PilotReleases {
    record Release(UUID scenarioVersionId, UUID planVersionId, UUID networkVersionId, String snapshotSha256) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final boolean enabled;
    private final JsonNode profile;

    PilotReleases(JdbcTemplate jdbc, ObjectMapper json,
                  @Value("${app.simulation.release-enabled:false}") boolean enabled) throws IOException {
        this.jdbc = jdbc;
        this.json = json;
        this.enabled = enabled;
        try (var input = new ClassPathResource("contracts/pilot-73b-profile.json").getInputStream()) {
            profile = json.readTree(input);
        }
    }

    @Transactional
    public Release publish(UUID actor, UUID plan) {
        if (!enabled) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Local pilot publication is disabled");
        if (plan == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Plan ID required");
        UUID scenario = UUID.fromString(profile.get("scenarioVersionId").asText());
        UUID network = jdbc.query("""
            SELECT np.network_version_id FROM scheduling.imported_plan np
            JOIN transport.network_version n ON n.id=np.network_version_id
            WHERE np.id=? AND n.source_sha=? FOR SHARE OF np,n
            """, (rs, row) -> rs.getObject(1, UUID.class), plan, profile.get("feedSha256").asText())
            .stream().findFirst().orElseThrow(() -> unqualified("The plan must use the qualified historical network"));

        ObjectNode manifest = json.createObjectNode().put("planVersionId", plan.toString())
            .put("networkVersionId", network.toString());
        manifest.set("profile", profile);
        ObjectNode bindings = manifest.putObject("patternBindings");
        var trips = profile.get("trips").fields();
        while (trips.hasNext()) {
            var trip = trips.next();
            JsonNode source = trip.getValue();
            var match = jdbc.query("""
                SELECT p.id, p.source_route_id, p.direction,
                       (SELECT jsonb_agg(s->>'id' ORDER BY ord) FROM jsonb_array_elements(p.stops)
                           WITH ORDINALITY AS elements(s,ord))::text AS stop_ids
                FROM scheduling.imported_trip t
                JOIN transport.pattern_trip pt ON pt.network_version_id=? AND pt.trip_id=t.source_id
                JOIN transport.route_pattern p ON p.id=pt.pattern_id
                WHERE t.plan_id=? AND t.source_id=? AND t.route_id=p.source_route_id
                      AND t.direction IS NOT DISTINCT FROM p.direction
                """, (rs, row) -> new String[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)},
                network, plan, source.get("sourceTripId").asText()).stream().findFirst()
                .orElseThrow(() -> unqualified("Missing verified pilot trip " + trip.getKey()));

            JsonNode stops = profile.get("patternStops").get(source.get("scientificPattern").asText());
            if (!source.get("line").asText().equals(match[1]) || !source.get("direction").asText().equals(match[2])
                    || !stops.toString().equals(readStops(match[3]).toString())) {
                throw unqualified("Pilot trip occurrence mapping changed: " + trip.getKey());
            }
            bindings.put(trip.getKey(), match[0]);
        }

        int created = jdbc.update("""
            INSERT INTO simulation.pilot_release(scenario_version_id,plan_version_id,service_date,seed,horizon_ms,
                snapshot_sha,manifest,approved_by)
            SELECT ?,?,?::date,?,?,encode(sha256(convert_to(value::text,'UTF8')),'hex'),value,?
            FROM (VALUES (?::jsonb)) source(value) ON CONFLICT (scenario_version_id) DO NOTHING
            """, scenario, plan, profile.get("serviceDate").asText(), profile.get("seed").intValue(),
            profile.get("horizonMs").longValue(), actor, manifest.toString());
        String hash = jdbc.query("""
            SELECT snapshot_sha FROM simulation.pilot_release
            WHERE scenario_version_id=? AND plan_version_id=? AND manifest=?::jsonb
            """, (rs, row) -> rs.getString(1), scenario, plan, manifest.toString()).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "This scenario already has a different release"));
        if (created == 1) {
            jdbc.update("""
                INSERT INTO identity.audit_entry(id,actor_user_id,action,outcome) VALUES (?,?,'PUBLISH_73B_RELEASE','SUCCESS')
                """, UUID.randomUUID(), actor);
        }
        return new Release(scenario, plan, network, hash);
    }

    private JsonNode readStops(String raw) {
        try {
            return raw == null ? json.nullNode() : json.readTree(raw);
        } catch (IOException invalid) {
            throw new IllegalStateException("Invalid stored pattern occurrences", invalid);
        }
    }

    private ResponseStatusException unqualified(String detail) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }
}
