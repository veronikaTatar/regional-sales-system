package by.regsales.repository;
import by.regsales.domain.StockBalance;
import org.springframework.data.jpa.repository.*;
import java.time.LocalDate;
import java.util.*;
public interface StockBalanceRepository extends JpaRepository<StockBalance, Long> {
    @Query("select max(s.snapshotDate) from StockBalance s where s.snapshotDate <= :date")
    Optional<LocalDate> latestDate(LocalDate date);
    @EntityGraph(attributePaths = "product")
    List<StockBalance> findBySnapshotDateOrderByWarehouseAscProductSkuAsc(LocalDate date);
    @Modifying @Query("delete from StockBalance s where s.snapshotDate = :date")
    void deleteSnapshot(LocalDate date);
}
