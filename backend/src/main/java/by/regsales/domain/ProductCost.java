package by.regsales.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "product_costs", uniqueConstraints = @UniqueConstraint(columnNames = {"product_id", "valid_from"}))
@Getter @Setter
public class ProductCost {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "product_id") private Product product;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal unitCost;
    @Column(nullable = false) private LocalDate validFrom;
}
