import { TestBed } from '@angular/core/testing';
import { provideZonelessChangeDetection } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideAnimationsAsync } from '@angular/platform-browser/animations/async';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { TranslateModule } from '@ngx-translate/core';
import { of } from 'rxjs';
import { vi } from 'vitest';
import { AdminClientAuditComponent } from './admin-client-audit.component';
import { AdminAuditService } from '../../../core/services/admin-audit.service';
import { AuditLogDto, AuditPageDto } from '../../../core/models/audit.model';

function entry(overrides: Partial<AuditLogDto>): AuditLogDto {
  return {
    id: 1, performedAt: '2026-07-15T14:23:11Z', performedBy: 5,
    actorEmail: 'jane@firm.com', actorRole: 'ADMIN', action: 'DOCUMENT_UPLOADED',
    resourceType: 'DOCUMENT', resourceId: 88, clientId: 10,
    ipAddress: null, userAgent: null, description: 'Uploaded: T1-2025.pdf',
    oldValues: null, newValues: null,
    ...overrides,
  };
}

describe('AdminClientAuditComponent', () => {
  let mockAuditService: { search: ReturnType<typeof vi.fn>; forClient: ReturnType<typeof vi.fn> };

  async function setup(pageDto: AuditPageDto) {
    mockAuditService = {
      search: vi.fn(),
      forClient: vi.fn().mockReturnValue(of(pageDto)),
    };

    await TestBed.configureTestingModule({
      imports: [AdminClientAuditComponent, TranslateModule.forRoot()],
      providers: [
        provideZonelessChangeDetection(),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideAnimationsAsync(),
        { provide: AdminAuditService, useValue: mockAuditService },
        // provideRouter BEFORE the ActivatedRoute override — otherwise the router's
        // own ActivatedRoute provider wins (CLAUDE.md pitfall)
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: { get: (key: string) => key === 'id' ? '10' : null } } },
        },
      ],
    }).compileComponents();

    const fixture = TestBed.createComponent(AdminClientAuditComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('loads entries for the routed client and groups them by day', async () => {
    const rows = [
      entry({ id: 1, performedAt: '2026-07-15T14:23:11Z' }),
      entry({ id: 2, performedAt: '2026-07-15T09:00:00Z', description: 'Client updated' }),
      entry({ id: 3, performedAt: '2026-07-13T20:03:00Z', description: 'Deleted: draft.pdf', action: 'DOCUMENT_DELETED' }),
    ];
    const fixture = await setup({ content: rows, page: 0, size: 50, totalElements: 3 });

    expect(mockAuditService.forClient).toHaveBeenCalledWith(10, 0, 50);
    const headers = fixture.nativeElement.querySelectorAll('[data-testid="audit-day-header"]');
    expect(headers.length).toBe(2);
    const entries = fixture.nativeElement.querySelectorAll('[data-testid="audit-entry"]');
    expect(entries.length).toBe(3);
    expect(entries[0].textContent).toContain('jane@firm.com');
    expect(entries[0].textContent).toContain('Uploaded: T1-2025.pdf');
  });

  it('shows the security alert strip only when security events exist', async () => {
    const fixture = await setup({
      content: [
        entry({ id: 1 }),
        entry({ id: 2, action: 'ACCESS_DENIED', description: 'Access denied' }),
      ],
      page: 0, size: 50, totalElements: 2,
    });

    const alert = fixture.nativeElement.querySelector('[data-testid="audit-security-alert"]');
    expect(alert).not.toBeNull();
    const entries = fixture.nativeElement.querySelectorAll('[data-testid="audit-entry"]');
    expect(entries[1].classList.contains('sec')).toBe(true);
  });

  it('hides the security alert and load-more when not needed', async () => {
    const fixture = await setup({ content: [entry({ id: 1 })], page: 0, size: 50, totalElements: 1 });

    expect(fixture.nativeElement.querySelector('[data-testid="audit-security-alert"]')).toBeNull();
    expect(fixture.nativeElement.querySelector('[data-testid="audit-load-more"]')).toBeNull();
  });

  it('summarizes update diffs inline in the sentence', async () => {
    const fixture = await setup({
      content: [entry({
        id: 1, action: 'CLIENT_UPDATED', description: 'Client updated',
        oldValues: { name: 'Old Co' }, newValues: { name: 'New Co' },
      })],
      page: 0, size: 50, totalElements: 1,
    });

    const text = fixture.nativeElement.querySelector('[data-testid="audit-entry"]').textContent;
    expect(text).toContain('Client updated');
    expect(text).toContain('Old Co');
    expect(text).toContain('New Co');
  });

  it('offers load-more when more pages exist and appends the next page', async () => {
    const fixture = await setup({ content: [entry({ id: 1 })], page: 0, size: 50, totalElements: 60 });

    const loadMore = fixture.nativeElement.querySelector('[data-testid="audit-load-more"]');
    expect(loadMore).not.toBeNull();

    mockAuditService.forClient.mockReturnValue(of({
      content: [entry({ id: 2, performedAt: '2026-07-13T08:00:00Z' })],
      page: 1, size: 50, totalElements: 60,
    }));
    loadMore.click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(mockAuditService.forClient).toHaveBeenLastCalledWith(10, 1, 50);
    expect(fixture.nativeElement.querySelectorAll('[data-testid="audit-entry"]').length).toBe(2);
  });
});
