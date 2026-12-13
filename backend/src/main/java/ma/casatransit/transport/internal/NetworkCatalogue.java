package ma.casatransit.transport.internal;

import java.util.List;
import ma.casatransit.scheduling.ImportedTimetables;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class NetworkCatalogue {
    record Version(UUID id, String sourceKey, String name, int version, String sourceSha256, int lineCount, String serviceStart, String serviceEnd) {}
    record Line(UUID id, String sourceRouteId, String publicCode, String name) {}
    record SourceLine(String sourceRouteId, String publicCode, String name) {}

    private final JdbcTemplate jdbc;
    private final LinePatterns patterns;
    private final ImportedTimetables timetables;

    NetworkCatalogue(JdbcTemplate jdbc, ImportedTimetables timetables, LinePatterns patterns) {
        this.jdbc = jdbc;
        this.patterns = patterns;
        this.timetables = timetables;
    }

    List<Version> versions(int limit, int offset) {
        return jdbc.query("""
            SELECT v.id, s.source_key, s.name, v.version_no, v.source_sha,
                   v.validation_report #>> '{summary,feedInfo,feedServiceWindowStart}' AS service_start,
                   v.validation_report #>> '{summary,feedInfo,feedServiceWindowEnd}' AS service_end,
                   (SELECT count(*) FROM transport.line_definition l WHERE l.network_version_id = v.id) AS line_count
            FROM transport.network_version v JOIN transport.source_dataset s ON s.id = v.dataset_id
            ORDER BY v.created_at DESC, v.id LIMIT ? OFFSET ?
            """, (rs, row) -> new Version(rs.getObject("id", UUID.class), rs.getString("source_key"),
                rs.getString("name"), rs.getInt("version_no"), rs.getString("source_sha"),
                rs.getInt("line_count"), rs.getString("service_start"), rs.getString("service_end")), limit, offset);
    }

    boolean exists(UUID version) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM transport.network_version WHERE id = ?)", Boolean.class, version));
    }

    List<Line> lines(UUID version, int limit, int offset) {
        return jdbc.query("""
            SELECT i.id, i.external_route_id, d.public_code, d.name
            FROM transport.line_definition d JOIN transport.line_identity i ON i.id = d.line_id
            WHERE d.network_version_id = ?
            ORDER BY d.public_code, i.external_route_id LIMIT ? OFFSET ?
            """, (rs, row) -> new Line(rs.getObject("id", UUID.class), rs.getString("external_route_id"),
                rs.getString("public_code"), rs.getString("name")), version, limit, offset);
    }

    @Transactional
    public UUID store(String sourceKey, String datasetName, GtfsCatalogueReader.Parsed parsed) {
        var preview = parsed.preview();
        var revision = storeLines(sourceKey, datasetName, preview.hash(), preview.report().toString(), preview.lines());
        timetables.store(revision, parsed.reader());
        patterns.store(revision, parsed.reader());
        return revision;
    }

    private UUID storeLines(String sourceKey, String datasetName, String hash, String report, List<SourceLine> lines) {
        jdbc.update("""
            INSERT INTO transport.source_dataset(id, source_key, name) VALUES (?, ?, ?)
            ON CONFLICT (source_key) DO NOTHING
            """, UUID.randomUUID(), sourceKey, datasetName);
        UUID dataset = jdbc.queryForObject(
            "SELECT id FROM transport.source_dataset WHERE source_key = ? FOR UPDATE", UUID.class, sourceKey);
        var existing = jdbc.queryForList(
            "SELECT id FROM transport.network_version WHERE dataset_id = ? AND source_sha = ?", UUID.class, dataset, hash);
        if (!existing.isEmpty()) return existing.getFirst();

        UUID version = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO transport.network_version(id, dataset_id, version_no, source_sha, validation_report)
            SELECT ?, ?, coalesce(max(version_no), 0) + 1, ?, cast(? AS jsonb)
            FROM transport.network_version WHERE dataset_id = ?
            """, version, dataset, hash, report, dataset);
        for (SourceLine line : lines) {
            jdbc.update("""
                INSERT INTO transport.line_identity(id, dataset_id, external_route_id) VALUES (?, ?, ?)
                ON CONFLICT (dataset_id, external_route_id) DO NOTHING
                """, UUID.randomUUID(), dataset, line.sourceRouteId());
            jdbc.update("""
                INSERT INTO transport.line_definition(network_version_id, line_id, public_code, name)
                SELECT ?, id, ?, ? FROM transport.line_identity WHERE dataset_id = ? AND external_route_id = ?
                """, version, line.publicCode(), line.name(), dataset, line.sourceRouteId());
        }
        return version;
    }
}
