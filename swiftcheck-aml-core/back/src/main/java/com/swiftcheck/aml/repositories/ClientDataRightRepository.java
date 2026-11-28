package com.swiftcheck.aml.repositories;

import com.swiftcheck.aml.entities.ClientDataRight;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClientDataRightRepository extends JpaRepository<ClientDataRight, Long> {

    boolean existsByClientApplicationIdAndDataset(Long clientApplicationId, String dataset);

    List<ClientDataRight> findByClientApplicationIdOrderByDatasetAsc(Long clientApplicationId);

    Optional<ClientDataRight> findByClientApplicationIdAndDataset(Long clientApplicationId, String dataset);
}
