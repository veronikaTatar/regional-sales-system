package by.regsales.auth;
import by.regsales.domain.*;
import by.regsales.repository.*;
import by.regsales.security.AppPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service @RequiredArgsConstructor
public class GoogleAccountService {
    private final OAuthIdentityRepository identities;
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
        throw failure("Учётную запись создаёт администратор. Войдите по логину и паролю");
    }
    private OAuth2AuthenticationException failure(String message) { return new OAuth2AuthenticationException(new OAuth2Error("google_account_rejected"),message); }
}
