package ma.casatransit.transport.internal;

import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/staff/network-imports")
class NetworkImportController {
    record Confirmation(String sourceSha256) {}
    private final NetworkImportJobs jobs;

    NetworkImportController(NetworkImportJobs jobs) { this.jobs = jobs; }

    @PostMapping(consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.ACCEPTED)
    NetworkImportJobs.Status submit(@RequestParam String sourceKey, @RequestParam String name,
                                    @RequestParam MultipartFile file) throws IOException {
        try (var input = file.getInputStream()) {
            return jobs.submit(sourceKey, name, input.readNBytes(GtfsCatalogueReader.MAX_ZIP_BYTES + 1));
        }
    }

    @GetMapping("/{id}")
    NetworkImportJobs.Status status(@PathVariable UUID id) { return jobs.status(id); }

    @PostMapping("/{id}/confirm")
    @ResponseStatus(HttpStatus.CREATED)
    NetworkImportJobs.Status confirm(@PathVariable UUID id, @RequestBody Confirmation confirmation) throws Exception {
        return jobs.confirm(id, confirmation.sourceSha256());
    }
}
