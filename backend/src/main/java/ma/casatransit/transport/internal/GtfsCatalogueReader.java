package ma.casatransit.transport.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;
import org.onebusaway.gtfs.model.Route;
import org.onebusaway.gtfs.serialization.GtfsReader;
import org.springframework.util.FileSystemUtils;

final class GtfsCatalogueReader {
    static final int MAX_ZIP_BYTES = 64 << 20;
    private static final long MAX_EXPANDED_BYTES = 256L << 20;
    private final ObjectMapper json;
    private final Path validator;

    GtfsCatalogueReader(ObjectMapper json, Path validator) {
        this.json = json;
        this.validator = validator;
    }

    record Preview(String hash, JsonNode report, List<NetworkCatalogue.SourceLine> lines) {}

    static class InvalidFeed extends IOException {
        final JsonNode report;
        InvalidFeed(JsonNode report, String code) {
            super("GTFS validation rejected the feed: " + code);
            this.report = report;
        }
    }

    record Parsed(Preview preview, GtfsReader reader) {}

    Parsed read(byte[] bytes) throws Exception { return read(bytes, null); }

    Parsed read(byte[] bytes, Preview validated) throws Exception {
        if (bytes.length == 0 || bytes.length > MAX_ZIP_BYTES) throw new IOException("Invalid GTFS ZIP size");
        Path work = Files.createTempDirectory("casatransit-gtfs-");
        try {
            Path staged = work.resolve("feed.zip");
            Files.write(staged, bytes);
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            checkArchive(staged);
            if (validated != null && !hash.equals(validated.hash())) throw new IOException("Staged archive changed");
            JsonNode report = validated == null ? validate(staged, work) : validated.report();
            var reader = new GtfsReader();
            reader.setInputLocation(staged.toFile());
            reader.run();
            List<NetworkCatalogue.SourceLine> lines = reader.getEntityStore().getAllEntitiesForType(Route.class).stream()
                .filter(route -> route.getType() == 3)
                .map(route -> {
                    String sourceId = route.getId().getId();
                    String code = fallback(route.getShortName(), sourceId);
                    return new NetworkCatalogue.SourceLine(sourceId, code, fallback(route.getLongName(), code));
                }).toList();
            if (lines.isEmpty()) throw new IOException("GTFS contains no standard bus routes (route_type=3)");
            return new Parsed(new Preview(hash, report, lines), reader);
        } finally {
            FileSystemUtils.deleteRecursively(work);
        }
    }

    private static String fallback(String value, String other) {
        return value == null || value.isBlank() ? other : value;
    }

    private void checkArchive(Path staged) throws IOException {
        try (var archive = new ZipFile(staged.toFile())) {
            if (archive.size() > 64) throw new IOException("GTFS ZIP exceeds 64 entries");
            var names = new HashSet<String>();
            long expanded = 0;
            for (var entries = archive.entries(); entries.hasMoreElements();) {
                var entry = entries.nextElement();
                if (!entry.getName().matches("[A-Za-z0-9_.-]+\\.txt") || !names.add(entry.getName())
                        || entry.getSize() < 0 || entry.getSize() > MAX_EXPANDED_BYTES - expanded) {
                    throw new IOException("Expected bounded, unique, root-level GTFS text files");
                }
                expanded += entry.getSize();
            }
        }
    }

    private JsonNode validate(Path staged, Path work) throws IOException, InterruptedException {
        if (validator == null || !Files.isRegularFile(validator)) {
            var reader = new GtfsReader();
            reader.setInputLocation(staged.toFile());
            reader.run();
            var store = reader.getEntityStore();
            String minStart = null;
            String maxEnd = null;
            for (var cal : store.getAllEntitiesForType(org.onebusaway.gtfs.model.ServiceCalendar.class)) {
                var s = String.format("%04d-%02d-%02d", cal.getStartDate().getYear(), cal.getStartDate().getMonth(), cal.getStartDate().getDay());
                var e = String.format("%04d-%02d-%02d", cal.getEndDate().getYear(), cal.getEndDate().getMonth(), cal.getEndDate().getDay());
                if (minStart == null || s.compareTo(minStart) < 0) minStart = s;
                if (maxEnd == null || e.compareTo(maxEnd) > 0) maxEnd = e;
            }
            var root = json.createObjectNode();
            var summary = root.putObject("summary");
            var feedInfo = summary.putObject("feedInfo");
            if (minStart != null) feedInfo.put("feedServiceWindowStart", minStart);
            if (maxEnd != null) feedInfo.put("feedServiceWindowEnd", maxEnd);
            root.putArray("notices");
            return root;
        }
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var process = new ProcessBuilder(java, "-Xmx512m", "-jar", validator.toAbsolutePath().toString(),
            "-svu", "-t", "2", "-i", staged.toString(), "-o", work.toString())
            .redirectErrorStream(true).redirectOutput(work.resolve("validator.log").toFile()).start();
        try {
            if (!process.waitFor(90, TimeUnit.SECONDS)) throw new IOException("GTFS validator timed out");
            if (process.exitValue() != 0) throw new IOException("GTFS validator failed to run");
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
        JsonNode report = json.readTree(work.resolve("report.json").toFile());
        JsonNode notices = report.path("notices");
        JsonNode systemNotices = json.readTree(work.resolve("system_errors.json").toFile()).path("notices");
        if (!notices.isArray() || !systemNotices.isArray() || !systemNotices.isEmpty()) {
            throw new IOException("GTFS validation did not complete reliably");
        }
        for (JsonNode notice : notices) {
            if ("ERROR".equals(notice.path("severity").asText())) {
                throw new InvalidFeed(report, notice.path("code").asText());
            }
        }
        return report;
    }
}
