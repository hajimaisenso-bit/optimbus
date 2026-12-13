package ma.casatransit.simulation.internal;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class PilotRunReservations {
    record StartRequest(String purpose, UUID planVersionId, UUID scenarioVersionId, LocalDate serviceDate,
                        Integer seed, Long horizonMs, String policyVersion, String paceMode) {}

    record RunView(UUID id, String purpose, UUID planVersionId, UUID scenarioVersionId, String status, long revision,
                   UUID attemptId, Long simTimeMs, long horizonMs, String policyVersion, String archiveStatus,
                   String validationStatus, UUID pendingCommandId, String failureCode) {}

    private record Reservation(RunView view, LocalDate serviceDate, int seed, String paceMode) {}

    private static final String RUN_VIEW = """
        SELECT r.id,r.plan_version_id,r.scenario_version_id,r.status,r.revision,a.id AS attempt_id,r.horizon_ms,
               CASE WHEN c.application_state='PENDING' AND c.status <> 'FAILED' THEN c.id END AS command_id,r.service_date,r.seed,r.pace_mode,a.sim_time_ms,a.failure_code, r.archive_failure, EXISTS(SELECT 1 FROM simulation.pilot_archive ar WHERE ar.run_id=r.id) AS archived
        FROM simulation.run r
        JOIN integration.pilot_start_command c ON c.run_id=r.id
        JOIN simulation.execution_attempt a ON a.id=c.attempt_id AND a.run_id=r.id
        """;

    private final JdbcTemplate jdbc;
    private final byte[] tokenKey;

    PilotRunReservations(JdbcTemplate jdbc, @Value("${app.simulation.attempt-token-key:}") String tokenKey) {
        this.jdbc = jdbc;
        this.tokenKey = tokenKey.getBytes(StandardCharsets.UTF_8);
    }

    @Transactional
    public RunView reserve(UUID actor, String idempotencyKey, StartRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128
                || request.planVersionId() == null || request.serviceDate() == null
                || request.seed() == null || request.seed() < 0 || request.horizonMs() == null
                || request.horizonMs() < 1 || request.horizonMs() > 9007199254740991L
                || !("FAST".equals(request.paceMode()) || "PACED".equals(request.paceMode()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid simulation request");
        }
        if (!"EXPERIMENTAL".equals(request.purpose()) || !"fixed".equals(request.policyVersion())
                || request.scenarioVersionId() == null) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Only reviewed fixed pilot scenarios are supported");
        }
        // The single slot serializes both reservations and a concurrent retry of the same request.
        UUID occupyingRun = jdbc.queryForObject("""
            SELECT run_id FROM simulation.execution_slot WHERE slot_key='SUMO' FOR UPDATE
            """, UUID.class);
        var existing = jdbc.query(RUN_VIEW + " WHERE r.requested_by=? AND r.idempotency_key=?",
            (rs, row) -> readReservation(rs), actor, idempotencyKey).stream().findFirst();
        if (existing.isPresent()) {
            Reservation previous = existing.get();
            if (!previous.view().planVersionId().equals(request.planVersionId())
                    || !previous.view().scenarioVersionId().equals(request.scenarioVersionId())
                    || !previous.serviceDate().equals(request.serviceDate())
                    || previous.seed() != request.seed()
                    || previous.view().horizonMs() != request.horizonMs()
                    || !previous.paceMode().equals(request.paceMode())) {
                throw conflict("IDEMPOTENCY_CONFLICT", "Idempotency key belongs to a different request");
            }
            return previous.view();
        }

        Boolean approved = jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM simulation.pilot_release WHERE scenario_version_id=? AND plan_version_id=?
                    AND service_date=? AND seed=? AND horizon_ms=?
                    AND COALESCE(manifest #>> '{profile,paceMode}',?)=?)
            """, Boolean.class, request.scenarioVersionId(), request.planVersionId(), request.serviceDate(),
            request.seed(), request.horizonMs(), request.paceMode(), request.paceMode());
        if (!Boolean.TRUE.equals(approved)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Exact pilot input has no approved release");
        }
        if (occupyingRun != null) throw conflict("ENGINE_BUSY", "SUMO slot is occupied");
        if (tokenKey.length < 32) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Simulation attempt credentials are not configured");
        }

        UUID run = UUID.randomUUID();
        UUID attempt = UUID.randomUUID();
        UUID command = UUID.randomUUID();
        int created = jdbc.update("""
            INSERT INTO simulation.run (id,scenario_version_id,plan_version_id,service_date,seed,horizon_ms,
                pace_mode,snapshot_sha,input_manifest,requested_by,idempotency_key)
            SELECT ?,scenario_version_id,plan_version_id,service_date,seed,horizon_ms,?,snapshot_sha,manifest,?,?
            FROM simulation.pilot_release WHERE scenario_version_id=? AND plan_version_id=?
                 AND service_date=? AND seed=? AND horizon_ms=?
            """, run, request.paceMode(), actor, idempotencyKey, request.scenarioVersionId(), request.planVersionId(),
                 request.serviceDate(), request.seed(), request.horizonMs());
        if (created != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Approved pilot input changed");
        jdbc.update("INSERT INTO simulation.execution_attempt(id,run_id,attempt_no,token_digest) VALUES (?,?,1,?)",
            attempt, run, digestToken(run, attempt));
        jdbc.update("INSERT INTO integration.pilot_start_command(id,run_id,attempt_id) VALUES (?,?,?)", command, run, attempt);
        jdbc.update("UPDATE simulation.execution_slot SET run_id=?,attempt_id=?,reserved_at=now() WHERE slot_key='SUMO'",
            run, attempt);
        return get(run);
    }

    RunView get(UUID id) {
        return jdbc.query(RUN_VIEW + " WHERE r.id=?", (rs, row) -> readReservation(rs).view(), id).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown simulation run"));
    }

    private Reservation readReservation(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Reservation(new RunView(rs.getObject("id", UUID.class), "EXPERIMENTAL",
            rs.getObject("plan_version_id", UUID.class), rs.getObject("scenario_version_id", UUID.class),
            rs.getString("status"), rs.getLong("revision"), rs.getObject("attempt_id", UUID.class), rs.getObject("sim_time_ms", Long.class),
            rs.getLong("horizon_ms"), "fixed",
            rs.getBoolean("archived") ? "COMPLETE" : rs.getString("archive_failure") != null ? "UNAVAILABLE" : "PENDING",
            rs.getBoolean("archived") ? "PASS" : rs.getString("archive_failure") != null ? "FAIL" : "INCOMPLETE", rs.getObject("command_id", UUID.class), rs.getString("failure_code")),
            rs.getObject("service_date", LocalDate.class), rs.getInt("seed"), rs.getString("pace_mode"));
    }

    private ResponseStatusException conflict(String code, String reason) {
        var failure = new ResponseStatusException(HttpStatus.CONFLICT, reason);
        failure.getBody().setProperty("code", code);
        return failure;
    }

    private String digestToken(UUID run, UUID attempt) {
        return PilotExecutionAuth.sha256(executionToken(run, attempt).getBytes(StandardCharsets.UTF_8));
    }

    String executionToken(UUID run, UUID attempt) {
        if (tokenKey.length < 32) throw new IllegalStateException("Attempt credentials disabled");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(tokenKey, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                mac.doFinal(("casatransit-attempt/v1/" + run + "/" + attempt).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("Attempt credential derivation unavailable", unavailable);
        }
    }
}
