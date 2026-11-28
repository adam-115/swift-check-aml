package com.swiftcheck.aml.client;

import com.swiftcheck.aml.repositories.ClientHistoryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Conservation de {@code client_history} (RGPD) : chaque nuit, les appels plus anciens que
 * {@code client.api.history.retention-days} (5 ans par défaut, durée de conservation LCB-FT, à valider avec le DPO)
 * sont anonymisés : requête, réponse et référence externe sont vidées ; date, application, dataset, statut et scores
 * restent pour les statistiques. {@code retention-days <= 0} désactive l'anonymisation.
 */
@Service
@Slf4j
public class ClientHistoryRetentionService {

    private final ClientHistoryRepository history;
    private final long retentionDays;

    public ClientHistoryRetentionService(ClientHistoryRepository history,
                                         @Value("${client.api.history.retention-days:1825}") long retentionDays) {
        this.history = history;
        this.retentionDays = retentionDays;
    }

    @Scheduled(cron = "${client.api.history.purge-cron:0 30 3 * * *}")
    @Transactional
    public void anonymizeExpired() {
        int count = anonymizeOlderThan(LocalDateTime.now());
        if (count > 0) {
            log.info("Historique des applications clientes : {} appel(s) anonymisé(s) (plus de {} jours)", count, retentionDays);
        }
    }

    /** @return le nombre d'appels anonymisés */
    @Transactional
    public int anonymizeOlderThan(LocalDateTime now) {
        if (retentionDays <= 0) {
            return 0;
        }
        return history.anonymizeCalledBefore(now.minusDays(retentionDays), now);
    }
}
