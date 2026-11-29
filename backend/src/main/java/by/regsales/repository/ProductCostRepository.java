package by.regsales.repository;
import by.regsales.domain.ProductCost;
import org.springframework.data.jpa.repository.*;
import java.time.LocalDate;
import java.util.*;
public interface ProductCostRepository extends JpaRepository<ProductCost, Long> {
    @EntityGraph(attributePaths = "product")
    List<ProductCost> findAllByOrderByValidFromDescProductSkuAsc();
    Optional<ProductCost> findByProductIdAndValidFrom(Long productId, LocalDate validFrom);
    @EntityGraph(attributePaths = "product")
    List<ProductCost> findByProductIdInAndValidFromLessThanEqual(Collection<Long> productIds, LocalDate date);
}
