package by.regsales.auth;
import by.regsales.domain.*;
import by.regsales.repository.*;
import by.regsales.security.AppPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Locale;
@Service @RequiredArgsConstructor
public class GoogleAccountService {
    private final OAuthIdentityRepository identities;
    private final AppUserRepository users;
    @Transactional public AppPrincipal resolve(OidcUser google) {
        var subject=google.getSubject(); var email=google.getEmail();
        if (subject==null || subject.isBlank() || subject.length()>255 || !Boolean.TRUE.equals(google.getEmailVerified()) || email==null || email.isBlank() || email.length()>254) {
            throw failure("Google не подтвердил email пользователя");
        }
        var identity=identities.findByProviderAndSubject("google",subject).orElse(null);
        if (identity!=null) {
            if (!identity.getUser().isActive()) throw failure("Учётная запись отключена");
            return new AppPrincipal(identity.getUser(),google);
        }
        // Google is authoritative for Gmail ownership. A verified third-party
        // email alone is not sufficient to attach an existing local account.
        var normalizedEmail = email.strip().toLowerCase(Locale.ROOT);
        if (!normalizedEmail.endsWith("@gmail.com")) {
            throw failure("Для первого входа используйте Gmail, указанный администратором");
        }
        // Lock the local account while creating the link so concurrent first
        // sign-ins cannot attach different Google identities to the same user.
        var user = users.findByEmailForUpdate(normalizedEmail)
                .orElseThrow(() -> failure("Учётную запись с этой почтой должен создать администратор"));
        if (!user.isActive()) throw failure("Учётная запись отключена");
        if (identities.existsByProviderAndUserId("google", user.getId())) {
            throw failure("К учётной записи уже привязан другой Google-аккаунт");
        }
        var linked = new OAuthIdentity();
        linked.setProvider("google");
        linked.setSubject(subject);
        linked.setUser(user);
        identities.saveAndFlush(linked);
        return new AppPrincipal(user, google);
    }
    private OAuth2AuthenticationException failure(String message) { return new OAuth2AuthenticationException(new OAuth2Error("google_account_rejected"),message); }
}
