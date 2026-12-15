package by.regsales.auth;

import by.regsales.domain.*;
import by.regsales.repository.*;
import org.junit.jupiter.api.Test;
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
    @Mock OidcUser google;
    @InjectMocks GoogleAccountService service;

    void claims(String email, boolean verified) {
        when(google.getSubject()).thenReturn("subject-123");
        when(google.getEmail()).thenReturn(email);
        when(google.getEmailVerified()).thenReturn(verified);
    }

    AppUser account() {
        var role = new Role(); role.setCode(RoleCode.MANAGER);
        var user = new AppUser(); user.setId(4L); user.setLogin("manager");
        user.setRole(role); user.setEmail("employee@gmail.com");
        user.setPasswordHash("existing-password-hash");
        return user;
    }

    @Test void rejectsUnverifiedEmailBeforeLookingUpAccounts() {
        claims("employee@gmail.com", false);
        assertThatThrownBy(() -> service.resolve(google)).isInstanceOf(OAuth2AuthenticationException.class);
        verifyNoInteractions(identities, users);
    }

    @Test void rejectsUnknownGmailWithoutCreatingUsersOrIdentities() {
        claims("unknown@gmail.com", true);
        assertThatThrownBy(() -> service.resolve(google)).isInstanceOf(OAuth2AuthenticationException.class);
        verify(users).findByEmailForUpdate("unknown@gmail.com");
        verify(users, never()).save(any());
        verify(users, never()).saveAndFlush(any());
        verify(identities, never()).saveAndFlush(any());
    }

    @Test void linksVerifiedGmailToExistingAccountWithoutChangingPasswordOrRole() {
        claims("Employee@GMAIL.COM", true);
        var user = account();
        when(users.findByEmailForUpdate("employee@gmail.com")).thenReturn(Optional.of(user));
        var principal = service.resolve(google);
        assertThat(principal.getId()).isEqualTo(user.getId());
        var saved = ArgumentCaptor.forClass(OAuthIdentity.class);
        verify(identities).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getProvider()).isEqualTo("google");
        assertThat(saved.getValue().getSubject()).isEqualTo("subject-123");
        assertThat(saved.getValue().getUser()).isSameAs(user);
        assertThat(user.getPasswordHash()).isEqualTo("existing-password-hash");
        assertThat(user.getRole().getCode()).isEqualTo(RoleCode.MANAGER);
        verify(users, never()).save(any());
        verify(users, never()).saveAndFlush(any());
    }

    @Test void rejectsDisabledLocalAccountBeforeCreatingLink() {
        claims("employee@gmail.com", true);
        var user = account(); user.setActive(false);
        when(users.findByEmailForUpdate("employee@gmail.com")).thenReturn(Optional.of(user));
        assertThatThrownBy(() -> service.resolve(google)).isInstanceOf(OAuth2AuthenticationException.class);
        verify(identities, never()).saveAndFlush(any());
    }

    @Test void doesNotLinkGoogleVerifiedThirdPartyEmailWithoutExistingSubject() {
        claims("employee@example.com", true);
        assertThatThrownBy(() -> service.resolve(google)).isInstanceOf(OAuth2AuthenticationException.class);
        verifyNoInteractions(users);
        verify(identities, never()).saveAndFlush(any());
    }

    @Test void doesNotAttachAnotherGoogleIdentityToAlreadyLinkedAccount() {
        claims("employee@gmail.com", true);
        var user = account();
        when(users.findByEmailForUpdate("employee@gmail.com")).thenReturn(Optional.of(user));
        when(identities.existsByProviderAndUserId("google", user.getId())).thenReturn(true);
        assertThatThrownBy(() -> service.resolve(google)).isInstanceOf(OAuth2AuthenticationException.class);
        verify(identities, never()).saveAndFlush(any());
    }

    @Test void returnsSameAccountForKnownSubjectAndRejectsDisabledAccount() {
        claims("employee@example.com", true);
        var user = account(); var identity = new OAuthIdentity(); identity.setUser(user);
        when(identities.findByProviderAndSubject("google", "subject-123")).thenReturn(Optional.of(identity));
        assertThat(service.resolve(google).getId()).isEqualTo(4L);
        verifyNoInteractions(users);
        verify(identities, never()).saveAndFlush(any());
        user.setActive(false);
        assertThatThrownBy(() -> service.resolve(google)).isInstanceOf(OAuth2AuthenticationException.class);
    }
}
