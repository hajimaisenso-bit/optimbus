package ma.casatransit.transport.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration",
    "APP_BOOTSTRAP_USERNAME=", "APP_BOOTSTRAP_PASSWORD="
})
@AutoConfigureMockMvc
@Testcontainers
@EnabledIfSystemProperty(named = "gtfs.validator.jar", matches = ".+")
class NetworkCatalogueTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry properties) {
        properties.add("app.network.import.validator", () -> System.getProperty("gtfs.validator.jar"));
        properties.add("app.network.import.poll-ms", () -> "3600000");
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @TempDir Path temp;
    @Autowired NetworkCatalogue catalogue;
    @Autowired NetworkImportJobs jobs;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;

    @Test
    void validatesVersionsAndListsOnlyBusRoutesForPermittedStaff() throws Exception {
        var original = feed("original.zip", "Bus to Example Central", "08:15:00");
        var corrected = feed("renamed.zip", "Bus to Example East", "08:15:00");
        var invalid = feed("invalid.zip", "Broken trip", "07:15:00");

        var anonymous = get("/api/v1/staff/network-versions");
        mvc.perform(anonymous).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/staff/network-versions").with(user("fixture").roles("STAFF")))
            .andExpect(status().isForbidden());

        var pending = jobs.submit("synthetic-catalogue-test", "Synthetic Catalogue Test", Files.readAllBytes(original));
        assertThat(pending.status()).isEqualTo("pending");
        jobs.validateNext();
        var ready = jobs.status(pending.id());
        assertThat(ready.status()).isEqualTo("ready");
        assertThat(catalogue.versions(10, 0)).isEmpty();
        assertThatThrownBy(() -> jobs.confirm(ready.id(), "wrong hash"))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        var confirmed = jobs.confirm(ready.id(), ready.sourceSha256());
        assertThat(jobs.confirm(ready.id(), ready.sourceSha256())).isEqualTo(confirmed);
        var first = catalogue.versions(10, 0).getFirst();
        assertThat(first.lineCount()).isEqualTo(1);
        var firstLine = catalogue.lines(first.id(), 10, 0).getFirst();
        runImport(original);
        assertThat(catalogue.versions(10, 0)).containsExactly(first);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scheduling.imported_plan", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scheduling.imported_trip", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scheduling.service_exception WHERE added", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT arrival_s FROM scheduling.imported_stop_time ORDER BY sequence", Integer.class))
            .containsExactly(28800, 29700, 87000);

        runImport(corrected);
        var second = catalogue.versions(10, 0).getFirst();
        assertThat(second.version()).isEqualTo(2);
        assertThat(catalogue.lines(second.id(), 10, 0).getFirst().id()).isEqualTo(firstLine.id());
        assertThat(catalogue.lines(first.id(), 10, 0)).containsExactly(firstLine);

        assertThatThrownBy(() -> runImport(invalid)).isInstanceOf(IOException.class)
            .hasMessageContaining("GTFS validation rejected");
        assertThat(catalogue.versions(10, 0)).containsExactly(second, first);

        var staff = user("fixture").authorities(new SimpleGrantedAuthority("NETWORK_READ"));
        String base = "/api/v1/staff/network-versions";
        mvc.perform(get(base).with(staff).param("limit", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(second.id().toString()))
            .andExpect(jsonPath("$[1]").doesNotExist());
        mvc.perform(get(base + "/" + first.id() + "/lines").with(staff))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].sourceRouteId").value("bus"))
            .andExpect(jsonPath("$[1]").doesNotExist());
        mvc.perform(get(base + "/" + UUID.randomUUID() + "/lines").with(staff)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get(base).with(staff).param("limit", "101")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get(base + "/invalid/lines").with(staff))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    private void runImport(Path zip) throws Exception {
        new LocalNetworkImport(catalogue, json, zip, Path.of(System.getProperty("gtfs.validator.jar")),
            "synthetic-catalogue-test", "Synthetic Catalogue Test").run(new DefaultApplicationArguments());
    }

    private Path feed(String filename, String routeName, String lastTime) throws IOException {
        var tables = Map.of(
            "agency.txt", "agency_id,agency_name,agency_url,agency_timezone\na,Fixture Transit,https://example.org,Europe/Paris\n",
            "routes.txt", "route_id,agency_id,route_short_name,route_long_name,route_type\n"
                + "bus,a,B01," + routeName + ",3\ntram,a,T01,Example tram,0\n",
            "stops.txt", "stop_id,stop_name,stop_lat,stop_lon\ns1,Fixture West,48.85,2.31\ns2,Fixture East,48.86,2.33\n",
            "trips.txt", "route_id,service_id,trip_id\nbus,all,b1\ntram,all,t1\n",
            "calendar_dates.txt", "service_id,date,exception_type\nall,20260516,1\n",
            "stop_times.txt", "trip_id,arrival_time,departure_time,stop_id,stop_sequence\n"
                + "b1,08:00:00,08:00:00,s1,1\nb1," + lastTime + "," + lastTime + ",s2,2\nb1,24:10:00,24:10:00,s1,3\n"
                + "t1,09:00:00,09:00:00,s1,1\nt1,09:15:00,09:15:00,s2,2\n");
        Path file = temp.resolve(filename);
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            for (var entry : tables.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return file;
    }
}
