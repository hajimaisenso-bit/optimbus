package ma.casatransit.simulation.internal;

import java.net.URI;
import ma.casatransit.identity.StaffIdentity;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.server.ResponseStatusException;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/staff/runs")
class PilotRunsController {
    private final PilotRunReservations reservations;

    private final PilotReleases releases;

    PilotRunsController(PilotRunReservations reservations, PilotReleases releases) {
        this.reservations = reservations;
        this.releases = releases;
    }

    record PublishRelease(UUID planVersionId) {}

    @PostMapping("/releases/73b")
    PilotReleases.Release publish(@RequestBody PublishRelease request, @AuthenticationPrincipal StaffIdentity principal) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Staff identity required");
        return releases.publish(principal.staffId(), request.planVersionId());
    }

    @PostMapping
    ResponseEntity<PilotRunReservations.RunView> reserve(
            @RequestHeader("Idempotency-Key") String key,
            @RequestBody PilotRunReservations.StartRequest request, @AuthenticationPrincipal StaffIdentity principal) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Staff identity required");
        var run = reservations.reserve(principal.staffId(), key, request);
        return ResponseEntity.accepted().location(URI.create("/api/v1/staff/runs/" + run.id())).body(run);
    }

    @GetMapping("/{id}")
    ResponseEntity<PilotRunReservations.RunView> get(@PathVariable UUID id) {
        var run = reservations.get(id);
        return ResponseEntity.ok().eTag(Long.toString(run.revision())).body(run);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> problem(ResponseStatusException failure) {
        var problem = failure.getBody();
        if (problem.getProperties() == null || !problem.getProperties().containsKey("code")) {
            String code = switch (problem.getStatus()) {
                case 403 -> "FORBIDDEN";
                case 404 -> "NOT_FOUND";
                case 409 -> "CONFLICT";
                case 422 -> "PILOT_NOT_APPROVED";
                case 503 -> "ENGINE_UNAVAILABLE";
                default -> "INVALID_REQUEST";
            };
            problem.setProperty("code", code);
        }
        problem.setProperty("requestId", UUID.randomUUID().toString());
        problem.setProperty("retryable", problem.getStatus() == 503);
        return ResponseEntity.status(failure.getStatusCode()).body(problem);
    }
}
