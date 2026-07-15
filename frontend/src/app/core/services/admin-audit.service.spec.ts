import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AdminAuditService } from './admin-audit.service';
import { AuditPageDto } from '../models/audit.model';

describe('AdminAuditService', () => {
  let service: AdminAuditService;
  let httpMock: HttpTestingController;

  const emptyPage: AuditPageDto = { content: [], page: 0, size: 50, totalElements: 0 };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AdminAuditService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('search sends defaults for page and size', () => {
    service.search({}).subscribe();

    const req = httpMock.expectOne(r => r.url === '/api/admin/audit');
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.get('size')).toBe('50');
    expect(req.request.params.has('action')).toBe(false);
    req.flush(emptyPage);
  });

  it('search appends one action param per action and all filters', () => {
    service.search({
      actions: ['ACCESS_DENIED', 'AUTH_LOGIN_FAILED'],
      clientId: 12,
      actorEmail: 'jane',
      q: 'tremblay',
      dateFrom: '2026-07-01T00:00:00Z',
      dateTo: '2026-07-15T23:59:59Z',
      page: 2,
      size: 25,
    }).subscribe();

    const req = httpMock.expectOne(r => r.url === '/api/admin/audit');
    expect(req.request.params.getAll('action')).toEqual(['ACCESS_DENIED', 'AUTH_LOGIN_FAILED']);
    expect(req.request.params.get('clientId')).toBe('12');
    expect(req.request.params.get('actorEmail')).toBe('jane');
    expect(req.request.params.get('q')).toBe('tremblay');
    expect(req.request.params.get('dateFrom')).toBe('2026-07-01T00:00:00Z');
    expect(req.request.params.get('dateTo')).toBe('2026-07-15T23:59:59Z');
    expect(req.request.params.get('page')).toBe('2');
    expect(req.request.params.get('size')).toBe('25');
    req.flush(emptyPage);
  });

  it('forClient calls the client-scoped endpoint', () => {
    service.forClient(10, 1, 50).subscribe();

    const req = httpMock.expectOne(r => r.url === '/api/admin/audit/clients/10');
    expect(req.request.params.get('page')).toBe('1');
    req.flush(emptyPage);
  });
});
