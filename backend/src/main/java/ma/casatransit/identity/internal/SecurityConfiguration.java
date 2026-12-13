package ma.casatransit.identity.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import java.util.List;

@Configuration
class SecurityConfiguration {
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }

    @Bean AuthenticationManager authenticationManager(StaffAccounts accounts, PasswordEncoder encoder) {
        var provider = new DaoAuthenticationProvider(accounts);
        provider.setPasswordEncoder(encoder);
        return new ProviderManager(provider);
    }

    @Bean HttpSessionCsrfTokenRepository csrfRepository() {
        var repository = new HttpSessionCsrfTokenRepository();
        repository.setHeaderName("X-CSRF-TOKEN");
        return repository;
    }

    @Bean HttpSessionSecurityContextRepository contextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean SessionAuthenticationStrategy sessionStrategy(HttpSessionCsrfTokenRepository csrf) {
        return new CompositeSessionAuthenticationStrategy(List.of(
            new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(csrf)));
    }

    @Bean SecurityFilterChain filterChain(HttpSecurity http, HttpSessionCsrfTokenRepository csrf,
            HttpSessionSecurityContextRepository context, StaffAccounts accounts, ApiFailures failures,
            @Value("${app.dev.auto-session:false}") boolean devAutoSession,
            @Value("${APP_BOOTSTRAP_USERNAME:}") String bootstrapUsername) throws Exception {
        var devFilter = new DevSessionFilter(devAutoSession, bootstrapUsername, accounts, context);
        return http
            .csrf(c -> c.csrfTokenRepository(csrf).ignoringRequestMatchers("/internal/v1/runs/**", "/internal/v1/artifacts/*", "/internal/v1/telemetry/**"))
            .securityContext(c -> c.securityContextRepository(context))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/api/v1/auth/csrf", "/api/v1/auth/login").permitAll()
                .requestMatchers("/api/v1/auth/me").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/staff/network-versions/**").hasAuthority("NETWORK_READ")
                .requestMatchers(HttpMethod.GET, "/api/v1/staff/replay/pilot").hasAuthority("RUN_READ")
                .requestMatchers(HttpMethod.POST, "/api/v1/staff/runs/releases/73b").hasAuthority("RUN_RELEASE")
                .requestMatchers(HttpMethod.POST, "/internal/v1/runs/*/attempts/*/event-batches", "/internal/v1/runs/*/attempts/*/status", "/internal/v1/telemetry/batches").permitAll()
                .requestMatchers(HttpMethod.GET, "/internal/v1/artifacts/*").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/staff/runs", "/api/v1/staff/operations/scenario").hasAuthority("RUN_START")
                .requestMatchers(HttpMethod.GET, "/ws", "/api/v1/staff/operations/active-context",
                    "/api/v1/staff/runs/*", "/api/v1/staff/runs/*/snapshot",
                    "/api/v1/staff/runs/*/vehicles/*").hasAuthority("RUN_READ")
                .requestMatchers(HttpMethod.GET, "/api/v1/staff/map-config").hasAuthority("NETWORK_READ")
                .requestMatchers("/api/v1/staff/network-imports/**").hasAuthority("NETWORK_WRITE")
                .anyRequest().denyAll())
            .exceptionHandling(e -> e
                .authenticationEntryPoint((request, response, exception) ->
                    failures.write(response, 401, "UNAUTHENTICATED", "Please sign in."))
                .accessDeniedHandler((request, response, exception) ->
                    failures.write(response, 403, "FORBIDDEN", "Access denied or invalid CSRF token.")))
            .logout(l -> l.logoutUrl("/api/v1/auth/logout").deleteCookies("JSESSIONID", "XSRF-TOKEN")
                .logoutSuccessHandler((request, response, authentication) -> {
                    if (authentication == null) {
                        failures.write(response, 401, "UNAUTHENTICATED", "Please sign in.");
                    } else {
                        var staff = (StaffAccounts.Staff) authentication.getPrincipal();
                        accounts.audit(staff.view().id(), "LOGOUT", "SUCCESS");
                        if (devAutoSession) {
                            var outCookie = new jakarta.servlet.http.Cookie(DevSessionFilter.LOGGED_OUT_COOKIE, "1");
                            outCookie.setPath("/");
                            outCookie.setHttpOnly(true);
                            outCookie.setAttribute("SameSite", "Lax");
                            response.addCookie(outCookie);
                        }
                        response.setStatus(204);
                    }
                }))
            .addFilterBefore(devFilter, org.springframework.security.web.access.intercept.AuthorizationFilter.class)
            .addFilterBefore(new AccountStatusFilter(accounts, failures), LogoutFilter.class)
            .build();
    }

    @Bean ApplicationRunner bootstrap(StaffAccounts accounts,
            @Value("${APP_BOOTSTRAP_USERNAME:operator}") String username,
            @Value("${APP_BOOTSTRAP_PASSWORD:operator}") String password) {
        return args -> accounts.bootstrap(username, password);
    }
}
