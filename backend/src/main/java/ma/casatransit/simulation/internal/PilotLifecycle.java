package ma.casatransit.simulation.internal;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class PilotLifecycle {
    record StatusReceipt(long acceptedStatusSequence) {}

    private final JdbcTemplate jdbc;

    PilotLifecycle(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public StatusReceipt record(UUID run, UUID attempt, JsonNode body) {
        if (body == null || !body.isObject() || (body.size() != 6 && !(body.size() == 7 && body.has("failureCode"))) || !body.path("statusSequence").isIntegralNumber()
                || !body.path("processTerminated").isBoolean() || !body.has("commandOutcome")
                || !body.has("simTimeMs") || !body.path("heartbeatAtUtc").isTextual() || !body.path("state").isTextual()) {
            throw invalid("Invalid worker status");
        }
        long sequence = body.path("statusSequence").asLong();
        String state = body.path("state").asText();
        boolean terminated = body.path("processTerminated").asBoolean();
        JsonNode clock = body.get("simTimeMs");
        Long simTime = clock.isNull() ? null : clock.longValue();
        JsonNode outcome = body.get("commandOutcome");
        JsonNode failureCode = body.path("failureCode");
        if (sequence < 1 || !Set.of("INITIALIZING", "RUNNING", "FINALIZING", "FAILED").contains(state)
                || (terminated != Set.of("FINALIZING", "FAILED").contains(state))
                || (simTime != null && (!clock.isIntegralNumber() || simTime < 0 || simTime > 10_800_000))
                || ("RUNNING".equals(state) && (simTime == null || simTime == 0))
                || ("FINALIZING".equals(state) && (simTime == null || simTime != 10_800_000L))
                || (failureCode.isTextual() && (!"FAILED".equals(state) || !failureCode.asText().matches("[A-Z_]{1,48}")))
                || !(failureCode.isMissingNode() || failureCode.isNull() || failureCode.isTextual())) {
            throw invalid("Invalid worker status transition or clock");
        }
        Instant heartbeat;
        try {
            heartbeat = Instant.parse(body.path("heartbeatAtUtc").asText());
        } catch (java.time.DateTimeException invalid) {
            throw invalid("Invalid worker heartbeat clock");
        }
        var previous = jdbc.query("""
            SELECT a.last_status_sequence,a.process_terminated,a.sim_time_ms,c.id,
                   COALESCE(a.last_status=?::jsonb,false),a.state
            FROM simulation.execution_attempt a JOIN integration.pilot_start_command c ON c.attempt_id=a.id
            WHERE a.run_id=? AND a.id=? FOR UPDATE OF a
            """, (rs, row) -> new Previous(rs.getLong(1), rs.getBoolean(2), rs.getObject(3, Long.class),
            rs.getObject(4, UUID.class), rs.getBoolean(5), rs.getString(6)), body.toString(), run, attempt)
            .stream().findFirst().orElseThrow(() -> conflict("Unknown execution attempt"));

        if (sequence == previous.sequence() && previous.same()) return new StatusReceipt(sequence);
        if (sequence != previous.sequence() + 1 || previous.terminated()
                || (previous.clock() != null && (simTime == null || simTime < previous.clock()))
                || ("RUNNING".equals(previous.state()) && "INITIALIZING".equals(state))) {
            throw conflict("Stale or out-of-order worker status");
        }
        Boolean active = jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM simulation.execution_slot WHERE run_id=? AND attempt_id=?)
            """, Boolean.class, run, attempt);
        if (!Boolean.TRUE.equals(active)) throw conflict("Execution attempt is fenced");
        if (!outcome.isNull()) {
            String application = outcome.path("applicationState").asText();
            if (!outcome.isObject() || outcome.size() != 3 || !previous.command().toString().equals(outcome.path("commandId").asText())
                    || !outcome.path("reason").isTextual() || outcome.path("reason").asText().length() > 160
                    || !("RUNNING".equals(state) && "APPLIED".equals(application)
                        || "FAILED".equals(state) && "REJECTED".equals(application))) {
                throw invalid("Invalid command application outcome");
            }
            int changed = jdbc.update("""
                UPDATE integration.pilot_start_command SET application_state=?,application_reason=?,applied_at=now(),
                    status=CASE WHEN ?='APPLIED' THEN 'ACKNOWLEDGED' ELSE status END
                WHERE id=? AND application_state='PENDING'
                """, application, outcome.path("reason").asText(), application, previous.command());
            if (changed != 1) throw conflict("Command application outcome already recorded");
        }
        String failure = "FAILED".equals(state)
            ? failureCode.asText(outcome.isNull() ? "WORKER_FAILED" : outcome.path("reason").asText()) : null;
        jdbc.update("""
            UPDATE simulation.execution_attempt SET last_status_sequence=?,last_status=?::jsonb,state=?,
                heartbeat_at=?::timestamptz,process_terminated=?,sim_time_ms=?,failure_code=? WHERE id=?
            """, sequence, body.toString(), state, heartbeat.toString(), terminated, simTime, failure, attempt);
        jdbc.update("UPDATE simulation.run SET status=?,revision=revision+1 WHERE id=?", state, run);
        if ("FAILED".equals(state)) {
            jdbc.update("UPDATE integration.pilot_start_command SET status='FAILED' WHERE id=?", previous.command());
        }
        if (terminated) {
            jdbc.update("""
                UPDATE simulation.execution_slot SET run_id=NULL,attempt_id=NULL,reserved_at=NULL
                WHERE run_id=? AND attempt_id=?
                """, run, attempt);
        }
        return new StatusReceipt(sequence);
    }

    private record Previous(long sequence, boolean terminated, Long clock, UUID command, boolean same, String state) {}

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }

    private static ResponseStatusException conflict(String detail) {
        return new ResponseStatusException(HttpStatus.CONFLICT, detail);
    }
}
