import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { MatButtonModule } from '@angular/material/button';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TranslateModule } from '@ngx-translate/core';
import { AdminAuditService } from '../../../core/services/admin-audit.service';
import { AdminClientsService } from '../../../core/services/admin-clients.service';
import { ClientDto } from '../../../core/models/client.model';
import {
  AuditFamily, AuditLogDto, FAMILY_ACTIONS, actionLabel, familyOf,
} from '../../../core/models/audit.model';

const PAGE_SIZE = 50;
const SEARCH_DEBOUNCE_MS = 300;

interface DiffRow {
  field: string;
  oldValue: string;
  newValue: string;
}

@Component({
  selector: 'app-admin-audit',
  standalone: true,
  imports: [DatePipe, MatButtonModule, RouterLink, TranslateModule],
  templateUrl: './admin-audit.component.html',
  styleUrl: './admin-audit.component.css',
})
export class AdminAuditComponent implements OnInit {
  private auditService = inject(AdminAuditService);
  private clientsService = inject(AdminClientsService);
  private snackBar = inject(MatSnackBar);
  private route = inject(ActivatedRoute);

  rows = signal<AuditLogDto[]>([]);
  totalElements = signal(0);
  clients = signal<ClientDto[]>([]);
  expandedId = signal<number | null>(null);
  loading = signal(false);

  // filters
  q = signal('');
  family = signal<'' | AuditFamily>('');
  clientId = signal<number | null>(null);
  actorEmail = signal('');
  dateFrom = signal('');   // yyyy-MM-dd from <input type="date">
  dateTo = signal('');

  page = signal(1);        // 1-based for display; backend is 0-based
  readonly pageSize = PAGE_SIZE;
  readonly families: AuditFamily[] = ['create', 'update', 'delete', 'transfer', 'auth', 'security'];

  totalPages = computed(() => Math.max(1, Math.ceil(this.totalElements() / PAGE_SIZE)));
  isFirstPage = computed(() => this.page() === 1);
  isLastPage = computed(() => this.page() >= this.totalPages());

  hasActiveFilters = computed(() =>
    !!(this.q() || this.family() || this.clientId() != null || this.actorEmail()
        || this.dateFrom() || this.dateTo()));

  private searchDebounce: ReturnType<typeof setTimeout> | null = null;

  ngOnInit(): void {
    // the client-audit security strip links here pre-filtered
    const params = this.route.snapshot.queryParamMap;
    const clientId = params.get('clientId');
    if (clientId) this.clientId.set(Number(clientId));
    const family = params.get('family');
    if (family && this.families.includes(family as AuditFamily)) {
      this.family.set(family as AuditFamily);
    }

    this.fetch();
    this.clientsService.getAll().subscribe({
      next: list => this.clients.set(list),
      error: () => { /* silent — the client filter degrades to id-only display */ },
    });
  }

  private fetch(): void {
    this.loading.set(true);
    const family = this.family();
    this.auditService.search({
      actions: family ? FAMILY_ACTIONS[family] : undefined,
      clientId: this.clientId() ?? undefined,
      actorEmail: this.actorEmail() || undefined,
      q: this.q() || undefined,
      dateFrom: this.dateFrom() ? `${this.dateFrom()}T00:00:00Z` : undefined,
      dateTo: this.dateTo() ? `${this.dateTo()}T23:59:59Z` : undefined,
      page: this.page() - 1,
      size: PAGE_SIZE,
    }).subscribe({
      next: result => {
        this.rows.set(result.content);
        this.totalElements.set(result.totalElements);
        this.expandedId.set(null);
        this.loading.set(false);
      },
      error: () => {
        this.loading.set(false);
        this.snackBar.open('Failed to load audit log.', 'OK');
      },
    });
  }

  private applyFilter(apply: () => void): void {
    apply();
    this.page.set(1);
    this.fetch();
  }

  onSearchInput(value: string): void {
    this.q.set(value);
    if (this.searchDebounce) clearTimeout(this.searchDebounce);
    this.searchDebounce = setTimeout(() => {
      this.page.set(1);
      this.fetch();
    }, SEARCH_DEBOUNCE_MS);
  }

  onActorInput(value: string): void {
    this.actorEmail.set(value);
    if (this.searchDebounce) clearTimeout(this.searchDebounce);
    this.searchDebounce = setTimeout(() => {
      this.page.set(1);
      this.fetch();
    }, SEARCH_DEBOUNCE_MS);
  }

  onFamilyChange(value: string): void {
    this.applyFilter(() => this.family.set(value as '' | AuditFamily));
  }

  onClientChange(value: string): void {
    this.applyFilter(() => this.clientId.set(value ? Number(value) : null));
  }

  onDateFromChange(value: string): void {
    this.applyFilter(() => this.dateFrom.set(value));
  }

  onDateToChange(value: string): void {
    this.applyFilter(() => this.dateTo.set(value));
  }

  clearFilter(name: 'q' | 'family' | 'clientId' | 'actorEmail' | 'dates'): void {
    this.applyFilter(() => {
      switch (name) {
        case 'q': this.q.set(''); break;
        case 'family': this.family.set(''); break;
        case 'clientId': this.clientId.set(null); break;
        case 'actorEmail': this.actorEmail.set(''); break;
        case 'dates': this.dateFrom.set(''); this.dateTo.set(''); break;
      }
    });
  }

  clearAllFilters(): void {
    this.applyFilter(() => {
      this.q.set('');
      this.family.set('');
      this.clientId.set(null);
      this.actorEmail.set('');
      this.dateFrom.set('');
      this.dateTo.set('');
    });
  }

  prevPage(): void {
    if (!this.isFirstPage()) {
      this.page.update(p => p - 1);
      this.fetch();
    }
  }

  nextPage(): void {
    if (!this.isLastPage()) {
      this.page.update(p => p + 1);
      this.fetch();
    }
  }

  toggleExpand(id: number): void {
    this.expandedId.update(current => current === id ? null : id);
  }

  familyOf(action: string): AuditFamily {
    return familyOf(action);
  }

  actionLabel(action: string): string {
    return actionLabel(action);
  }

  isSecurity(row: AuditLogDto): boolean {
    return familyOf(row.action) === 'security';
  }

  initials(email: string): string {
    const local = email.split('@')[0] ?? '';
    return local.slice(0, 2).toUpperCase() || '?';
  }

  clientName(clientId: number | null): string {
    if (clientId == null) return '—';
    return this.clients().find(c => c.id === clientId)?.name ?? `#${clientId}`;
  }

  diffRows(row: AuditLogDto): DiffRow[] {
    const fields = new Set([
      ...Object.keys(row.oldValues ?? {}),
      ...Object.keys(row.newValues ?? {}),
    ]);
    return [...fields].map(field => ({
      field,
      oldValue: this.formatValue(row.oldValues?.[field]),
      newValue: this.formatValue(row.newValues?.[field]),
    }));
  }

  private formatValue(value: unknown): string {
    if (value == null) return '—';
    if (typeof value === 'object') return JSON.stringify(value);
    return String(value);
  }
}
