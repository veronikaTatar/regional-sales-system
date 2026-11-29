package by.regsales.repository;
import by.regsales.domain.RefreshSecret;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
import java.util.Optional;
public interface RefreshSecretRepository extends JpaRepository<RefreshSecret,String> {
    @Query("select s.grant.id from RefreshSecret s where s.tokenHash = :hash") Optional<String> grantId(String hash);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select s from RefreshSecret s where s.tokenHash = :hash") Optional<RefreshSecret> lock(String hash);
}
