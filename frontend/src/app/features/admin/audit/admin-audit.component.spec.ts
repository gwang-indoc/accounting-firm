import { TestBed } from '@angular/core/testing';
import { provideZonelessChangeDetection } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideAnimationsAsync } from '@angular/platform-browser/animations/async';
import { provideRouter } from '@angular/router';
import { TranslateModule } from '@ngx-translate/core';
import { of } from 'rxjs';
import { vi } from 'vitest';
import { AdminAuditComponent } from './admin-audit.component';
import { AdminAuditService } from '../../../core/services/admin-audit.service';
import { AdminClientsService } from '../../../core/services/admin-clients.service';
import { AuditLogDto, AuditPageDto } from '../../../core/models/audit.model';

const uploadRow: AuditLogDto = {
  id: 1, performedAt: '2026-07-15T14:23:11Z', performedBy: 5,
  actorEmail: 'jane@firm.com', actorRole: 'ADMIN', action: 'DOCUMENT_UPLOADED',
  resourceType: 'DOCUMENT', resourceId: 88, clientId: 12,
  ipAddress: '203.0.113.7', userAgent: 'Chrome', description: 'Uploaded: T1-2025.pdf',
  oldValues: null, newValues: null,
};

const updateRow: AuditLogDto = {
  ...uploadRow, id: 2, action: 'CLIENT_UPDATED', resourceType: 'CLIENT',
  description: 'Client updated',
  oldValues: { name: 'Old Name' }, newValues: { name: 'New Name' },
};

const securityRow: AuditLogDto = {
  ...uploadRow, id: 3, action: 'ACCESS_DENIED',
  actorEmail: 'pierre@client.com', actorRole: 'USER',
  description: 'Access denied: caller does not own client 12',
};

function page(rows: AuditLogDto[]): AuditPageDto {
  return { content: rows, page: 0, size: 50, totalElements: rows.length };
}

describe('AdminAuditComponent', () => {
  let mockAuditService: { search: ReturnType<typeof vi.fn>; forClient: ReturnType<typeof vi.fn> };
  let mockClientsService: { getAll: ReturnType<typeof vi.fn> };

  async function setup(rows: AuditLogDto[]) {
    mockAuditService = {
      search: vi.fn().mockReturnValue(of(page(rows))),
      forClient: vi.fn(),
    };
    mockClientsService = {
      getAll: vi.fn().mockReturnValue(of([{ id: 12, name: 'Tremblay Construction' }])),
    };

    await TestBed.configureTestingModule({
      imports: [AdminAuditComponent, TranslateModule.forRoot()],
      providers: [
        provideZonelessChangeDetection(),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideAnimationsAsync(),
        { provide: AdminAuditService, useValue: mockAuditService },
        { provide: AdminClientsService, useValue: mockClientsService },
        provideRouter([]),
      ],
    }).compileComponents();

    const fixture = TestBed.createComponent(AdminAuditComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('renders one table row per audit entry', async () => {
    const fixture = await setup([uploadRow, updateRow, securityRow]);

    const rows = fixture.nativeElement.querySelectorAll('[data-testid="audit-row"]');
    expect(rows.length).toBe(3);
    expect(rows[0].textContent).toContain('jane@firm.com');
    expect(rows[0].textContent).toContain('Uploaded: T1-2025.pdf');
    expect(rows[0].textContent).toContain('Tremblay Construction');
  });

  it('stripes security rows', async () => {
    const fixture = await setup([uploadRow, securityRow]);

    const rows = fixture.nativeElement.querySelectorAll('[data-testid="audit-row"]');
    expect(rows[0].classList.contains('sec-row')).toBe(false);
    expect(rows[1].classList.contains('sec-row')).toBe(true);
  });

  it('expands a row to show the before/after field diff and meta line', async () => {
    const fixture = await setup([updateRow]);

    expect(fixture.nativeElement.querySelector('[data-testid="audit-expand"]')).toBeNull();

    fixture.nativeElement.querySelector('[data-testid="audit-row"]').click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const expand = fixture.nativeElement.querySelector('[data-testid="audit-expand"]');
    expect(expand).not.toBeNull();
    const diff = expand.querySelector('[data-testid="audit-diff"]');
    expect(diff.textContent).toContain('name');
    expect(diff.textContent).toContain('Old Name');
    expect(diff.textContent).toContain('New Name');
    expect(expand.textContent).toContain('203.0.113.7');
    expect(expand.textContent).toContain('#2');
  });

  it('family filter re-queries with that family action list', async () => {
    const fixture = await setup([uploadRow]);
    mockAuditService.search.mockClear();

    const select = fixture.nativeElement.querySelector('[data-testid="audit-filter-family"]');
    select.value = 'security';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(mockAuditService.search).toHaveBeenCalledTimes(1);
    const args = mockAuditService.search.mock.calls[0][0];
    expect(args.actions).toEqual(['ACCESS_DENIED', 'AUTH_LOGIN_FAILED']);
    expect(args.page).toBe(0);
  });

  it('shows the empty state when there are no rows', async () => {
    const fixture = await setup([]);

    expect(fixture.nativeElement.querySelector('[data-testid="audit-empty"]')).not.toBeNull();
  });
});
