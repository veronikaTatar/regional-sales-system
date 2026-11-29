package by.regsales.domain;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
@Entity @Table(name="refresh_secrets") @Getter @Setter
public class RefreshSecret {
    @Id @Column(length=64) private String tokenHash;
    @ManyToOne(optional=false) @JoinColumn(name="grant_id") private AuthGrant grant;
    @Column(nullable=false) private boolean used;
}
