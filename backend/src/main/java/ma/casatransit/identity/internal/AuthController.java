package ma.casatransit.identity.internal;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {
    private final AuthenticationManager manager;
    private final SessionAuthenticationStrategy sessionStrategy;
    private final HttpSessionSecurityContextRepository contexts;
    private final StaffAccounts accounts;
    private final ApiFailures failures;

    AuthController(AuthenticationManager manager, SessionAuthenticationStrategy sessionStrategy,
            HttpSessionSecurityContextRepository contexts, StaffAccounts accounts, ApiFailures failures) {
        this.manager = manager;
        this.sessionStrategy = sessionStrategy;
        this.contexts = contexts;
        this.accounts = accounts;
        this.failures = failures;
    }

    record LoginRequest(String username, String password) {
        LoginRequest {
            if (username == null || username.isBlank() || username.length() > 160
                    || password == null || password.isEmpty() || password.length() > 512) {
                throw new IllegalArgumentException("Invalid login input");
            }
        }
    }

    @GetMapping("/csrf")
    Map<String, String> csrf(CsrfToken token, HttpServletRequest request, HttpServletResponse response) {
        var cookie = new Cookie("XSRF-TOKEN", token.getToken());
        cookie.setPath("/");
        cookie.setSecure(request.isSecure());
        cookie.setAttribute("SameSite", "Lax");
        response.addCookie(cookie);
        response.setHeader("Cache-Control", "no-store");
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @PostMapping("/login")
    StaffAccounts.View login(@RequestBody LoginRequest input, HttpServletRequest request,
                            HttpServletResponse response) {
        final org.springframework.security.core.Authentication authentication;
        try {
            if (input.password().getBytes(StandardCharsets.UTF_8).length > 72) {
                throw new BadCredentialsException("Invalid credentials");
            }
            authentication = manager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(input.username(), input.password()));
        } catch (AuthenticationException e) {
            accounts.audit(null, "LOGIN", "DENIED");
            throw e;
        }
        sessionStrategy.onAuthentication(authentication, request, response);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        var staff = (StaffAccounts.Staff) authentication.getPrincipal();
        accounts.audit(staff.view().id(), "LOGIN", "SUCCESS");
        var clearOut = new Cookie(DevSessionFilter.LOGGED_OUT_COOKIE, "");
        clearOut.setPath("/");
        clearOut.setMaxAge(0);
        response.addCookie(clearOut);
        response.setHeader("Cache-Control", "no-store");
        return staff.view();
    }

    @GetMapping("/me")
    StaffAccounts.View me(@AuthenticationPrincipal StaffAccounts.Staff staff, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return staff.view();
    }

    @ExceptionHandler(AuthenticationException.class)
    void badCredentials(HttpServletResponse response) throws IOException {
        failures.write(response, 401, "INVALID_CREDENTIALS", "Invalid username or password.");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    void invalidInput(HttpServletResponse response) throws IOException {
        failures.write(response, 400, "INVALID_REQUEST", "A valid username and password are required.");
    }
}
