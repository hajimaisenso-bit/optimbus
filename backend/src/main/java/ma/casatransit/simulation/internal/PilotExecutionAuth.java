package ma.casatransit.simulation.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class PilotExecutionAuth {
    private final JdbcTemplate jdbc;
    private final String bearer;

    PilotExecutionAuth(JdbcTemplate jdbc, @Value("${app.simulation.ingestion-key:}") String bearer) {
        this.jdbc = jdbc;
        this.bearer = bearer;
    }

    void service(String authorization) {
        if (bearer.length() < 32 || !equal("Bearer " + bearer, authorization)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Private service authentication required");
        }
    }

    void attempt(UUID run, UUID attempt, String token) {
        String digest = jdbc.query("SELECT token_digest FROM simulation.execution_attempt WHERE run_id=? AND id=?",
            (rs, row) -> rs.getString(1), run, attempt).stream().findFirst().orElse("");
        if (token == null || !equal(digest, sha256(token.getBytes(StandardCharsets.UTF_8)))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Execution token rejected");
        }
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static boolean equal(String expected, String candidate) {
        return candidate != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
            candidate.getBytes(StandardCharsets.UTF_8));
    }
}
