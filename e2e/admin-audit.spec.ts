import { test, expect } from '@playwright/test';

async function fakeAdminAuth(page) {
  await page.context().addCookies([{
    name: 'jwt',
    value: 'mock.jwt.token',
    domain: 'localhost',
    path: '/',
    httpOnly: true,
    secure: false,
  }]);
  await page.route('**/api/auth/me', route => route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ id: 1, email: 'admin@firm.com', name: 'Admin', role: 'ADMIN' }),
  }));
}

const auditRows = [
  {
    id: 1042, performedAt: '2026-07-15T14:23:11Z', performedBy: 1,
    actorEmail: 'admin@firm.com', actorRole: 'ADMIN', action: 'DOCUMENT_UPLOADED',
    resourceType: 'DOCUMENT', resourceId: 88, clientId: 12,
    ipAddress: '203.0.113.7', userAgent: 'Chrome', description: 'Uploaded: T1-2025.pdf (243891 bytes)',
    oldValues: null, newValues: null,
  },
  {
    id: 1041, performedAt: '2026-07-15T11:02:00Z', performedBy: 1,
    actorEmail: 'admin@firm.com', actorRole: 'ADMIN', action: 'CLIENT_UPDATED',
    resourceType: 'CLIENT', resourceId: 12, clientId: 12,
    ipAddress: '203.0.113.7', userAgent: 'Chrome', description: 'Client updated',
    oldValues: { name: 'Tremblay Const.' }, newValues: { name: 'Tremblay Construction Inc.' },
  },
  {
    id: 1038, performedAt: '2026-07-14T23:17:42Z', performedBy: null,
    actorEmail: 'm***@outlook.com', actorRole: 'UNKNOWN', action: 'AUTH_LOGIN_FAILED',
    resourceType: 'USER', resourceId: null, clientId: null,
    ipAddress: '198.51.100.23', userAgent: 'Chrome', description: 'Email OTP failure for m***@outlook.com',
    oldValues: null, newValues: { method: 'email_otp' },
  },
];

function pageBody(rows) {
  return JSON.stringify({ content: rows, page: 0, size: 50, totalElements: rows.length });
}

test.describe('/admin/audit (Ledger)', () => {

  test('admin sees the audit log, filters by family, and expands a diff', async ({ page }) => {
    await fakeAdminAuth(page);
    await page.route('**/api/clients', route => route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify([{ id: 12, name: 'Tremblay Construction', email: 't@x.com', phone: null, createdAt: '2026-01-01T00:00:00', linkedUserId: null, adminId: 1 }]),
    }));
    // regex, not glob — glob patterns are unreliable against proxied routes (CLAUDE.md)
    await page.route(/\/api\/admin\/audit(\?|$)/, route => {
      const url = new URL(route.request().url());
      const actions = url.searchParams.getAll('action');
      const rows = actions.length > 0
        ? auditRows.filter(r => actions.includes(r.action))
        : auditRows;
      return route.fulfill({ status: 200, contentType: 'application/json', body: pageBody(rows) });
    });

    await page.goto('/admin/audit');

    // all rows render; the security row is striped
    await expect(page.getByTestId('audit-row')).toHaveCount(3);
    await expect(page.getByTestId('audit-row').first()).toContainText('Uploaded: T1-2025.pdf');
    await expect(page.getByTestId('audit-row').first()).toContainText('Tremblay Construction');
    await expect(page.getByTestId('audit-row').nth(2)).toHaveClass(/sec-row/);

    // expanding the update row shows the before/after diff and meta line
    await page.getByTestId('audit-row').nth(1).click();
    const expand = page.getByTestId('audit-expand');
    await expect(expand).toBeVisible();
    await expect(page.getByTestId('audit-diff')).toContainText('Tremblay Const.');
    await expect(page.getByTestId('audit-diff')).toContainText('Tremblay Construction Inc.');
    await expect(expand).toContainText('203.0.113.7');

    // family filter narrows to security events (server-side, via action params)
    await page.getByTestId('audit-filter-family').selectOption('security');
    await expect(page.getByTestId('audit-row')).toHaveCount(1);
    await expect(page.getByTestId('audit-row').first()).toContainText('Email OTP failure');
    await expect(page.getByTestId('audit-filter-chips')).toBeVisible();
  });
});

test.describe('/admin/clients/:id/audit (Day Book)', () => {

  test('timeline renders grouped by day with a security alert strip', async ({ page }) => {
    await fakeAdminAuth(page);
    const clientRows = [
      auditRows[0],
      auditRows[1],
      { ...auditRows[2], clientId: 12, action: 'ACCESS_DENIED', description: 'Access denied: caller does not own client 12', actorEmail: 'pierre@client.com', actorRole: 'USER' },
    ];
    await page.route(/\/api\/admin\/audit\/clients\/12/, route => route.fulfill({
      status: 200, contentType: 'application/json', body: pageBody(clientRows),
    }));

    await page.goto('/admin/clients/12/audit');

    // grouped by day: Jul 15 (two entries) and Jul 14 (one entry)
    await expect(page.getByTestId('audit-day-header')).toHaveCount(2);
    await expect(page.getByTestId('audit-entry')).toHaveCount(3);
    await expect(page.getByTestId('audit-entry').first()).toContainText('admin@firm.com');
    await expect(page.getByTestId('audit-entry').first()).toContainText('Uploaded: T1-2025.pdf');

    // security alert strip links to the pre-filtered Ledger
    await expect(page.getByTestId('audit-security-alert')).toBeVisible();
    await page.route(/\/api\/admin\/audit(\?|$)/, route => route.fulfill({
      status: 200, contentType: 'application/json', body: pageBody([clientRows[2]]),
    }));
    await page.route('**/api/clients', route => route.fulfill({
      status: 200, contentType: 'application/json', body: JSON.stringify([]),
    }));
    await page.getByTestId('audit-security-review').click();
    await expect(page).toHaveURL(/\/admin\/audit\?clientId=12&family=security/);
    await expect(page.getByTestId('audit-row')).toHaveCount(1);
  });
});
