package ma.casatransit.simulation.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PilotEventChecksumTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void validatesSharedCanonicalEventAndRejectsMutations() throws Exception {
        var service = new PilotEventIngestion(null, null, null, json, "");
        byte[] vector = Files.readAllBytes(Path.of("../contracts/examples/event-batch.json"));
        var raw = new String(vector, StandardCharsets.UTF_8);
        var root = json.readTree(vector);
        UUID run = UUID.fromString(root.path("runId").asText());
        UUID attempt = UUID.fromString(root.path("attemptId").asText());

        assertThat(service.validate(run, attempt, vector).last()).isEqualTo(1);
        assertThatThrownBy(() -> service.validate(run, attempt, raw.replace("-7.5898", "-7.5897").getBytes(StandardCharsets.UTF_8)))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("checksum");
        assertThatThrownBy(() -> service.validate(run, attempt, raw.replaceFirst("\\{", "{\"schemaVersion\":1,").getBytes(StandardCharsets.UTF_8)))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("duplicate");
        assertThatThrownBy(() -> service.validate(run, UUID.randomUUID(), vector))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("execution path");
    }
}
