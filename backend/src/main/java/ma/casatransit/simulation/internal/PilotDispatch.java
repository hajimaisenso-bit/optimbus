package ma.casatransit.simulation.internal;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.Proxy;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class PilotDispatch {
    private static final Logger LOG = LoggerFactory.getLogger(PilotDispatch.class);
    private record Pending(UUID run, UUID attempt, UUID command, String sha, long size) {}

    private final JdbcTemplate jdbc;
    private final PilotRunReservations reservations;
    private final RestClient engine;

    PilotDispatch(JdbcTemplate jdbc, PilotRunReservations reservations,
                  @Value("${app.simulation.engine-url:}") String url,
                  @Value("${app.simulation.engine-key:}") String key) {
        this.jdbc = jdbc;
        this.reservations = reservations;
        if (url.isBlank() && key.isBlank()) {
            engine = null;
            return;
        }
        URI address = URI.create(url);
        if (!"http".equals(address.getScheme()) || !"127.0.0.1".equals(address.getHost()) || address.getPort() < 1
                || address.getUserInfo() != null || !address.getPath().isEmpty() || address.getQuery() != null
                || address.getFragment() != null || key.length() < 32) {
            throw new IllegalArgumentException("Engine requires a loopback URL and a private key of at least 32 characters");
        }
        var requests = new SimpleClientHttpRequestFactory();
        requests.setProxy(Proxy.NO_PROXY);
        requests.setConnectTimeout(Duration.ofSeconds(2));
        requests.setReadTimeout(Duration.ofSeconds(10));
        engine = RestClient.builder().baseUrl(url).requestFactory(requests)
            .defaultHeaders(headers -> headers.setBearerAuth(key)).build();
    }

    @Scheduled(fixedDelay = 1500)
    void dispatch() {
        if (engine == null) return;
        var next = jdbc.query("""
            SELECT r.id,a.id,c.id,r.snapshot_sha,octet_length(convert_to(r.input_manifest::text,'UTF8'))
            FROM integration.pilot_start_command c
            JOIN simulation.run r ON r.id=c.run_id
            JOIN simulation.execution_attempt a ON a.id=c.attempt_id
            JOIN simulation.execution_slot slot ON slot.run_id=r.id AND slot.attempt_id=a.id
            WHERE c.status IN ('PENDING','DELIVERING')
               OR (c.status='ACKNOWLEDGED' AND NOT a.process_terminated
                   AND coalesce(a.heartbeat_at,c.created_at) < now() - interval '25 seconds')
            LIMIT 1
            """, (rs, row) -> new Pending(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
            rs.getObject(3, UUID.class), rs.getString(4), rs.getLong(5))).stream().findFirst();
        if (next.isEmpty()) return;
        Pending start = next.get();
        jdbc.update("UPDATE integration.pilot_start_command SET status='DELIVERING' WHERE id=? AND status='PENDING'", start.command());
        try {
            var receipt = engine.post().uri("/internal/v1/runs/{run}/attempts/{attempt}/start", start.run(), start.attempt())
                .header("X-Execution-Token", reservations.executionToken(start.run(), start.attempt()))
                .body(Map.of("commandId", start.command(), "inputSha256", start.sha(), "manifest",
                    Map.of("artifactId", start.run(), "sha256", start.sha(), "sizeBytes", start.size())))
                .retrieve().body(JsonNode.class);
            if (receipt != null && start.command().toString().equals(receipt.path("commandId").asText())
                    && ("ACCEPTED".equals(receipt.path("receiptState").asText())
                        || "ALREADY_ACCEPTED".equals(receipt.path("receiptState").asText()))) {
                jdbc.update("UPDATE integration.pilot_start_command SET status='ACKNOWLEDGED' WHERE id=? AND status='DELIVERING'",
                    start.command());
            } else {
                LOG.warn("Unrecognized start receipt for command {}", start.command());
            }
        } catch (RestClientException unavailable) {
            // An unavailable response can follow durable acceptance. Retry the original command identity.
            LOG.debug("Waiting for engine receipt for command {}", start.command());
        }
    }
}
