package by.regsales.auth;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import java.time.Duration;
@Component
public class TokenCookies {
    public static final String NAME="REGSALES_REFRESH";
    private final boolean secure;
    public TokenCookies(@Value("${COOKIE_SECURE:false}") boolean secure) { this.secure=secure; }
    public void set(HttpServletResponse response,String value) { cookie(response,value,Duration.ofDays(7)); }
    public void clear(HttpServletResponse response) { cookie(response,"",Duration.ZERO); }
    private void cookie(HttpServletResponse response,String value,Duration age) {
        response.addHeader(HttpHeaders.SET_COOKIE,ResponseCookie.from(NAME,value).httpOnly(true).secure(secure)
                .path("/api/auth").sameSite("Lax").maxAge(age).build().toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL,"no-store");
    }
}
