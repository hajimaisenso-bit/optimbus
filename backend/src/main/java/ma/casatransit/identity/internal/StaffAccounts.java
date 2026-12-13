package ma.casatransit.identity.internal;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;
import ma.casatransit.identity.StaffIdentity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class StaffAccounts implements UserDetailsService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;

    StaffAccounts(JdbcTemplate jdbc, PasswordEncoder encoder) {
        this.jdbc = jdbc;
        this.encoder = encoder;
    }

    record View(UUID id, String displayName, List<String> roles, List<String> permissions,
                String locale) implements Serializable {}

    record Staff(String username, String password, boolean enabled, View view) implements UserDetails, StaffIdentity {
        @Override public UUID staffId() { return view.id(); }
        @Override public String getUsername() { return username; }
        @Override public String getPassword() { return password; }
        @Override public boolean isEnabled() { return enabled; }
        @Override public Collection<? extends GrantedAuthority> getAuthorities() {
            return Stream.concat(view.permissions().stream(), view.roles().stream().map(r -> "ROLE_" + r))
                .map(SimpleGrantedAuthority::new).toList();
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Staff loadUserByUsername(String username) {
        return jdbc.query("SELECT * FROM identity.staff_user WHERE username = ?", (rs, index) -> {
            UUID id = rs.getObject("id", UUID.class);
            List<String> roles = jdbc.queryForList(
                "SELECT role_code FROM identity.user_role WHERE user_id = ? ORDER BY role_code", String.class, id);
            List<String> permissions = jdbc.queryForList("""
                SELECT DISTINCT rp.permission_code FROM identity.role_permission rp
                JOIN identity.user_role ur ON ur.role_code = rp.role_code
                WHERE ur.user_id = ? ORDER BY rp.permission_code
                """, String.class, id);
            return new Staff(rs.getString("username"), rs.getString("password_hash"),
                rs.getString("status").equals("ACTIVE"),
                new View(id, rs.getString("display_name"), roles, permissions, rs.getString("locale")));
        }, username.strip().toLowerCase(Locale.ROOT)).stream().findFirst()
            .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    @Transactional
    public void bootstrap(String username, String password) {
        if (username.isBlank() && password.isBlank()) return;
        if (username.isBlank() || username.length() > 160 || password.length() < 4
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException("Bootstrap requires a username and a password with at least 4 characters and at most 72 UTF-8 bytes");
        }
        UUID id = UUID.randomUUID();
        int inserted = jdbc.update("""
            INSERT INTO identity.staff_user(id, username, display_name, password_hash, status)
            VALUES (?, ?, ?, ?, 'ACTIVE') ON CONFLICT (username) DO NOTHING
            """, id, username.strip().toLowerCase(Locale.ROOT), username.strip(), encoder.encode(password));
        if (inserted == 0) return;
        jdbc.update("INSERT INTO identity.user_role VALUES (?, 'PLANNER'), (?, 'DISPATCHER')", id, id);
        audit(id, "ACCOUNT_BOOTSTRAP", "SUCCESS");
    }

    @Transactional
    public void audit(UUID user, String action, String outcome) {
        jdbc.update("INSERT INTO identity.audit_entry(id, actor_user_id, action, outcome) VALUES (?, ?, ?, ?)",
            UUID.randomUUID(), user, action, outcome);
    }
}
