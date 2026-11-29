package by.regsales.repository;
import by.regsales.domain.InternalDataImport;
import org.springframework.data.jpa.repository.*;
import java.util.List;
public interface InternalDataImportRepository extends JpaRepository<InternalDataImport, Long> {
    @EntityGraph(attributePaths = "importedBy")
    List<InternalDataImport> findTop20ByOrderByImportedAtDescIdDesc();
}
