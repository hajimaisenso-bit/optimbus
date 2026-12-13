package ma.casatransit.simulation.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/v1")
class PilotIngestionController {
    private final PilotExecutionAuth auth;
    private final PilotEventIngestion events;
    private final PilotLifecycle lifecycle;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    PilotIngestionController(PilotExecutionAuth auth, PilotEventIngestion events, PilotLifecycle lifecycle, JdbcTemplate jdbc, ObjectMapper json) {
        this.auth = auth;
        this.events = events;
        this.lifecycle = lifecycle;
        this.jdbc = jdbc;
        this.json = json.copy().enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @GetMapping(value = "/artifacts/{run}", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    byte[] manifest(@PathVariable UUID run, @RequestHeader(value = "Authorization", required = false) String service,
                    @RequestHeader(value = "X-Execution-Token", required = false) String token) {
        auth.service(service);
        UUID attempt = jdbc.query("SELECT attempt_id FROM simulation.execution_slot WHERE run_id=?",
            (rs, row) -> rs.getObject(1, UUID.class), run).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Attempt is not reserved"));
        auth.attempt(run, attempt, token);
        return jdbc.queryForObject("SELECT input_manifest::text FROM simulation.run WHERE id=?", String.class, run)
            .getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping(value = "/runs/{run}/attempts/{attempt}/event-batches", consumes = MediaType.APPLICATION_JSON_VALUE)
    PilotEventIngestion.Receipt events(@PathVariable UUID run, @PathVariable UUID attempt,
            @RequestHeader(value = "Authorization", required = false) String service,
            @RequestHeader(value = "X-Execution-Token", required = false) String token, HttpServletRequest request)
            throws IOException {
        auth.service(service);
        auth.attempt(run, attempt, token);
        byte[] body = request.getInputStream().readNBytes(262145);
        if (body.length > 262144) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Event batch exceeds 256 KiB");
        return events.ingest(run, attempt, body);
    }

    @PostMapping(value = "/runs/{run}/attempts/{attempt}/status", consumes = MediaType.APPLICATION_JSON_VALUE)
    PilotLifecycle.StatusReceipt status(@PathVariable UUID run, @PathVariable UUID attempt,
            @RequestHeader(value = "Authorization", required = false) String service,
            @RequestHeader(value = "X-Execution-Token", required = false) String token, HttpServletRequest request) throws IOException {
        auth.service(service);
        auth.attempt(run, attempt, token);
        byte[] body = request.getInputStream().readNBytes(4097);
        if (body.length > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Worker status exceeds 4 KiB");
        try {
            return lifecycle.record(run, attempt, json.readTree(body));
        } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid worker status JSON");
        }
    }
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> problem(ResponseStatusException failure) {
        var problem = failure.getBody();
        problem.setProperty("code", switch (problem.getStatus()) {
            case 401 -> "UNAUTHENTICATED";
            case 403 -> "EXECUTION_TOKEN_REJECTED";
            case 409 -> "CONFLICT";
            case 413 -> "PAYLOAD_TOO_LARGE";
            case 503 -> "STORAGE_UNAVAILABLE";
            default -> "INVALID_REQUEST";
        });
        problem.setProperty("requestId", UUID.randomUUID().toString());
        problem.setProperty("retryable", problem.getStatus() == 503);
        return ResponseEntity.status(failure.getStatusCode()).body(problem);
    }

    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    ResponseEntity<ProblemDetail> unavailable() {
        return problem(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Application database unavailable"));
    }

}
