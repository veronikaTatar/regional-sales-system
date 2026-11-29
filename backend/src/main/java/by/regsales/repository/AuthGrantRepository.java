package by.regsales.repository;
import by.regsales.domain.AuthGrant;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
import java.util.Optional;
public interface AuthGrantRepository extends JpaRepository<AuthGrant,String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select g from AuthGrant g where g.id = :id")
    Optional<AuthGrant> lock(String id);
}
