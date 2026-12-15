package by.regsales.auth;
import by.regsales.domain.*;
import jakarta.validation.constraints.*;
public final class AuthDtos {
    private AuthDtos() {}
    static final String LOGIN_PATTERN = "[a-zA-Z0-9._-]{3,60}";
    static final String LOGIN_MESSAGE = "Логин: 3–60 латинских букв, цифр, точек, дефисов или подчёркиваний";
    static final String EMAIL_MESSAGE = "Введите корректный email";
    static final String NAME_MESSAGE = "ФИО должно содержать от 2 до 150 символов";
    static final String NAME_PATTERN = "(?=.*\\p{L}.*\\p{L})[\\p{L}\\p{M} .'’ʼ-]+";
    static final String NAME_FORMAT_MESSAGE = "ФИО: используйте буквы, пробелы, дефис или апостроф; цифры недопустимы";
    static final String PASSWORD_MESSAGE = "Пароль должен содержать от 8 до 72 символов";

    public record LoginRequest(@NotBlank @Size(max=60) String login, @NotBlank @Size(max=72) String password) {}
    public record ChangePasswordRequest(
        @Size(max = 72) String currentPassword,
        @NotBlank @Size(min = 8, max = 72, message = PASSWORD_MESSAGE) String newPassword,
        @NotBlank @Size(max = 72) String confirmPassword) {}
    public record UserView(Long id,String login,String email,String fullName,RoleCode role,String roleName,boolean active,boolean hasPassword) {
        public static UserView from(AppUser u) { return new UserView(u.getId(),u.getLogin(),u.getEmail(),u.getFullName(),u.getRole().getCode(),u.getRole().getName(),u.isActive(),u.getPasswordHash()!=null); }
    }
}
