package by.regsales.auth;

import by.regsales.domain.*;
import by.regsales.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class GoogleAccountLinkIntegrationTest {
    @Autowired GoogleAccountService googleAccounts;
    @Autowired AppUserRepository users;
    @Autowired RoleRepository roles;
    @Autowired OAuthIdentityRepository identities;

    private OidcUser google(String subject, String email) {
        var google = mock(OidcUser.class);
        when(google.getSubject()).thenReturn(subject);
        when(google.getEmail()).thenReturn(email);
        when(google.getEmailVerified()).thenReturn(true);
        return google;
    }

    @Test void firstVerifiedGmailLoginPersistsLinkAndLaterLoginsUseTheSameSubject() {
        var suffix = UUID.randomUUID().toString();
        var role = roles.findByCode(RoleCode.MANAGER).orElseGet(() -> {
            var created = new Role(); created.setCode(RoleCode.MANAGER); created.setName("Менеджер");
            return roles.saveAndFlush(created);
        });
        var user = new AppUser(); user.setLogin("google-" + suffix);
        user.setEmail("employee-" + suffix + "@gmail.com");
        user.setFullName("Сотрудник Google"); user.setRole(role); user.setPasswordHash("unchanged");
        users.saveAndFlush(user);
        var subject = "subject-" + suffix;
        var before = users.count();
        assertThat(googleAccounts.resolve(google(subject, user.getEmail().toUpperCase(java.util.Locale.ROOT))).getId()).isEqualTo(user.getId());
        var link = identities.findByProviderAndSubject("google", subject).orElseThrow();
        assertThat(link.getUser().getId()).isEqualTo(user.getId());
        assertThat(users.count()).isEqualTo(before);
        assertThat(user.getPasswordHash()).isEqualTo("unchanged");
        assertThat(user.getRole().getCode()).isEqualTo(RoleCode.MANAGER);
        assertThat(googleAccounts.resolve(google(subject, user.getEmail())).getId()).isEqualTo(user.getId());
        assertThat(identities.findByProviderAndSubject("google", subject).orElseThrow().getId()).isEqualTo(link.getId());
        assertThatThrownBy(() -> googleAccounts.resolve(google("another-" + suffix, user.getEmail())))
                .isInstanceOf(OAuth2AuthenticationException.class);
        user.setActive(false); users.saveAndFlush(user);
        assertThatThrownBy(() -> googleAccounts.resolve(google(subject, user.getEmail())))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }
}
