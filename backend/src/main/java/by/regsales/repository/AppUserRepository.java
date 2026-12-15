package by.regsales.repository;
import by.regsales.domain.AppUser;
import by.regsales.domain.RoleCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;
public interface AppUserRepository extends JpaRepository<AppUser, Long> {
    Optional<AppUser> findByLogin(String login);
    Optional<AppUser> findByEmail(String email);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from AppUser u where lower(u.email) = lower(:email)")
    Optional<AppUser> findByEmailForUpdate(@Param("email") String email);
    boolean existsByLogin(String login);
    boolean existsByEmail(String email);
    boolean existsByRoleCode(RoleCode code);
    long countByRoleCodeAndActiveTrue(RoleCode code);
}
