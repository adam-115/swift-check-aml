package com.swiftcheck.aml.repositories;

import com.swiftcheck.aml.entities.ClientApplication;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ClientApplicationRepository extends JpaRepository<ClientApplication, Long> {

    Optional<ClientApplication> findByKeycloakClientId(String keycloakClientId);

    boolean existsByKeycloakClientId(String keycloakClientId);
}
