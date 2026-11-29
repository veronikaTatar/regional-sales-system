package by.regsales.auth;
import by.regsales.security.AppPrincipal;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.authentication.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static by.regsales.auth.AuthDtos.*;
@io.swagger.v3.oas.annotations.security.SecurityRequirements
@RestController @RequestMapping("/api/auth") @RequiredArgsConstructor
public class AuthController {
    private final AuthService service;
    private final AuthenticationManager manager;
    private final TokenService tokens;
    private final TokenCookies cookies;
    public record AuthResponse(@com.fasterxml.jackson.annotation.JsonUnwrapped UserView user, String accessToken, long expiresIn, String tokenType) {}
    @Value("${app.google.client-id:}") private String googleId;
    @Value("${app.google.client-secret:}") private String googleSecret;
    @GetMapping("/csrf") public Map<String,String> csrf(CsrfToken token) { return Map.of("token",token.getToken(),"headerName",token.getHeaderName()); }
    @GetMapping("/providers") public Map<String,Boolean> providers() { return Map.of("google",!googleId.isBlank()&&!googleSecret.isBlank()); }
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name="csrf")
    @PostMapping("/register") public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest body,HttpServletRequest request,HttpServletResponse response) {
        var user=service.register(body);
        return ResponseEntity.status(201).body(issued(tokens.start(user.getId()),response));
    }
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name="csrf")
    @PostMapping("/login") public AuthResponse login(@Valid @RequestBody LoginRequest body,HttpServletRequest request,HttpServletResponse response) {
        try {
            var auth=manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(body.login().toLowerCase(Locale.ROOT),body.password()));
            var user = service.current(((AppPrincipal) auth.getPrincipal()).getId());
            return issued(tokens.start(user.getId()),response);
        } catch (org.springframework.security.core.AuthenticationException e) {
            throw new by.regsales.common.ApiException(HttpStatus.UNAUTHORIZED,"INVALID_CREDENTIALS","Неверный логин или пароль либо учётная запись отключена");
        }
    }
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
    @GetMapping("/me") public UserView me(@AuthenticationPrincipal AppPrincipal principal) {
        return UserView.from(service.current(principal.getId()));
    }
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name="csrf")
    @PostMapping("/password") public AuthResponse password(@AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody ChangePasswordRequest body, HttpServletResponse response) {
        var user = service.changePassword(principal, body);
        return issued(tokens.start(user.getId()), response);
    }
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name="csrf")
    @PostMapping("/refresh") public AuthResponse refresh(@CookieValue(name=TokenCookies.NAME,required=false) String refresh,HttpServletResponse response) {
        try { return issued(tokens.refresh(refresh),response); }
        catch (by.regsales.common.ApiException e) { cookies.clear(response); throw e; }
    }
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name="csrf")
    @PostMapping("/logout") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@CookieValue(name=TokenCookies.NAME,required=false) String refresh,HttpServletResponse response) {
        tokens.revoke(refresh);cookies.clear(response);
    }
    private AuthResponse issued(TokenService.Pair pair,HttpServletResponse response) {
        cookies.set(response,pair.refreshToken());
        return new AuthResponse(pair.user(),pair.accessToken(),pair.expiresIn(),"Bearer");
    }
}
