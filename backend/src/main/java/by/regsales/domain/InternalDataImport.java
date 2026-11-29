package by.regsales.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.time.LocalDate;

@Entity @Table(name = "internal_data_imports") @Getter @Setter
public class InternalDataImport {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 10) private String kind;
    @Column(nullable = false, length = 255) private String filename;
    @Column(nullable = false) private Instant importedAt;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "imported_by_user_id") private AppUser importedBy;
    @Column(nullable = false) private int rowCount;
    private LocalDate snapshotDate;
}
