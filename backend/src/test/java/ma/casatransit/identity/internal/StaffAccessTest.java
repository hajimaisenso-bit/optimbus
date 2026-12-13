package ma.casatransit.identity.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration",
    "APP_BOOTSTRAP_USERNAME=", "APP_BOOTSTRAP_PASSWORD="
})
@AutoConfigureMockMvc
@Testcontainers
@Transactional
class StaffAccessTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;
    @Autowired StaffAccounts accounts;
    UUID user;
    static final String PASSWORD = "test-only-password-for-auth";

    @BeforeEach
    void account() {
        user = UUID.randomUUID();
        jdbc.update("INSERT INTO identity.staff_user(id, username, display_name, password_hash, status) VALUES (?, 'operator', 'Operator', ?, 'ACTIVE')",
            user, encoder.encode(PASSWORD));
        jdbc.update("INSERT INTO identity.user_role VALUES (?, 'DISPATCHER')", user);
    }

    record Csrf(Cookie cookie, String token) {}

    Csrf csrf(MockHttpSession session) throws Exception {
        var response = mvc.perform(get("/api/v1/auth/csrf").session(session))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
            .andReturn().getResponse();
        assertThat(json.readTree(response.getContentAsString()).get("headerName").asText()).isEqualTo("X-CSRF-TOKEN");
        return new Csrf(response.getCookie("XSRF-TOKEN"), json.readTree(response.getContentAsString()).get("token").asText());
    }

    void login(MockHttpSession session) throws Exception {
        var token = csrf(session);
        mvc.perform(post("/api/v1/auth/login").session(session).cookie(token.cookie())
            .header("X-CSRF-TOKEN", token.token()).contentType("application/json")
            .content(json.writeValueAsString(java.util.Map.of("username", "operator", "password", PASSWORD))))
            .andExpect(status().isOk()).andExpect(jsonPath("roles[0]").value("DISPATCHER"))
            .andExpect(jsonPath("permissions").isArray()).andExpect(jsonPath("password").doesNotExist());
    }

    @Test
    void anonymousAndCsrfBoundaries() throws Exception {
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        mvc.perform(post("/api/v1/auth/login").contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        var session = new MockHttpSession();
        var token = csrf(session);
        mvc.perform(post("/api/v1/auth/login").session(session).cookie(token.cookie())
            .header("X-CSRF-TOKEN", token.token()).contentType("application/json")
            .content("{\"username\":\"operator\",\"password\":\"wrong\",\"role\":\"ADMIN\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void sessionsRotateAndLogoutRequiresFreshCsrf() throws Exception {
        var session = new MockHttpSession();
        String before = session.getId();
        var oldToken = csrf(session);
        login(session);
        assertThat(session.getId()).isNotEqualTo(before);
        mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("id").value(user.toString()));
        var forbiddenToken = csrf(session);
        mvc.perform(post("/api/v1/staff/network-imports").session(session).cookie(forbiddenToken.cookie())
            .header("X-CSRF-TOKEN", forbiddenToken.token())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/staff/users").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/logout").session(session).cookie(oldToken.cookie())
            .header("X-CSRF-TOKEN", oldToken.token())).andExpect(status().isForbidden());
        var token = csrf(session);
        mvc.perform(post("/api/v1/auth/logout").session(session).cookie(token.cookie())
            .header("X-CSRF-TOKEN", token.token())).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM identity.audit_entry WHERE actor_user_id = ? AND action IN ('LOGIN','LOGOUT')", Integer.class, user)).isEqualTo(2);
    }

    @Test
    void invalidAndOversizedPasswordsHaveGenericFailure() throws Exception {
        var session = new MockHttpSession();
        for (String password : new String[]{"wrong", "x".repeat(100), "é".repeat(40)}) {
            var token = csrf(session);
            mvc.perform(post("/api/v1/auth/login").session(session).cookie(token.cookie())
                .header("X-CSRF-TOKEN", token.token()).contentType("application/json")
                .content(json.writeValueAsString(java.util.Map.of("username", "operator", "password", password))))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("code").value("INVALID_CREDENTIALS"));
        }
    }

    @Test
    void disabledAccountsLoseExistingSessionAccess() throws Exception {
        var session = new MockHttpSession();
        login(session);
        jdbc.update("UPDATE identity.staff_user SET status = 'DISABLED' WHERE id = ?", user);
        mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isUnauthorized());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void bootstrapDoesNotOverwriteExistingAccountOrGrantApproval() {
        accounts.bootstrap("operator", "a-different-strong-password");
        assertThat(encoder.matches(PASSWORD, accounts.loadUserByUsername("operator").password())).isTrue();
        accounts.bootstrap("new-operator", "a-strong-bootstrap-password");
        assertThat(accounts.loadUserByUsername("new-operator").view().permissions())
            .contains("NETWORK_READ", "NETWORK_WRITE", "RUN_START").doesNotContain("PLAN_PUBLISH", "PLAN_REVIEW");
    }
}
