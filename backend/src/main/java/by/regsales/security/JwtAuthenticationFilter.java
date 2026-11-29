package by.regsales.security;
import by.regsales.repository.AuthGrantRepository;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.time.Instant;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtTokens jwt;
    private final AuthGrantRepository grants;
    private final TransactionTemplate transaction;
    public JwtAuthenticationFilter(JwtTokens jwt, AuthGrantRepository grants, PlatformTransactionManager manager) {
        this.jwt=jwt;this.grants=grants;this.transaction=new TransactionTemplate(manager);this.transaction.setReadOnly(true);
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws IOException,ServletException {
        var header=request.getHeader("Authorization");
        if (header!=null) {
            try {
                if (!header.startsWith("Bearer ")) throw new IllegalArgumentException();
                var claims=jwt.verify(header.substring(7));
                if (claims.getExpiresAt()==null || claims.getIssuedAt()==null || claims.getSubject()==null || claims.getClaimAsString("sid")==null) throw new IllegalArgumentException();
                AppPrincipal principal=transaction.execute(status -> {
                    var grant=grants.findById(claims.getClaimAsString("sid")).orElseThrow();
                    var user=grant.getUser();
                    if (!(claims.getClaim("ver") instanceof Number) || grant.isRevoked() || !grant.getExpiresAt().isAfter(Instant.now()) || !user.isActive()
                            || !claims.getSubject().equals(user.getId().toString())
                            || ((Number)claims.getClaim("ver")).longValue()!=user.getSessionVersion()
                            || grant.getAccountVersion()!=user.getSessionVersion()) throw new IllegalArgumentException();
                    return new AppPrincipal(user);
                });
                var context=SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal,null,principal.getAuthorities()));
                SecurityContextHolder.setContext(context);
            } catch (org.springframework.security.oauth2.jwt.JwtException | IllegalArgumentException | java.util.NoSuchElementException e) {
                SecurityContextHolder.clearContext();
                response.setHeader("WWW-Authenticate","Bearer");response.setStatus(401);response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"code\":\"INVALID_ACCESS\",\"message\":\"Токен доступа недействителен или истёк\"}");return;
            }
        }
        chain.doFilter(request,response);
    }
}
