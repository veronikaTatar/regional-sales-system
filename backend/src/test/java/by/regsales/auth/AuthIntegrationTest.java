package by.regsales.auth;
import by.regsales.domain.*;
import by.regsales.repository.*;
import by.regsales.security.JwtTokens;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import java.time.Instant;
import java.util.UUID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"app.jwt.secret=QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVoxMjM0NTY3ODk=", "spring.datasource.url=jdbc:h2:mem:jwt_auth;MODE=MySQL;DB_CLOSE_DELAY=-1"}) @AutoConfigureMockMvc @ActiveProfiles("test")
class AuthIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AppUserRepository users;
    @Autowired RoleRepository roles;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtTokens jwt;
    @Autowired RefreshSecretRepository secrets;
    @Autowired AuthService accounts;
    org.springframework.test.web.servlet.request.RequestPostProcessor realCsrf() throws Exception {
        var r=mvc.perform(get("/api/auth/csrf")).andReturn();
        var token=json.readTree(r.getResponse().getContentAsByteArray()).get("token").asText();
        return request -> { request.setCookies(java.util.stream.Stream.concat(java.util.Arrays.stream(request.getCookies()==null?new Cookie[0]:request.getCookies()), java.util.Arrays.stream(r.getResponse().getCookies())).toArray(Cookie[]::new)); request.addHeader("X-CSRF-TOKEN",token); return request; };
    }
    @BeforeEach void roles() { for(var code:RoleCode.values()) if(roles.findByCode(code).isEmpty()) {var role=new Role();role.setCode(code);role.setName(code.name());roles.save(role);} }
    String login() {return "jwt_"+UUID.randomUUID().toString().replace("-","");}
    String registration(String login) {return "{\"login\":\""+login+"\",\"email\":\""+login+"@example.com\",\"fullName\":\"Тестовый пользователь\",\"password\":\"Password123!\"}";}
    MvcResult register(String login) throws Exception {
        accounts.createLocalAccount(login, login+"@example.com", "Тестовый пользователь", "Password123!", RoleCode.MANAGER);
        return mvc.perform(post("/api/auth/login").with(realCsrf()).contentType("application/json")
                .content("{\"login\":\""+login+"\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk()).andReturn();
    }
    String access(MvcResult r) throws Exception { return json.readTree(r.getResponse().getContentAsByteArray()).get("accessToken").asText(); }
    Cookie refresh(MvcResult r) { return r.getResponse().getCookie(TokenCookies.NAME); }
    @Test void passwordChangeWorksForEveryRoleAndReplacesJwtGrant() throws Exception {
        for (var role : RoleCode.values()) {
            var name=login(); var first=register(name); var oldToken=access(first);
            var account=users.findByLogin(name).orElseThrow();
            account.setRole(roles.findByCode(role).orElseThrow()); users.saveAndFlush(account);
            var wrong="{\"currentPassword\":\"wrong-password\",\"newPassword\":\"NewPassword123!\",\"confirmPassword\":\"NewPassword123!\"}";
            mvc.perform(post("/api/auth/password").header("Authorization","Bearer "+oldToken).with(realCsrf())
                    .contentType("application/json").content(wrong)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.currentPassword").exists());
            var valid=wrong.replace("wrong-password","Password123!");
            var changed=mvc.perform(post("/api/auth/password").header("Authorization","Bearer "+oldToken).with(realCsrf())
                    .contentType("application/json").content(valid)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.hasPassword").value(true)).andReturn();
            mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+oldToken)).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/auth/refresh").cookie(refresh(first)).with(realCsrf())).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+access(changed))).andExpect(status().isOk());
            mvc.perform(post("/api/auth/refresh").cookie(refresh(changed)).with(realCsrf())).andExpect(status().isOk());
            mvc.perform(post("/api/auth/login").with(realCsrf()).contentType("application/json")
                    .content("{\"login\":\""+name+"\",\"password\":\"Password123!\"}")).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/auth/login").with(realCsrf()).contentType("application/json")
                    .content("{\"login\":\""+name+"\",\"password\":\"NewPassword123!\"}")).andExpect(status().isOk());
        }
    }
    @Test void publicEndpointsAndAnonymousAccess() throws Exception {
        var result=mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty()).andReturn();
        assertThat(result.getRequest().getSession(false)).isNull();
        mvc.perform(get("/api/auth/providers")).andExpect(status().isOk()).andExpect(jsonPath("$.google").value(false));
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/register").contentType("application/json").content(registration(login()))).andExpect(status().isForbidden());
    }
    @Test void passwordValidationDoesNotChangeCredentialsOrRevokeValidTokens() throws Exception {
        var name=login(); var first=register(name); var token=access(first);
        var requests=java.util.List.of(
                new AuthDtos.ChangePasswordRequest("Password123!", "short", "short"),
                new AuthDtos.ChangePasswordRequest("Password123!", "NewPassword123!", "Different123!"),
                new AuthDtos.ChangePasswordRequest("Password123!", "Password123!", "Password123!"),
                new AuthDtos.ChangePasswordRequest("Password123!", "я".repeat(37), "я".repeat(37)));
        var fields=java.util.List.of("newPassword", "confirmPassword", "newPassword", "newPassword");
        for (int i=0;i<requests.size();i++) {
            mvc.perform(post("/api/auth/password").header("Authorization","Bearer "+token).with(realCsrf())
                    .contentType("application/json").content(json.writeValueAsBytes(requests.get(i))))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors."+fields.get(i)).exists());
            assertThat(encoder.matches("Password123!",users.findByLogin(name).orElseThrow().getPasswordHash())).isTrue();
            mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+token)).andExpect(status().isOk());
        }
        var valid=new AuthDtos.ChangePasswordRequest("Password123!", "я".repeat(36), "я".repeat(36));
        mvc.perform(post("/api/auth/password").header("Authorization","Bearer "+token)
                .contentType("application/json").content(json.writeValueAsBytes(valid))).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/password").with(realCsrf()).contentType("application/json")
                .content(json.writeValueAsBytes(valid))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/password").header("Authorization","Bearer "+token).with(realCsrf())
                .contentType("application/json").content(json.writeValueAsBytes(valid))).andExpect(status().isOk());
        assertThat(encoder.matches(valid.newPassword(),users.findByLogin(name).orElseThrow().getPasswordHash())).isTrue();
    }
    @Test void loginIssuesJwtAndHttpOnlyRefreshWithoutHttpSession() throws Exception {
        var login=login(); var r=register(login);var token=access(r);var cookie=refresh(r);
        assertThat(r.getRequest().getSession(false)).isNull();assertThat(token.split("\\.")).hasSize(3);
        assertThat(cookie.isHttpOnly()).isTrue();assertThat(cookie.getPath()).isEqualTo("/api/auth");assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
        assertThat(r.getResponse().getContentAsString()).doesNotContain(cookie.getValue());
        assertThat(secrets.existsById(TokenService.hash(cookie.getValue()))).isTrue();
        var user=users.findByLogin(login).orElseThrow();assertThat(encoder.matches("Password123!",user.getPasswordHash())).isTrue();
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+token)).andExpect(status().isOk()).andExpect(jsonPath("$.login").value(login));
        mvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/register").with(realCsrf()).contentType("application/json").content(registration(login))).andExpect(status().isUnauthorized());
    }
    @Test void rejectsInvalidSignatureExpiredAccessAndWrongPassword() throws Exception {
        var login=login();var r=register(login);var token=access(r);
        mvc.perform(post("/api/auth/login").with(realCsrf()).contentType("application/json").content("{\"login\":\""+login+"\",\"password\":\"wrongpass\"}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+token.substring(0,token.lastIndexOf('.')+1)+"invalid")).andExpect(status().isUnauthorized());
        var parsed=com.nimbusds.jwt.SignedJWT.parse(token);
        var expiredClaims=new com.nimbusds.jwt.JWTClaimsSet.Builder(parsed.getJWTClaimsSet()).issueTime(java.util.Date.from(Instant.now().minusSeconds(20))).expirationTime(java.util.Date.from(Instant.now().minusSeconds(10))).build();
        var expiredJwt=new com.nimbusds.jwt.SignedJWT(parsed.getHeader(),expiredClaims);
        expiredJwt.sign(new com.nimbusds.jose.crypto.MACSigner(java.util.Base64.getDecoder().decode("QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVoxMjM0NTY3ODk=")));
        var expired=expiredJwt.serialize();
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+expired)).andExpect(status().isUnauthorized());
    }
    @Test void refreshRotatesAndReusingOldRefreshRevokesTheWholeLogin() throws Exception {
        var first=register(login());
        var next=mvc.perform(post("/api/auth/refresh").cookie(refresh(first)).with(realCsrf())).andExpect(status().isOk()).andReturn();
        assertThat(refresh(next).getValue()).isNotEqualTo(refresh(first).getValue());
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+access(next))).andExpect(status().isOk());
        mvc.perform(post("/api/auth/refresh").cookie(refresh(first)).with(realCsrf())).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("REFRESH_REUSED"));
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+access(next))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").cookie(refresh(next)).with(realCsrf())).andExpect(status().isUnauthorized());
    }
    @Test void logoutRevokesAccessAndRefreshAndRequiresCsrf() throws Exception {
        var r=register(login());
        mvc.perform(post("/api/auth/logout").cookie(refresh(r))).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").cookie(refresh(r)).with(realCsrf())).andExpect(status().isNoContent()).andExpect(cookie().maxAge(TokenCookies.NAME,0));
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+access(r))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").cookie(refresh(r)).with(realCsrf())).andExpect(status().isUnauthorized());
    }
    @Test void permissionsBlockingAndPasswordRevocationAreImmediate() throws Exception {
        var login=login();var r=register(login);var token=access(r);var user=users.findByLogin(login).orElseThrow();
        user.setRole(roles.findByCode(RoleCode.ADMIN).orElseThrow());users.saveAndFlush(user);
        mvc.perform(get("/api/users").header("Authorization","Bearer "+token)).andExpect(status().isOk());
        user.setRole(roles.findByCode(RoleCode.MANAGER).orElseThrow());users.saveAndFlush(user);
        mvc.perform(get("/api/users").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        user.setSessionVersion(user.getSessionVersion()+1);users.saveAndFlush(user);
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").cookie(refresh(r)).with(realCsrf())).andExpect(status().isUnauthorized());
        var other=register(login());user=users.findByLogin(json.readTree(other.getResponse().getContentAsByteArray()).get("login").asText()).orElseThrow();
        user.setActive(false);users.saveAndFlush(user);
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+access(other))).andExpect(status().isUnauthorized());
    }
    @Test void selfRegistrationIsClosedForAnonymousAndEveryRole() throws Exception {
        var count=users.count();
        mvc.perform(post("/api/auth/register").with(realCsrf()).contentType("application/json")
                .content(registration(login()))).andExpect(status().isUnauthorized());
        assertThat(users.count()).isEqualTo(count);
        for (var role : RoleCode.values()) {
            var name=login(); var session=register(name);
            var account=users.findByLogin(name).orElseThrow();
            account.setRole(roles.findByCode(role).orElseThrow()); users.saveAndFlush(account);
            count=users.count();
            mvc.perform(post("/api/auth/register").header("Authorization", "Bearer "+access(session))
                    .with(realCsrf()).contentType("application/json").content(registration(login())))
                    .andExpect(status().isForbidden());
            assertThat(users.count()).isEqualTo(count);
        }
    }
    @Test void cookieCsrfWorksWithoutSessionAndProductionRefreshCookieIsSecure() throws Exception {
        var bootstrap=mvc.perform(get("/api/auth/csrf")).andReturn();
        var token=json.readTree(bootstrap.getResponse().getContentAsByteArray()).get("token").asText();
        var name=login(); register(name);
        mvc.perform(post("/api/auth/login").cookie(bootstrap.getResponse().getCookies()).header("X-CSRF-TOKEN",token).contentType("application/json")
                .content("{\"login\":\""+name+"\",\"password\":\"Password123!\"}")).andExpect(status().isOk());
        var response=new MockHttpServletResponse();new TokenCookies(true).set(response,"test");
        assertThat(response.getHeader("Set-Cookie")).contains("Secure","HttpOnly","SameSite=Lax");
    }
}
