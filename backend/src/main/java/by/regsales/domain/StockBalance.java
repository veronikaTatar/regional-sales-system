package by.regsales.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "stock_balances", uniqueConstraints = @UniqueConstraint(columnNames = {"snapshot_date", "warehouse", "product_id"}))
@Getter @Setter
public class StockBalance {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "product_id") private Product product;
    @Column(nullable = false) private LocalDate snapshotDate;
    @Column(nullable = false, length = 100) private String warehouse;
    @Column(nullable = false, precision = 14, scale = 3) private BigDecimal quantity;
    @Column(nullable = false, precision = 14, scale = 3) private BigDecimal reservedQuantity;
}
