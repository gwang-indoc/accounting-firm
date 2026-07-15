import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { DatePipe, formatDate } from '@angular/common';
import { MatButtonModule } from '@angular/material/button';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TranslateModule, TranslateService } from '@ngx-translate/core';
import { AdminAuditService } from '../../../core/services/admin-audit.service';
import { AuditFamily, AuditLogDto, familyOf } from '../../../core/models/audit.model';

const PAGE_SIZE = 50;

interface DayGroup {
  key: string;         // yyyy-MM-dd
  label: string;
  items: AuditLogDto[];
}

@Component({
  selector: 'app-admin-client-audit',
  standalone: true,
  imports: [DatePipe, MatButtonModule, RouterLink, TranslateModule],
  templateUrl: './admin-client-audit.component.html',
  styleUrl: './admin-client-audit.component.css',
})
export class AdminClientAuditComponent implements OnInit {
  private auditService = inject(AdminAuditService);
  private snackBar = inject(MatSnackBar);
  private route = inject(ActivatedRoute);
  private translate = inject(TranslateService);

  clientId = signal<number>(0);
  entries = signal<AuditLogDto[]>([]);
  totalElements = signal(0);
  loading = signal(false);
  private nextPage = 0;

  canLoadMore = computed(() => this.entries().length < this.totalElements());

  securityCount = computed(() =>
    this.entries().filter(e => familyOf(e.action) === 'security').length);

  dayGroups = computed<DayGroup[]>(() => {
    const groups: DayGroup[] = [];
    for (const entry of this.entries()) {
      const key = formatDate(entry.performedAt, 'yyyy-MM-dd', 'en-US');
      let group = groups.length > 0 && groups[groups.length - 1].key === key
        ? groups[groups.length - 1] : null;
      if (!group) {
        group = { key, label: this.dayLabel(entry.performedAt), items: [] };
        groups.push(group);
      }
      group.items.push(entry);
    }
    return groups;
  });

  ngOnInit(): void {
    this.clientId.set(Number(this.route.snapshot.paramMap.get('id')));
    this.loadMore();
  }

  loadMore(): void {
    this.loading.set(true);
    this.auditService.forClient(this.clientId(), this.nextPage, PAGE_SIZE).subscribe({
      next: result => {
        this.entries.update(list => [...list, ...result.content]);
        this.totalElements.set(result.totalElements);
        this.nextPage++;
        this.loading.set(false);
      },
      error: () => {
        this.loading.set(false);
        this.snackBar.open('Failed to load audit history.', 'OK');
      },
    });
  }

  familyOf(action: string): AuditFamily {
    return familyOf(action);
  }

  isSecurity(entry: AuditLogDto): boolean {
    return familyOf(entry.action) === 'security';
  }

  nodeIcon(action: string): string {
    switch (familyOf(action)) {
      case 'create': return '↑';
      case 'update': return '✎';
      case 'delete': return '✕';
      case 'transfer': return '⇩';
      case 'auth': return '→';
      case 'security': return '⛔';
    }
  }

  /** Actor + readable description; updates get a compact field summary. */
  sentence(entry: AuditLogDto): string {
    const base = entry.description ?? entry.action.toLowerCase().replaceAll('_', ' ');
    const fields = Object.keys({ ...entry.oldValues, ...entry.newValues });
    if (familyOf(entry.action) !== 'update' || fields.length === 0) return base;
    if (fields.length <= 2) {
      const detail = fields
        .map(f => `${f}: ${this.short(entry.oldValues?.[f])} → ${this.short(entry.newValues?.[f])}`)
        .join(', ');
      return `${base} (${detail})`;
    }
    return `${base} (${this.translate.instant('audit.fieldsChanged', { count: fields.length })})`;
  }

  private short(value: unknown): string {
    if (value == null) return '—';
    const s = typeof value === 'object' ? JSON.stringify(value) : String(value);
    return s.length > 40 ? s.slice(0, 37) + '…' : s;
  }

  private dayLabel(iso: string): string {
    const date = new Date(iso);
    const today = new Date();
    const yesterday = new Date(today);
    yesterday.setDate(today.getDate() - 1);
    const sameDay = (a: Date, b: Date) =>
      a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
    const monthDay = formatDate(date, 'MMMM d', 'en-US');
    if (sameDay(date, today)) return this.translate.instant('audit.today', { date: monthDay });
    if (sameDay(date, yesterday)) return this.translate.instant('audit.yesterday', { date: monthDay });
    return `${formatDate(date, 'EEEE', 'en-US')} — ${monthDay}`;
  }
}
