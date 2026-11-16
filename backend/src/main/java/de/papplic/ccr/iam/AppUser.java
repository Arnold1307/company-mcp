package de.papplic.ccr.iam;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "app_user", uniqueConstraints = @UniqueConstraint(columnNames = {"tenant_id", "username"}))
@Getter @Setter @NoArgsConstructor
public class AppUser {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private String username;

    @Column(nullable = false)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    /**
     * Provisioning role assigned during OIDC login. Stored as VARCHAR and constrained to
     * the {@link AppRole} value set by a DB CHECK constraint (see migration V6).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "app_role", nullable = false)
    private AppRole appRole = AppRole.VIEWER;

    /**
     * Entra ID immutable object id ({@code oid} claim) linking this internal user to the
     * external OIDC identity. {@code null} for password-authenticated Stage 1 seed users.
     */
    @Column(name = "oauth2_id")
    private String oauth2Id;

    @Column(name = "display_name")
    private String displayName;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "avatar_color", nullable = false, length = 32)
    private String avatarColor = "#6c5ce7";

    @Column(name = "job_title")
    private String jobTitle;

    @Column(name = "token_version", nullable = false)
    private int tokenVersion = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (avatarColor == null || avatarColor.isBlank()) avatarColor = "#6c5ce7";
    }
}
