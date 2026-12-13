package ma.casatransit.identity.internal;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.web.filter.OncePerRequestFilter;

class AccountStatusFilter extends OncePerRequestFilter {
    private final StaffAccounts accounts;
    private final ApiFailures failures;

    AccountStatusFilter(StaffAccounts accounts, ApiFailures failures) {
        this.accounts = accounts;
        this.failures = failures;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                  FilterChain chain) throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if ((request.getRequestURI().startsWith("/api/") || request.getRequestURI().equals("/ws")) && authentication != null
                && authentication.getPrincipal() instanceof StaffAccounts.Staff staff) {
            try {
                var current = accounts.loadUserByUsername(staff.username());
                if (!current.enabled()) throw new UsernameNotFoundException("Disabled account");
                SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(current, null, current.getAuthorities()));
            } catch (UsernameNotFoundException e) {
                SecurityContextHolder.clearContext();
                var session = request.getSession(false);
                if (session != null) session.invalidate();
                failures.write(response, 401, "UNAUTHENTICATED", "Please sign in again.");
                return;
            } catch (DataAccessException e) {
                failures.write(response, 503, "STORAGE_UNAVAILABLE", "Staff access is temporarily unavailable.");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
