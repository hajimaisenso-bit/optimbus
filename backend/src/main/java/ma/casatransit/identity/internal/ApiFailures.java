package ma.casatransit.identity.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

@Component
class ApiFailures {
    private final ObjectMapper json;

    ApiFailures(ObjectMapper json) { this.json = json; }

    void write(HttpServletResponse response, int status, String code, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader("Cache-Control", "no-store");
        json.writeValue(response.getOutputStream(), Map.of(
            "type", "about:blank", "title", status == 401 ? "Authentication required" : "Request failed",
            "status", status, "detail", detail, "code", code,
            "requestId", UUID.randomUUID().toString(), "retryable", status == 503));
    }
}
