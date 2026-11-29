package by.regsales.domain;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
@Entity @Table(name="auth_grants") @Getter @Setter
public class AuthGrant {
    @Id @Column(length=36) private String id;
    @ManyToOne(optional=false) @JoinColumn(name="user_id") private AppUser user;
    @Column(nullable=false) private long accountVersion;
    @Column(nullable=false) private Instant expiresAt;
    @Column(nullable=false) private boolean revoked;
}
