package by.regsales.auth;
import by.regsales.domain.*;
import by.regsales.repository.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
@ExtendWith(MockitoExtension.class)
class GoogleAccountServiceTest {
    @Mock OAuthIdentityRepository identities;
    @Mock AppUserRepository users;
    @Mock RoleRepository roles;
    @Mock OidcUser google;
    @InjectMocks GoogleAccountService service;
    void claims() { when(google.getSubject()).thenReturn("subject-123");when(google.getEmail()).thenReturn("person@example.com");when(google.getEmailVerified()).thenReturn(true); }
    @Test void rejectsUnverifiedEmail() {when(google.getSubject()).thenReturn("subject-123");when(google.getEmail()).thenReturn("person@example.com");when(google.getEmailVerified()).thenReturn(false);assertThatThrownBy(()->service.resolve(google)).isInstanceOf(OAuth2AuthenticationException.class);verifyNoInteractions(identities,users);}
    @Test void rejectsUnknownGoogleAccountWithoutCreatingOrLinkingUsers() {
        claims();
        assertThatThrownBy(()->service.resolve(google)).isInstanceOf(OAuth2AuthenticationException.class);
        verifyNoInteractions(users,roles);
        verify(identities,never()).saveAndFlush(any());
    }
    @Test void returnsSameAccountForKnownSubjectAndRejectsDisabledAccount() {
        claims();var role=new Role();role.setCode(RoleCode.ANALYST);var user=new AppUser();user.setId(4L);user.setLogin("analyst");user.setRole(role);var identity=new OAuthIdentity();identity.setUser(user);when(identities.findByProviderAndSubject("google","subject-123")).thenReturn(Optional.of(identity));
        assertThat(service.resolve(google).getId()).isEqualTo(4L);verifyNoInteractions(users);user.setActive(false);assertThatThrownBy(()->service.resolve(google)).isInstanceOf(OAuth2AuthenticationException.class);
    }
}
