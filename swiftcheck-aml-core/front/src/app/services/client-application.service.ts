import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  ClientApplicationDTO, ClientApplicationStatus, ClientHistoryDTO, CreateClientApplicationDTO, PageDTO,
} from '../models/appTypes';

/**
 * Administration des applications clientes qui appellent /api/client/v1/verification
 * (voir ClientApplicationAdminController côté Java ; réservé au rôle ADMIN).
 */
@Injectable({ providedIn: 'root' })
export class ClientApplicationService {
  private readonly base = '/api/config/client-applications';

  constructor(private http: HttpClient) {}

  list(): Observable<ClientApplicationDTO[]> {
    return this.http.get<ClientApplicationDTO[]>(this.base);
  }

  create(application: CreateClientApplicationDTO): Observable<ClientApplicationDTO> {
    return this.http.post<ClientApplicationDTO>(this.base, application);
  }

  update(id: number, changes: { name?: string; status?: ClientApplicationStatus }): Observable<ClientApplicationDTO> {
    return this.http.put<ClientApplicationDTO>(`${this.base}/${id}`, changes);
  }

  grantDataset(id: number, dataset: string): Observable<ClientApplicationDTO> {
    return this.http.post<ClientApplicationDTO>(`${this.base}/${id}/datasets`, { dataset });
  }

  revokeDataset(id: number, dataset: string): Observable<ClientApplicationDTO> {
    return this.http.delete<ClientApplicationDTO>(`${this.base}/${id}/datasets/${encodeURIComponent(dataset)}`);
  }

  /** Appels de l'application, du plus récent au plus ancien. */
  history(id: number, page = 0, size = 25): Observable<PageDTO<ClientHistoryDTO>> {
    return this.http.get<PageDTO<ClientHistoryDTO>>(`${this.base}/${id}/history`, { params: { page, size } });
  }
}
