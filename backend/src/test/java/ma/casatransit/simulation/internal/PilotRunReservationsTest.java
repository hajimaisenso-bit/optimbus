package ma.casatransit.simulation.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.UUID;
import java.util.List;
import ma.casatransit.identity.StaffIdentity;
import org.springframework.security.core.userdetails.User;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration",
    "APP_BOOTSTRAP_USERNAME=", "APP_BOOTSTRAP_PASSWORD=",
    "app.simulation.attempt-token-key=synthetic-test-only-credential-123456789"
})
@AutoConfigureMockMvc
@Testcontainers
class PilotRunReservationsTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    private UUID operatorId;

    private static class Operator extends User implements StaffIdentity {
        private final UUID id;
        Operator(UUID id) {
            super("operator", "test-only", List.of(new SimpleGrantedAuthority("RUN_START")));
            this.id = id;
        }
        @Override public UUID staffId() { return id; }
    }
    @Autowired ObjectMapper json;

    @Test
    void requiresApprovalAndCreatesOnlyOneCoherentReservationUnderConcurrency() throws Exception {
        UUID staff = UUID.randomUUID();
        operatorId = staff;
        UUID dataset = UUID.randomUUID();
        UUID network = UUID.randomUUID();
        UUID plan = UUID.randomUUID();
        UUID scenario = UUID.randomUUID();
        var date = LocalDate.of(2026, 5, 11);
        jdbc.update("""
            INSERT INTO identity.staff_user(id,username,display_name,password_hash,status)
            VALUES (?,'operator','Operator','test-only','ACTIVE')
            """, staff);
        jdbc.update("INSERT INTO transport.source_dataset VALUES (?,'synthetic','Synthetic')", dataset);
        jdbc.update("""
            INSERT INTO transport.network_version(id,dataset_id,version_no,source_sha,validation_report)
            VALUES (?,?,1,repeat('a',64),'{}')
            """, network, dataset);
        jdbc.update("INSERT INTO scheduling.imported_plan VALUES (?,?)", plan, network);

        var request = new PilotRunReservations.StartRequest("EXPERIMENTAL", plan, scenario, date, 1, 60000L, "fixed", "PACED");
        String body = json.writeValueAsString(request);
        mvc.perform(post("/api/v1/staff/runs").with(csrf()).with(user("operator"))
            .header("Idempotency-Key", "first").contentType("application/json").content(body))
            .andExpect(status().isForbidden());
        assertThat(start("first", body).getStatus()).isEqualTo(422);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.run", Integer.class)).isZero();

        jdbc.update("""
            INSERT INTO simulation.pilot_release(scenario_version_id,plan_version_id,service_date,seed,horizon_ms,snapshot_sha,manifest,approved_by)
            SELECT ?,?,?,1,60000,encode(sha256(convert_to(m::text,'UTF8')),'hex'),m,?
            FROM (SELECT '{"fixture":true}'::jsonb AS m) v
            """, scenario, plan, date, staff);
        var wrong = new PilotRunReservations.StartRequest("EXPERIMENTAL", plan, scenario, date, 2, 60000L, "fixed", "PACED");
        assertThat(start("first", json.writeValueAsString(wrong)).getStatus()).isEqualTo(422);

        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> start("first", body));
            var two = pool.submit(() -> start("first", body));
            var created = one.get();
            var replayed = two.get();
            assertThat(created.getStatus()).isEqualTo(202);
            assertThat(replayed.getStatus()).isEqualTo(202);
            assertThat(created.getContentAsString()).isEqualTo(replayed.getContentAsString());
            mvc.perform(get(created.getHeader("Location")).with(user("operator")
                .authorities(new SimpleGrantedAuthority("RUN_READ")))).andExpect(status().isOk());
        }
        assertThat(start("first", json.writeValueAsString(wrong)).getStatus()).isEqualTo(409);
        assertThat(start("other", body).getStatus()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.run", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.execution_attempt", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM integration.pilot_start_command", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT input_manifest->>'fixture' FROM simulation.run", String.class)).isEqualTo("true");
    }

    private org.springframework.mock.web.MockHttpServletResponse start(String key, String request) throws Exception {
        return mvc.perform(post("/api/v1/staff/runs").with(csrf()).with(user(new Operator(operatorId)))
            .header("Idempotency-Key", key).contentType("application/json").content(request)).andReturn().getResponse();
    }
}
