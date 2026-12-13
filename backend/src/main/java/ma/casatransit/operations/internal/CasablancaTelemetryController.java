package ma.casatransit.operations.internal;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/v1/telemetry")
class CasablancaTelemetryController {
    private final LiveFleet fleet;
    private final byte[] engineKeyBytes;

    CasablancaTelemetryController(LiveFleet fleet, @Value("${app.simulation.engine-key:}") String engineKey) {
        this.fleet = fleet;
        this.engineKeyBytes = engineKey.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping(value = "/batches", consumes = MediaType.APPLICATION_JSON_VALUE)
    Map<String, Object> ingest(
            @RequestHeader(value = "X-Engine-Key", required = false) String suppliedKey,
            @RequestBody JsonNode batch) {
        if (engineKeyBytes.length == 0 || suppliedKey == null
                || !MessageDigest.isEqual(engineKeyBytes, suppliedKey.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid engine key");
        }
        return fleet.ingestCasablancaBatch(batch);
    }
}
