package ma.casatransit.operations.internal;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LiveFleetStopIdentityTest {
    @Test
    void stopOccurrenceIdentityUsesZeroBasedPatternIndex() {
        String pattern = "d25ba843-8450-47de-b6dd-36e5741827d2";

        assertThat(LiveFleet.stopOccurrenceId(pattern, 0))
            .isEqualTo(UUID.nameUUIDFromBytes((pattern + "/0").getBytes(StandardCharsets.UTF_8)).toString());
        assertThat(LiveFleet.stopOccurrenceId(pattern, 2))
            .isNotEqualTo(LiveFleet.stopOccurrenceId(pattern, 0));
    }

    @Test
    void deviationUsesServiceOriginAndObservedSimulationTime() {
        int origin = 25200;

        assertThat(LiveFleet.deviationSeconds(origin, 79_499, 25280)).isEqualTo(-1);
        assertThat(LiveFleet.deviationSeconds(origin, 80_000, 25280)).isEqualTo(0);
        assertThat(LiveFleet.deviationSeconds(origin, 80_500, 25280)).isEqualTo(1);
    }
}
