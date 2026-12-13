package ma.casatransit.transport.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/staff/network-versions")
class NetworkCatalogueController {
    private final NetworkCatalogue catalogue;

    NetworkCatalogueController(NetworkCatalogue catalogue) {
        this.catalogue = catalogue;
    }

    @GetMapping
    List<NetworkCatalogue.Version> versions(
            @RequestParam(defaultValue = "100") int limit, @RequestParam(defaultValue = "0") int offset) {
        checkPage(limit, offset);
        return catalogue.versions(limit, offset);
    }

    @GetMapping("/{id}/lines")
    List<NetworkCatalogue.Line> lines(@PathVariable UUID id,
            @RequestParam(defaultValue = "100") int limit, @RequestParam(defaultValue = "0") int offset) {
        checkPage(limit, offset);
        if (!catalogue.exists(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown network revision");
        }
        return catalogue.lines(id, limit, offset);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail catalogueError(ResponseStatusException error) {
        return problem(HttpStatus.valueOf(error.getStatusCode().value()), error.getReason());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail invalidParameter() {
        return problem(HttpStatus.BAD_REQUEST, "Invalid network revision ID or pagination");
    }

    private ProblemDetail problem(HttpStatus status, String detail) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", status == HttpStatus.NOT_FOUND ? "NOT_FOUND" : "INVALID_REQUEST");
        problem.setProperty("requestId", UUID.randomUUID().toString());
        problem.setProperty("retryable", false);
        return problem;
    }

    private void checkPage(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid pagination");
        }
    }
}
