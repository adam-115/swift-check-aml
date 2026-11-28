package com.swiftcheck.aml.repositories;

import com.swiftcheck.aml.entities.ClientHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

@Repository
public interface ClientHistoryRepository extends JpaRepository<ClientHistory, Long> {

    Page<ClientHistory> findByClientApplicationIdOrderByCalledAtDesc(Long clientApplicationId, Pageable pageable);

    /** Anonymise les appels antérieurs à {@code before} : vide les données personnelles, garde date, dataset et scores. */
    @Modifying
    @Query("UPDATE ClientHistory h SET h.requestJson = NULL, h.responseJson = NULL, h.externalReference = NULL, "
            + "h.anonymizedAt = :now WHERE h.calledAt < :before AND h.anonymizedAt IS NULL")
    int anonymizeCalledBefore(@Param("before") LocalDateTime before, @Param("now") LocalDateTime now);
}
