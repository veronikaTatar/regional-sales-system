package by.regsales.auth;

import by.regsales.domain.*;
import by.regsales.repository.*;
import by.regsales.security.*;
import by.regsales.common.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor
public class TokenService {
    private final AuthGrantRepository grants;
    private final RefreshSecretRepository secrets;
    private final AppUserRepository users;
    private final JwtTokens jwt;
    public record Pair(String accessToken, String refreshToken, long expiresIn, AuthDtos.UserView user) {}
    public static class TokenReuse extends ApiException {
        public TokenReuse() { super(HttpStatus.UNAUTHORIZED,"REFRESH_REUSED","Повторное использование refresh-токена. Войдите заново"); }
    }
    @Transactional
    public Pair start(Long userId) {
        var user = users.findById(userId).filter(AppUser::isActive).orElseThrow(TokenService::invalid);
        var grant = new AuthGrant(); grant.setId(UUID.randomUUID().toString()); grant.setUser(user);
        grant.setAccountVersion(user.getSessionVersion()); grant.setExpiresAt(Instant.now().plus(Duration.ofDays(7)));
        grants.save(grant); return issue(grant);
    }
    @Transactional(noRollbackFor=TokenReuse.class)
    public Pair refresh(String raw) {
        var hash = hash(raw);
        var id = secrets.grantId(hash).orElseThrow(TokenService::invalid);
        var grant = grants.lock(id).orElseThrow(TokenService::invalid);
        var secret = secrets.lock(hash).orElseThrow(TokenService::invalid);
        if (secret.isUsed()) { grant.setRevoked(true); throw new TokenReuse(); }
        var user = grant.getUser();
        if (grant.isRevoked() || !grant.getExpiresAt().isAfter(Instant.now()) || !user.isActive() || grant.getAccountVersion()!=user.getSessionVersion()) throw invalid();
        secret.setUsed(true); return issue(grant);
    }
    @Transactional
    public void revoke(String raw) {
        if (raw == null || raw.isBlank() || raw.length()>200) return;
        secrets.grantId(hash(raw)).flatMap(grants::lock).ifPresent(g -> g.setRevoked(true));
    }
    private Pair issue(AuthGrant grant) {
        var bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        var raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var secret = new RefreshSecret(); secret.setTokenHash(hash(raw)); secret.setGrant(grant); secrets.save(secret);
        var expires = Instant.now().plusSeconds(900);
        if (expires.isAfter(grant.getExpiresAt())) expires = grant.getExpiresAt();
        return new Pair(jwt.access(grant.getUser().getId(), grant.getId(), grant.getAccountVersion(), expires), raw,
                Math.max(0, Duration.between(Instant.now(),expires).toSeconds()), AuthDtos.UserView.from(grant.getUser()));
    }
    public static String hash(String raw) {
        if (raw == null || raw.isBlank() || raw.length()>200) throw invalid();
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static ApiException invalid() { return new ApiException(HttpStatus.UNAUTHORIZED,"INVALID_REFRESH","Войдите в систему заново"); }
}
