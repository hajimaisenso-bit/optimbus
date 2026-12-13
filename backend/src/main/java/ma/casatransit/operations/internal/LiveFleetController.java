package ma.casatransit.operations.internal;

import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/staff")
class LiveFleetController {
    record ScenarioSwitchRequest(String scenarioId, Integer seed) {}

    private final LiveFleet fleet;

    LiveFleetController(LiveFleet fleet) {
        this.fleet = fleet;
    }

    @GetMapping("/operations/active-context")
    ResponseEntity<LiveFleet.Context> active() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(fleet.active());
    }

    @PostMapping("/operations/scenario")
    ResponseEntity<LiveFleet.Context> switchScenario(@RequestBody(required = false) ScenarioSwitchRequest request) {
        String scenarioId = request != null && request.scenarioId() != null ? request.scenarioId() : "morning_peak";
        Integer seed = request != null ? request.seed() : null;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(fleet.switchScenario(scenarioId, seed));
    }

    @GetMapping("/runs/{run}/snapshot")
    ResponseEntity<LiveFleet.Snapshot> snapshot(@PathVariable UUID run, @RequestParam(required = false) String line) {
        var full = fleet.snapshot(run);
        var filtered = line == null ? full : new LiveFleet.Snapshot(full.schemaVersion(), full.runId(), full.streamEpoch(),
            full.revision(), full.simTimeMs(), full.status(), full.availability(), full.generatedAtUtc(),
            full.vehicles().stream().filter(vehicle -> line.equals(vehicle.line())).toList());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(filtered);
    }

    @GetMapping("/runs/{run}/vehicles/{vehicle}")
    ResponseEntity<LiveFleet.VehicleDetail> detail(@PathVariable UUID run, @PathVariable UUID vehicle) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(fleet.vehicle(run, vehicle.toString()));
    }
}
