package ma.casatransit.transport.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;

class PatternStopIdentityTest {
    @Test void repeatedSourceStopsHaveDistinctStableOccurrenceIds() {
        UUID pattern = UUID.fromString("d25ba843-8450-47de-b6dd-36e5741827d2");
        var controller = new LineDetailController((JdbcTemplate) null, new ObjectMapper());
        var source = new ObjectMapper().createArrayNode();
        source.addObject().put("id", "same-source-stop").put("sequence", 1);
        source.addObject().put("id", "middle").put("sequence", 2);
        source.addObject().put("id", "same-source-stop").put("sequence", 3);

        var stops = controller.occurrences(pattern, source);
        String first = stops.get(0).path("patternStopId").asText();
        String repeated = stops.get(2).path("patternStopId").asText();

        assertThat(first).isEqualTo(UUID.nameUUIDFromBytes((pattern + "/0").getBytes(StandardCharsets.UTF_8)).toString());
        assertThat(repeated).isNotEqualTo(first);
        assertThat(stops.get(0).path("id").asText()).isEqualTo(stops.get(2).path("id").asText());
        assertThat(LineDetailController.patternStopId(pattern, 2)).isEqualTo(repeated);
    }
}
