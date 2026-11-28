package com.swiftcheck.aml.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Application cliente (avo-maitrise ou autre) autorisée à appeler {@code /api/client/v1/**}.
 * Le lien avec Keycloak est {@link #keycloakClientId} : le claim {@code azp} du jeton client_credentials.
 */
@Entity
@Table(name = "client_application")
@Getter
@Setter
@NoArgsConstructor
public class ClientApplication {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "keycloak_client_id", nullable = false, unique = true)
    private String keycloakClientId;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ClientApplicationStatus status;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
        if (status == null) {
            status = ClientApplicationStatus.ACTIVE;
        }
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public boolean isActive() {
        return status == ClientApplicationStatus.ACTIVE;
    }
}
