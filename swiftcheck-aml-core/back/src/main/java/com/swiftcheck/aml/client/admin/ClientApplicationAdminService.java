package com.swiftcheck.aml.client.admin;

import com.swiftcheck.aml.client.admin.ClientApplicationAdminDTOs.ClientApplicationView;
import com.swiftcheck.aml.client.admin.ClientApplicationAdminDTOs.ClientHistoryView;
import com.swiftcheck.aml.client.admin.ClientApplicationAdminDTOs.CreateClientApplication;
import com.swiftcheck.aml.client.admin.ClientApplicationAdminDTOs.UpdateClientApplication;
import com.swiftcheck.aml.entities.ClientApplication;
import com.swiftcheck.aml.entities.ClientApplicationStatus;
import com.swiftcheck.aml.entities.ClientDataRight;
import com.swiftcheck.aml.entities.ClientHistory;
import com.swiftcheck.aml.repositories.ClientApplicationRepository;
import com.swiftcheck.aml.repositories.ClientDataRightRepository;
import com.swiftcheck.aml.repositories.ClientHistoryRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Gestion des applications clientes et de leurs droits sur les datasets, consultation de leur historique.
 * Erreurs : {@link IllegalArgumentException} (400) et {@link IllegalStateException} (409), rendues par
 * {@link com.swiftcheck.aml.controllers.ApiExceptionHandler} au format {"message": "..."}.
 */
@Service
public class ClientApplicationAdminService {

    private static final Pattern DATASET_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,100}");
    private static final int MAX_PAGE_SIZE = 200;

    private final ClientApplicationRepository applications;
    private final ClientDataRightRepository rights;
    private final ClientHistoryRepository history;
    private final com.swiftcheck.aml.client.ForbiddenClientIds forbiddenClientIds;

    public ClientApplicationAdminService(ClientApplicationRepository applications, ClientDataRightRepository rights,
                                         ClientHistoryRepository history,
                                         com.swiftcheck.aml.client.ForbiddenClientIds forbiddenClientIds) {
        this.applications = applications;
        this.rights = rights;
        this.history = history;
        this.forbiddenClientIds = forbiddenClientIds;
    }

    @Transactional(readOnly = true)
    public List<ClientApplicationView> list() {
        return applications.findAll().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public ClientApplicationView get(Long id) {
        return view(find(id));
    }

    @Transactional
    public ClientApplicationView create(CreateClientApplication request) {
        if (request == null || isBlank(request.keycloakClientId()) || isBlank(request.name())) {
            throw new IllegalArgumentException("keycloakClientId et name sont obligatoires");
        }
        String clientId = request.keycloakClientId().trim();
        if (forbiddenClientIds.contains(clientId)) {
            throw new IllegalArgumentException("« " + clientId + " » est le client des utilisateurs de SwiftCheck : "
                    + "il ne peut pas être une application cliente. Créez un client Keycloak dédié à l'application.");
        }
        if (applications.existsByKeycloakClientId(clientId)) {
            throw new IllegalStateException("Application déjà enregistrée : " + clientId);
        }
        ClientApplication application = new ClientApplication();
        application.setKeycloakClientId(clientId);
        application.setName(request.name().trim());
        application.setStatus(request.status() == null ? ClientApplicationStatus.ACTIVE : request.status());
        application = applications.save(application);
        if (request.datasets() != null) {
            for (String dataset : request.datasets()) {
                grant(application, dataset);
            }
        }
        return view(application);
    }

    @Transactional
    public ClientApplicationView update(Long id, UpdateClientApplication request) {
        ClientApplication application = find(id);
        if (request != null) {
            if (!isBlank(request.name())) {
                application.setName(request.name().trim());
            }
            if (request.status() != null) {
                application.setStatus(request.status());
            }
        }
        return view(applications.save(application));
    }

    @Transactional
    public ClientApplicationView grantDataset(Long id, String dataset) {
        ClientApplication application = find(id);
        grant(application, dataset);
        return view(application);
    }

    @Transactional
    public ClientApplicationView revokeDataset(Long id, String dataset) {
        ClientApplication application = find(id);
        rights.findByClientApplicationIdAndDataset(id, dataset).ifPresent(rights::delete);
        return view(application);
    }

    @Transactional(readOnly = true)
    public Page<ClientHistoryView> history(Long id, int page, int size) {
        find(id);
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE));
        return history.findByClientApplicationIdOrderByCalledAtDesc(id, pageable).map(ClientApplicationAdminService::view);
    }

    private void grant(ClientApplication application, String dataset) {
        if (dataset == null || !DATASET_PATTERN.matcher(dataset.trim()).matches()) {
            throw new IllegalArgumentException(
                    "Dataset invalide (lettres, chiffres, _ et - seulement) : " + dataset);
        }
        String name = dataset.trim();
        if (application.getId() != null && rights.existsByClientApplicationIdAndDataset(application.getId(), name)) {
            return;
        }
        ClientDataRight right = new ClientDataRight();
        right.setClientApplication(application);
        right.setDataset(name);
        rights.save(right);
    }

    private ClientApplication find(Long id) {
        return applications.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Application introuvable : " + id));
    }

    private ClientApplicationView view(ClientApplication a) {
        List<String> datasets = a.getId() == null ? List.of()
                : rights.findByClientApplicationIdOrderByDatasetAsc(a.getId()).stream().map(ClientDataRight::getDataset).toList();
        return new ClientApplicationView(a.getId(), a.getKeycloakClientId(), a.getName(), a.getStatus(), datasets,
                a.getCreatedAt(), a.getUpdatedAt());
    }

    private static ClientHistoryView view(ClientHistory h) {
        return new ClientHistoryView(h.getId(), h.getRequestId(), h.getCalledAt(), h.getDataset(), h.getSchemaName(),
                h.getExternalReference(), h.getHttpStatus(), h.getOutcome(), h.getResultCount(), h.getTopScore(),
                h.getDurationMs(), h.getErrorMessage(), h.getRequestJson(), h.getResponseJson(), h.getAnonymizedAt());
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
