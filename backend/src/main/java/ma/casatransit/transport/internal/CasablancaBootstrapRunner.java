package ma.casatransit.transport.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.network.bootstrap-zip")
class CasablancaBootstrapRunner implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(CasablancaBootstrapRunner.class);

    private final JdbcTemplate jdbc;
    private final NetworkCatalogue catalogue;
    private final ObjectMapper json;
    private final Path zip;
    private final String sourceKey;
    private final String datasetName;

    CasablancaBootstrapRunner(
            JdbcTemplate jdbc,
            NetworkCatalogue catalogue,
            ObjectMapper json,
            @Value("${app.network.bootstrap-zip}") Path zip,
            @Value("${app.network.bootstrap-source-key:casablanca-historical}") String sourceKey,
            @Value("${app.network.bootstrap-name:Casablanca · CasaBus Alsa (GTFS)}") String datasetName) {
        this.jdbc = jdbc;
        this.catalogue = catalogue;
        this.json = json;
        this.zip = zip;
        this.sourceKey = sourceKey;
        this.datasetName = datasetName;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        Integer existing = jdbc.queryForObject("SELECT count(*) FROM transport.network_version", Integer.class);
        if (existing != null && existing > 0) {
            return;
        }
        if (!Files.isRegularFile(zip)) {
            LOG.warn("Bootstrap GTFS archive not found at {}", zip);
            return;
        }
        LOG.info("Importing Casablanca GTFS archive {} into PostgreSQL...", zip);
        try (var input = Files.newInputStream(zip)) {
            var parsed = new GtfsCatalogueReader(json, null).read(input.readNBytes(GtfsCatalogueReader.MAX_ZIP_BYTES + 1));
            var revision = catalogue.store(sourceKey, datasetName, parsed);
            LOG.info("Imported network version {} ({} bus lines) into PostgreSQL", revision, parsed.preview().lines().size());
        }
    }
}
