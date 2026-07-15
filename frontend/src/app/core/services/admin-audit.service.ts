import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { AuditPageDto } from '../models/audit.model';

export interface AuditSearchParams {
  actions?: string[];
  clientId?: number;
  actorEmail?: string;
  q?: string;
  dateFrom?: string;   // ISO instant, e.g. 2026-07-01T00:00:00Z
  dateTo?: string;
  page?: number;       // 0-based
  size?: number;
}

@Injectable({ providedIn: 'root' })
export class AdminAuditService {
  constructor(private http: HttpClient) {}

  search(params: AuditSearchParams): Observable<AuditPageDto> {
    let httpParams = new HttpParams()
      .set('page', params.page ?? 0)
      .set('size', params.size ?? 50);
    for (const action of params.actions ?? []) {
      httpParams = httpParams.append('action', action);
    }
    if (params.clientId != null) httpParams = httpParams.set('clientId', params.clientId);
    if (params.actorEmail) httpParams = httpParams.set('actorEmail', params.actorEmail);
    if (params.q) httpParams = httpParams.set('q', params.q);
    if (params.dateFrom) httpParams = httpParams.set('dateFrom', params.dateFrom);
    if (params.dateTo) httpParams = httpParams.set('dateTo', params.dateTo);
    return this.http.get<AuditPageDto>('/api/admin/audit', { params: httpParams });
  }

  forClient(clientId: number, page = 0, size = 50): Observable<AuditPageDto> {
    const httpParams = new HttpParams().set('page', page).set('size', size);
    return this.http.get<AuditPageDto>(`/api/admin/audit/clients/${clientId}`, { params: httpParams });
  }
}
