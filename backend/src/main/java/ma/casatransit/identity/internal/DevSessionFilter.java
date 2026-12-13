package ma.casatransit.identity.internal;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

class DevSessionFilter extends OncePerRequestFilter {
    static final String LOGGED_OUT_COOKIE = "casatransit_logged_out";

    private final boolean enabled;
    private final String devUsername;
    private final StaffAccounts accounts;
    private final HttpSessionSecurityContextRepository contexts;

    DevSessionFilter(boolean enabled, String devUsername, StaffAccounts accounts,
                     HttpSessionSecurityContextRepository contexts) {
        this.enabled = enabled;
        this.devUsername = devUsername;
        this.accounts = accounts;
        this.contexts = contexts;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (enabled && !devUsername.isBlank() && !request.getRequestURI().startsWith("/internal/")
                && SecurityContextHolder.getContext().getAuthentication() == null && !isLoggedOut(request)) {
            try {
                var staff = accounts.loadUserByUsername(devUsername);
                if (staff.isEnabled()) {
                    var auth = UsernamePasswordAuthenticationToken.authenticated(staff, null, staff.getAuthorities());
                    var context = SecurityContextHolder.createEmptyContext();
                    context.setAuthentication(auth);
                    SecurityContextHolder.setContext(context);
                    request.getSession(true);
                    contexts.saveContext(context, request, response);
                }
            } catch (Exception ignored) {
                // Fall back to explicit login if the bootstrap user has not been created yet.
            }
        }
        chain.doFilter(request, response);
    }

    private static boolean isLoggedOut(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return false;
        for (Cookie cookie : cookies) {
            if (LOGGED_OUT_COOKIE.equals(cookie.getName()) && "1".equals(cookie.getValue())) {
                return true;
            }
        }
        return false;
    }
}
