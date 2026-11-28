package com.swiftcheck.aml.client.admin;

import com.swiftcheck.aml.client.admin.ClientApplicationAdminDTOs.ClientApplicationView;
import com.swiftcheck.aml.client.admin.ClientApplicationAdminDTOs.ClientHistoryView;
import com.swiftcheck.aml.client.admin.ClientApplicationAdminDTOs.CreateClientApplication;
import com.swiftcheck.aml.client.admin.ClientApplicationAdminDTOs.GrantDataset;
import com.swiftcheck.aml.client.admin.ClientApplicationAdminDTOs.UpdateClientApplication;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Administration des applications clientes. Sous {@code /api/config/**}, donc réservée au rôle ADMIN par
 * {@link com.swiftcheck.aml.security.SecurityConfig}.
 * <pre>
 * GET    /api/config/client-applications                         liste
 * POST   /api/config/client-applications                         création {keycloakClientId, name, status?, datasets?}
 * GET    /api/config/client-applications/{id}                    détail
 * PUT    /api/config/client-applications/{id}                    {name?, status?}
 * POST   /api/config/client-applications/{id}/datasets           accorder {dataset}
 * DELETE /api/config/client-applications/{id}/datasets/{dataset} retirer
 * GET    /api/config/client-applications/{id}/history?page&amp;size  historique, du plus récent au plus ancien
 * </pre>
 */
@RestController
@RequestMapping("/api/config/client-applications")
public class ClientApplicationAdminController {

    private final ClientApplicationAdminService service;

    public ClientApplicationAdminController(ClientApplicationAdminService service) {
        this.service = service;
    }

    @GetMapping
    public List<ClientApplicationView> list() {
        return service.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ClientApplicationView create(@RequestBody CreateClientApplication request) {
        return service.create(request);
    }

    @GetMapping("/{id}")
    public ClientApplicationView get(@PathVariable Long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    public ClientApplicationView update(@PathVariable Long id, @RequestBody UpdateClientApplication request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/datasets")
    public ClientApplicationView grant(@PathVariable Long id, @RequestBody GrantDataset request) {
        return service.grantDataset(id, request == null ? null : request.dataset());
    }

    @DeleteMapping("/{id}/datasets/{dataset}")
    public ClientApplicationView revoke(@PathVariable Long id, @PathVariable String dataset) {
        return service.revokeDataset(id, dataset);
    }

    @GetMapping("/{id}/history")
    public Page<ClientHistoryView> history(@PathVariable Long id,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "50") int size) {
        return service.history(id, page, size);
    }
}
