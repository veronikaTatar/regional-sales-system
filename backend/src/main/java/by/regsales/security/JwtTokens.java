package by.regsales.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.stereotype.Component;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;

@Component
public class JwtTokens {
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    public JwtTokens(@Value("${app.jwt.secret:}") String configured) {
        byte[] bytes;
        if (configured.isBlank()) {
            bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
            org.slf4j.LoggerFactory.getLogger(JwtTokens.class).warn("JWT_SECRET is unset: using a temporary development signing key. Tokens will expire on server restart. Configure a persistent Base64 key for deployment.");
        } else {
            try { bytes = Base64.getDecoder().decode(configured); }
            catch (IllegalArgumentException e) { throw new IllegalStateException("JWT_SECRET must be Base64", e); }
            if (bytes.length < 32) throw new IllegalStateException("JWT_SECRET must contain at least 32 random bytes in Base64");
        }
        var key = new SecretKeySpec(bytes, "HmacSHA256");
        encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        var verifier = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        verifier.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(Duration.ZERO),
                new JwtIssuerValidator("regional-sales"), new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains("regional-sales-api"))));
        decoder = verifier;
    }
    public String access(Long userId, String grant, long version, Instant expires) {
        var claims = JwtClaimsSet.builder().issuer("regional-sales").audience(List.of("regional-sales-api"))
                .subject(userId.toString()).issuedAt(Instant.now()).expiresAt(expires).id(UUID.randomUUID().toString())
                .claim("sid", grant).claim("ver", version).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).type("JWT").build(), claims)).getTokenValue();
    }
    public Jwt verify(String token) { return decoder.decode(token); }
}
