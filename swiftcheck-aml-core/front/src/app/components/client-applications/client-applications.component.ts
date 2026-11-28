import { Component, HostListener, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';

import {
  ClientApplicationDTO, ClientCallOutcome, ClientHistoryDTO, PageDTO,
} from '../../models/appTypes';
import { ClientApplicationService } from '../../services/client-application.service';
import { YenteService } from '../../services/yente.service';
import { apiError } from '../../services/api-error';

/** Libellé et couleur de chaque issue d'appel (client_history.outcome). */
export const OUTCOMES: Record<ClientCallOutcome, { label: string; css: string }> = {
  SUCCESS: { label: 'Vérifié', css: 'bg-emerald-50 text-emerald-700 ring-emerald-600/20' },
  INVALID_REQUEST: { label: 'Requête invalide', css: 'bg-amber-50 text-amber-800 ring-amber-600/20' },
  APPLICATION_INACTIVE: { label: 'Application désactivée', css: 'bg-slate-100 text-slate-700 ring-slate-400/30' },
  DATASET_FORBIDDEN: { label: 'Dataset refusé', css: 'bg-amber-50 text-amber-800 ring-amber-600/20' },
  YENTE_REJECTED: { label: 'Refusé par Yente', css: 'bg-amber-50 text-amber-800 ring-amber-600/20' },
  YENTE_ERROR: { label: 'Erreur Yente', css: 'bg-rose-50 text-rose-700 ring-rose-600/20' },
  YENTE_UNAVAILABLE: { label: 'Yente indisponible', css: 'bg-rose-50 text-rose-700 ring-rose-600/20' },
  YENTE_TIMEOUT: { label: 'Yente trop lent', css: 'bg-rose-50 text-rose-700 ring-rose-600/20' },
};

/** Saisie du dialogue de création / modification. */
interface ApplicationForm {
  id?: number;
  keycloakClientId: string;
  name: string;
  active: boolean;
  /** Création seulement : datasets accordés d'emblée. */
  datasets: string[];
}

/**
 * Page « Applications clientes » (/client-applications, administrateurs) : applications (avo-maitrise…) autorisées
 * à appeler POST /api/client/v1/verification avec un jeton Keycloak client_credentials.
 * Création, renommage, activation / désactivation, datasets accordés, et historique des appels.
 */
@Component({
  selector: 'app-client-applications',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './client-applications.component.html',
})
export class ClientApplicationsComponent implements OnInit {
  applications: ClientApplicationDTO[] = [];
  isLoading = true;
  errorMessage = '';

  /** Datasets connus de Yente, proposés à la saisie (la saisie libre reste possible). */
  knownDatasets: string[] = ['default'];

  /** Ajout d'un dataset, par application. */
  newDataset: Partial<Record<number, string>> = {};

  /** Dialogue de création / modification ; {@code undefined} = fermé. */
  editing?: ApplicationForm;
  formDataset = '';
  formError = '';
  isSaving = false;

  /** Historique affiché ; {@code undefined} = fermé. */
  historyOf?: ClientApplicationDTO;
  historyPage?: PageDTO<ClientHistoryDTO>;
  historyLoading = false;
  historyError = '';
  openedCall?: number;

  readonly outcomes = OUTCOMES;
  readonly historyPageSize = 25;

  constructor(private service: ClientApplicationService, private yente: YenteService) {}

  ngOnInit(): void {
    this.load();
    this.yente.status().subscribe({
      next: status => {
        const names = status.datasets.map(d => d.dataset);
        this.knownDatasets = Array.from(new Set(['default', ...names])).sort();
      },
      error: () => { /* suggestions seulement : la saisie libre reste possible */ },
    });
  }

  load(): void {
    this.isLoading = true;
    this.errorMessage = '';
    this.service.list().subscribe({
      next: applications => {
        this.applications = applications.sort((a, b) => a.name.localeCompare(b.name));
        this.isLoading = false;
      },
      error: err => {
        this.applications = [];
        this.errorMessage = apiError(err);
        this.isLoading = false;
      },
    });
  }

  get activeCount(): number {
    return this.applications.filter(a => a.status === 'ACTIVE').length;
  }

  /* ---------- Dialogue création / modification ---------- */

  openNew(): void {
    this.editing = { keycloakClientId: '', name: '', active: true, datasets: [] };
    this.formDataset = '';
    this.formError = '';
  }

  openEdit(application: ClientApplicationDTO): void {
    this.editing = {
      id: application.id, keycloakClientId: application.keycloakClientId, name: application.name,
      active: application.status === 'ACTIVE', datasets: [],
    };
    this.formError = '';
  }

  addFormDataset(): void {
    const f = this.editing;
    const name = this.formDataset.trim();
    if (!f || !name) {
      return;
    }
    if (!f.datasets.includes(name)) {
      f.datasets = [...f.datasets, name];
    }
    this.formDataset = '';
  }

  removeFormDataset(name: string): void {
    if (this.editing) {
      this.editing.datasets = this.editing.datasets.filter(d => d !== name);
    }
  }

  @HostListener('document:keydown.escape')
  closeDialogs(): void {
    if (!this.isSaving) {
      this.editing = undefined;
    }
    this.historyOf = undefined;
  }

  save(): void {
    const f = this.editing;
    if (!f) {
      return;
    }
    if (!f.keycloakClientId.trim() || !f.name.trim()) {
      this.formError = 'L\'identifiant du client Keycloak et le nom sont obligatoires.';
      return;
    }
    this.addFormDataset();
    this.isSaving = true;
    this.formError = '';
    const status = f.active ? 'ACTIVE' : 'INACTIVE';
    const request = f.id
      ? this.service.update(f.id, { name: f.name.trim(), status })
      : this.service.create({ keycloakClientId: f.keycloakClientId.trim(), name: f.name.trim(), status, datasets: f.datasets });
    request.subscribe({
      next: () => {
        this.isSaving = false;
        this.editing = undefined;
        this.load();
      },
      error: err => {
        this.isSaving = false;
        this.formError = apiError(err);
      },
    });
  }

  /* ---------- Actions sur la liste ---------- */

  toggleStatus(application: ClientApplicationDTO): void {
    const activate = application.status !== 'ACTIVE';
    if (!activate && !confirm(`Désactiver « ${application.name} » ?\n`
        + 'Ses appels seront refusés (403) tant qu\'elle reste désactivée. Ses droits et son historique sont conservés.')) {
      return;
    }
    this.errorMessage = '';
    this.service.update(application.id, { status: activate ? 'ACTIVE' : 'INACTIVE' }).subscribe({
      next: updated => this.replace(updated),
      error: err => (this.errorMessage = apiError(err)),
    });
  }

  grant(application: ClientApplicationDTO): void {
    const dataset = (this.newDataset[application.id] || '').trim();
    if (!dataset) {
      return;
    }
    this.errorMessage = '';
    this.service.grantDataset(application.id, dataset).subscribe({
      next: updated => {
        this.replace(updated);
        this.newDataset[application.id] = '';
      },
      error: err => (this.errorMessage = apiError(err)),
    });
  }

  revoke(application: ClientApplicationDTO, dataset: string): void {
    if (!confirm(`Retirer le dataset « ${dataset} » à « ${application.name} » ?`)) {
      return;
    }
    this.errorMessage = '';
    this.service.revokeDataset(application.id, dataset).subscribe({
      next: updated => this.replace(updated),
      error: err => (this.errorMessage = apiError(err)),
    });
  }

  private replace(updated: ClientApplicationDTO): void {
    this.applications = this.applications.map(a => (a.id === updated.id ? updated : a));
  }

  /* ---------- Historique ---------- */

  openHistory(application: ClientApplicationDTO): void {
    this.historyOf = application;
    this.historyPage = undefined;
    this.openedCall = undefined;
    this.loadHistory(0);
  }

  loadHistory(page: number): void {
    const application = this.historyOf;
    if (!application) {
      return;
    }
    this.historyLoading = true;
    this.historyError = '';
    this.service.history(application.id, page, this.historyPageSize).subscribe({
      next: result => {
        this.historyPage = result;
        this.historyLoading = false;
      },
      error: err => {
        this.historyError = apiError(err);
        this.historyLoading = false;
      },
    });
  }

  toggleCall(call: ClientHistoryDTO): void {
    this.openedCall = this.openedCall === call.id ? undefined : call.id;
  }

  /** JSON enregistré, mis en forme pour la lecture. */
  pretty(json: string | null): string {
    if (!json) {
      return '';
    }
    try {
      return JSON.stringify(JSON.parse(json), null, 2);
    } catch {
      return json;
    }
  }

  statusCss(httpStatus: number): string {
    if (httpStatus < 300) {
      return 'text-emerald-700';
    }
    return httpStatus < 500 ? 'text-amber-700' : 'text-rose-700';
  }

  trackApplication(_: number, application: ClientApplicationDTO): number {
    return application.id;
  }

  trackCall(_: number, call: ClientHistoryDTO): number {
    return call.id;
  }
}
