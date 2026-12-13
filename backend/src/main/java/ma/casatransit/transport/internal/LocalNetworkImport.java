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
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.network.import.zip")
class LocalNetworkImport implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(LocalNetworkImport.class);

    private final NetworkCatalogue catalogue;
    private final ObjectMapper json;
    private final Path zip;
    private final Path validator;
    private final String sourceKey;
    private final String datasetName;

    LocalNetworkImport(NetworkCatalogue catalogue, ObjectMapper json,
            @Value("${app.network.import.zip}") Path zip,
            @Value("${app.network.import.validator}") Path validator,
            @Value("${app.network.import.source-key}") String sourceKey,
            @Value("${app.network.import.name}") String datasetName) {
        this.catalogue = catalogue;
        this.json = json;
        this.zip = zip;
        this.validator = validator;
        this.sourceKey = sourceKey;
        this.datasetName = datasetName;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!sourceKey.matches("[a-z0-9][a-z0-9-]{0,79}") || datasetName.isBlank() || datasetName.length() > 160) {
            throw new IllegalArgumentException("Set a valid network source key and dataset name");
        }
        try (var input = Files.newInputStream(zip)) {
            var parsed = new GtfsCatalogueReader(json, validator).read(input.readNBytes(GtfsCatalogueReader.MAX_ZIP_BYTES + 1));
            var revision = catalogue.store(sourceKey, datasetName, parsed);
            LOG.info("Network catalogue revision {} has {} bus lines for {}", revision, parsed.preview().lines().size(), sourceKey);
        }
    }
}
