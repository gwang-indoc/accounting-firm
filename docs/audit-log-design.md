# Audit Log Design — GWH Accounting Portal

## 1. Purpose

Provide a comprehensive, tamper-evident audit trail for all transactions and client operations performed in the portal. The log must answer: **who** did **what** to **which resource**, **when**, and **from what context** (source IP, user agent).

---

## 2. Key Design Decisions

Recorded here so the rationale travels with the doc.

| Decision | Choice | Rationale |
|----------|--------|-----------|
| Build vs. Hibernate Envers | **Build manually** | Envers gives entity-level history only. Most of our scope is business-level actions (downloads, exports, auth, access-denied) that Envers cannot see. |
| Write timing | **Same transaction as the business change** (not `AFTER_COMMIT` events) | Atomic: a committed action *always* has its audit row, and a rolled-back action never does. Also avoids the Spring trap where DB writes inside an `AFTER_COMMIT` listener silently don't flush (the listener joins the already-completed transaction unless `REQUIRES_NEW` is used), and the trap where events published outside a transaction (read paths like downloads) or on exception paths (rollback) are silently dropped. At ~250 rows/day the extra write in the business transaction is negligible. |
| Actor resolution | **`AuditService` resolves the actor from `SecurityContextHolder` internally** | `JwtAuthFilter` already places the `User` entity in the security context as the principal. Threading a `User`/actor parameter through every service signature would break every existing unit-test mock (see CLAUDE.md pitfall on service-signature changes). An explicit-actor overload exists for auth handlers where the context is not yet populated. |
| `old_values`/`new_values` content | **Changed-fields diff only (whitelist), never full-entity snapshots** | Full snapshots put client PII (emails, phones, business data) into immutable JSONB with indefinite retention — a right-to-erasure liability. A per-field diff of what actually changed is smaller and answers the audit question better. |
| Failure-path writes | **`REQUIRES_NEW` for `ACCESS_DENIED`** | The business transaction rolls back when the exception is thrown; the audit row must survive that rollback. |
| Auditing reads of the audit log | **Not audited** | Deliberate: admin-only, read-only, high noise / low value at this scale. Revisit if compliance requirements demand it. |

**Honest limitation:** this trail only covers actions that go through the application. Direct DB edits (e.g. granting `ADMIN` role via SQL, which is how role changes happen today) bypass it entirely. If that matters, add DB-level audit (pgAudit) — out of scope here.

---

## 3. Scope

### 3.1 Operations to Audit

| Category | Operations |
|----------|-----------|
| **Client** | Create, Update (any field), Delete |
| **Client Engagement** | Create, Status transition (already in `client_engagement_history`), Update name/note, Delete |
| **Client Document** | Upload (admin + portal), Delete, Download (single), Bulk ZIP download (`GET /api/me/documents/zip`) |
| **Client Messaging** | Create thread, Post reply (admin or client), Delete thread |
| **User–Client Link** | Auto-link, Manual link, Unlink |
| **Data Export** | CSV/ZIP export (who exported, which clients, which year) |
| **Authentication — Google OAuth2** | Login success, login failure |
| **Authentication — Email OTP** (`AuthEmailController`) | Login success (`verify-code`), failed/expired code attempts, signup (`complete-signup` — this **creates a user** and must be audited as `USER_SIGNED_UP`) |
| **Session** | Logout |
| **Access Violations** | Denied resource access (wrong `admin_id`, portal user accessing another client's resources) |

> The email-OTP path matters at least as much as OAuth2: codes are brute-forceable, so `AUTH_LOGIN_FAILED` rows with source IP are the detection signal.

### 3.2 Out of Scope (Not Audited)

- Public contact form submissions (already immutable in `contact_messages`)
- Read-only list views (listing clients/documents) — too noisy, low value
- Reads of the audit log itself (see Design Decisions)
- `PATCH /api/auth/me/language` (cosmetic preference)
- Internal system background jobs (none write to the DB today)
- Application/infrastructure logs (handled by SLF4J + log aggregation)

---

## 4. Data Model

### 4.1 New Table: `audit_logs`

```sql
-- V16__create_audit_logs.sql
CREATE TABLE audit_logs (
    id              BIGSERIAL PRIMARY KEY,

    -- WHO
    performed_by    BIGINT          REFERENCES users(id) ON DELETE SET NULL,
    actor_role      VARCHAR(10)     NOT NULL,   -- 'ADMIN' | 'USER' | 'SYSTEM' | 'UNKNOWN'
    actor_email     VARCHAR(255)    NOT NULL,   -- immutable snapshot; authoritative identity if user is later deleted

    -- WHAT
    action          VARCHAR(50)     NOT NULL,   -- see Section 4.2
    resource_type   VARCHAR(50)     NOT NULL,   -- see Section 4.3
    resource_id     BIGINT,                     -- PK of the affected row; NULL when there is no single row
                                                -- (failed logins, bulk downloads, exports)

    -- CONTEXT
    client_id       BIGINT,                     -- denormalized for fast client-scoped queries; NULL for auth events
    ip_address      VARCHAR(45),                -- IPv4/IPv6; essential for AUTH_* and ACCESS_DENIED
    user_agent      VARCHAR(512),               -- truncated if longer
    description     TEXT,                       -- human-readable summary, e.g. "Status changed START → IN_PROCESSING"

    -- CHANGE DETAIL (updates only; changed fields, not full snapshots)
    old_values      JSONB,                      -- {"field": oldValue} for each changed field
    new_values      JSONB,                      -- {"field": newValue} for each changed field

    -- WHEN
    performed_at    TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_logs_client_id       ON audit_logs(client_id, performed_at DESC);
CREATE INDEX idx_audit_logs_performed_by    ON audit_logs(performed_by, performed_at DESC);
CREATE INDEX idx_audit_logs_resource        ON audit_logs(resource_type, resource_id, performed_at DESC);
CREATE INDEX idx_audit_logs_performed_at    ON audit_logs(performed_at DESC);
CREATE INDEX idx_audit_logs_action          ON audit_logs(action);
```

### 4.2 Action Values

```
CLIENT_CREATED          CLIENT_UPDATED             CLIENT_DELETED
ENGAGEMENT_CREATED      ENGAGEMENT_STATUS_CHANGED  ENGAGEMENT_UPDATED   ENGAGEMENT_DELETED
DOCUMENT_UPLOADED       DOCUMENT_DELETED           DOCUMENT_DOWNLOADED  DOCUMENTS_BULK_DOWNLOADED
THREAD_CREATED          MESSAGE_POSTED             THREAD_DELETED
USER_CLIENT_LINKED      USER_CLIENT_UNLINKED
DATA_EXPORTED
USER_SIGNED_UP
AUTH_LOGIN              AUTH_LOGOUT                AUTH_LOGIN_FAILED
ACCESS_DENIED
```

- `AUTH_LOGIN` / `AUTH_LOGIN_FAILED` set `new_values` to `{"method": "google"}` or `{"method": "email_otp"}`.
- `DOCUMENTS_BULK_DOWNLOADED` is **one row** per ZIP request: `resource_id NULL`, `new_values` = `{"year": 2025, "documentIds": [...]}`. Per-document rows for a bulk pull would be noise.
- `DATA_EXPORTED`: `resource_id NULL`, `new_values` = `{"clientIds": [...], "year": 2025}` (no more overloading `resource_id` with the admin's id — the actor columns already say who).

In Java these are enums (`AuditAction`, `AuditResourceType`) persisted as strings — typo-proof at compile time, plain `VARCHAR` in the DB so no migration is needed to add values.

### 4.3 Resource Types

```
CLIENT  ENGAGEMENT  DOCUMENT  MESSAGE_THREAD  MESSAGE  USER  EXPORT
```

---

## 5. Backend Implementation

### 5.1 Domain Entity

```java
// backend/src/main/java/com/gwhaitech/accountingfirm/audit/domain/AuditLog.java
@Entity
@Immutable                       // Hibernate never issues UPDATE for this entity — app-level append-only
@Table(name = "audit_logs")
public class AuditLog {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "performed_by")   // nullable — SET NULL on user deletion; actor_email is the durable snapshot
    private Long performedBy;

    @Column(name = "actor_role", nullable = false, length = 10)
    private String actorRole;

    @Column(name = "actor_email", nullable = false)
    private String actorEmail;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private AuditAction action;

    @Enumerated(EnumType.STRING)
    @Column(name = "resource_type", nullable = false, length = 50)
    private AuditResourceType resourceType;

    @Column(name = "resource_id")    // nullable — see 4.1
    private Long resourceId;

    @Column(name = "client_id")
    private Long clientId;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "user_agent", length = 512)
    private String userAgent;

    @Column(columnDefinition = "TEXT")
    private String description;

    // NOTE: @JdbcTypeCode is REQUIRED. A plain String mapped to a JSONB column binds as
    // varchar and Postgres rejects the INSERT ("column is of type jsonb but expression
    // is of type character varying").
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "old_values", columnDefinition = "jsonb")
    private Map<String, Object> oldValues;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "new_values", columnDefinition = "jsonb")
    private Map<String, Object> newValues;

    @Column(name = "performed_at", nullable = false, updatable = false)
    private Instant performedAt;

    @PrePersist
    void setTimestamp() {
        performedAt = Instant.now();
    }
}
```

### 5.2 AuditService

Single entry point. No Spring event/listener indirection — services call it directly and the row commits (or rolls back) with the business change.

```java
// audit/service/AuditService.java
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    /**
     * Joins the caller's transaction — the audit row is atomic with the business
     * change (rolls back together, commits together). On read paths with no open
     * transaction (e.g. downloads), starts its own.
     */
    @Transactional
    public void record(AuditAction action, AuditResourceType resourceType,
                       Long resourceId, Long clientId, String description,
                       Map<String, Object> oldValues, Map<String, Object> newValues) {
        auditLogRepository.save(build(resolveActor(), action, resourceType,
            resourceId, clientId, description, oldValues, newValues));
    }

    /**
     * Commits independently of the caller's transaction. ONLY for paths where the
     * business transaction is about to roll back (ACCESS_DENIED before throwing).
     * Never call for normal mutations — it would record actions that didn't happen.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDetached(AuditAction action, AuditResourceType resourceType,
                               Long resourceId, Long clientId, String description) {
        auditLogRepository.save(build(resolveActor(), action, resourceType,
            resourceId, clientId, description, null, null));
    }

    /** Explicit-actor variant for auth handlers where the SecurityContext is not yet populated. */
    @Transactional
    public void record(User actor, AuditAction action, AuditResourceType resourceType,
                       Long resourceId, Long clientId, String description,
                       Map<String, Object> oldValues, Map<String, Object> newValues) { ... }

    private Actor resolveActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof User u) {
            return new Actor(u.getId(), u.getRole(), u.getEmail());
        }
        return new Actor(null, "SYSTEM", "system");   // scheduled jobs / non-request contexts
    }

    private record Actor(Long id, String role, String email) {}
}
```

**Request context (IP / user agent)** is resolved inside `build(...)` via `RequestContextHolder.getRequestAttributes()` — null-safe, so non-HTTP callers simply get null columns:

```java
private static String clientIp(HttpServletRequest req) {
    // Direct connection today: getRemoteAddr() is correct. If the app is ever put
    // behind a reverse proxy, set server.forward-headers-strategy=framework instead
    // of parsing X-Forwarded-For here — the header is client-spoofable otherwise.
    return req.getRemoteAddr();
}
```

Caveats to observe:

- `record` joining the caller's transaction means: **do not** wrap it in try/catch inside services. If the audit insert fails, the business change must fail with it — that is the compliance guarantee.
- `recordDetached` opens a real second connection; calls to it from within `AuditService` itself would bypass the proxy (standard Spring self-invocation rule) — always call it from outside.

### 5.3 Computing `old_values` / `new_values` for updates

Two rules, both easy to get wrong:

1. **Capture the old values *before* mutating the managed entity.** `existing` is JPA-managed; any "snapshot" taken by reference after applying the update shows the *new* values in both columns. Copy the whitelisted fields into a `Map` first.
2. **Whitelist, don't dump.** Only fields that actually changed, and only auditable business fields — never serialize the whole entity (PII retention, noise).

```java
// In updateClient(), BEFORE applying changes:
Map<String, Object> old = new LinkedHashMap<>();
Map<String, Object> updated = new LinkedHashMap<>();
diff(old, updated, "name", existing.getName(), request.name());
diff(old, updated, "businessType", existing.getBusinessType(), request.businessType());
// ... one line per auditable field; diff() adds the pair only when unequal

// apply changes, save, then:
auditService.record(AuditAction.CLIENT_UPDATED, AuditResourceType.CLIENT,
    existing.getId(), existing.getId(), "Client updated", old, updated);
```

### 5.4 Integration Points

**ClientService** — after each mutating operation, inside the same `@Transactional` method:

```java
// createClient():
auditService.record(CLIENT_CREATED, CLIENT, saved.getId(), saved.getId(),
    "Client created: " + saved.getName(), null, Map.of("name", saved.getName()));

// updateClient(): see 5.3

// deleteClient():
auditService.record(CLIENT_DELETED, CLIENT, id, id,
    "Client deleted: " + existing.getName(), Map.of("name", existing.getName()), null);
```

**ClientEngagementService** — supplement the existing `ClientEngagementHistory` write (which stays canonical, see Section 8):

```java
// In transitionStatus(), after historyRepository.save(history):
auditService.record(ENGAGEMENT_STATUS_CHANGED, ENGAGEMENT, engagement.getId(),
    engagement.getClientId(), "Status: " + previous + " → " + newStatus,
    Map.of("status", previous.name()),
    Map.of("status", newStatus.name(), "note", note));
```

**DocumentService / MeDocumentService** — upload, delete, single download, and the portal bulk ZIP:

```java
// upload():
auditService.record(DOCUMENT_UPLOADED, DOCUMENT, doc.getId(), doc.getClientId(),
    "Uploaded: " + doc.getFilename() + " (" + doc.getSizeBytes() + " bytes)", null, null);

// deleteDocument():
auditService.record(DOCUMENT_DELETED, DOCUMENT, doc.getId(), doc.getClientId(),
    "Deleted: " + doc.getFilename(), null, null);

// getDocumentForDownload() — read path; record() opens its own short transaction:
auditService.record(DOCUMENT_DOWNLOADED, DOCUMENT, doc.getId(), doc.getClientId(),
    "Downloaded: " + doc.getFilename(), null, null);

// getZipForYear() — ONE row for the whole bundle:
auditService.record(DOCUMENTS_BULK_DOWNLOADED, DOCUMENT, null, clientId,
    "ZIP download, year " + year + ", " + docs.size() + " documents",
    null, Map.of("year", year, "documentIds", docIds));
```

**AdminExportService**:

```java
auditService.record(DATA_EXPORTED, EXPORT, null, null,
    "Exported documents: " + clientIds.size() + " clients, year " + year,
    null, Map.of("clientIds", clientIds, "year", year));
```

**OAuth2SuccessHandler** — the SecurityContext principal here is the raw `OAuth2User`, not our `User` entity, so use the explicit-actor overload with the `User` the handler just loaded/created:

```java
auditService.record(user, AUTH_LOGIN, USER, user.getId(), null,
    "Login", null, Map.of("method", "google"));
```

**AuthEmailService** — the second login path, fully in scope:

```java
// verify-code success:
auditService.record(user, AUTH_LOGIN, USER, user.getId(), null,
    "Login", null, Map.of("method", "email_otp"));

// verify-code failure (bad/expired/consumed code) — brute-force signal, keep the IP:
auditService.record(null-actor path → actorRole "UNKNOWN", AUTH_LOGIN_FAILED, USER, null, null,
    "Email OTP failure for " + maskedEmail, null, Map.of("method", "email_otp"));

// complete-signup — a user row is CREATED here:
auditService.record(newUser, USER_SIGNED_UP, USER, newUser.getId(), null,
    "Signup via email OTP", null, null);
```

**AuthController.logout()** — guard the principal cast: logout can be called with an expired/absent token, where the principal is the anonymous string, not `User`:

```java
Authentication auth = SecurityContextHolder.getContext().getAuthentication();
if (auth != null && auth.getPrincipal() instanceof User user) {
    auditService.record(user, AUTH_LOGOUT, USER, user.getId(), null, "Logout", null, null);
}
// then clear the cookie either way
```

**OAuth2FailureHandler** — new class, registered in `SecurityConfig` via `.failureHandler(...)`. No authenticated `User` exists; write directly with `performed_by = NULL`, `actor_role = "UNKNOWN"`, `actor_email` best-effort (or `"unknown"` — the column is NOT NULL), plus IP/user-agent from the request.

### 5.5 Access Violation Logging

Where `ClientAccessDeniedException` is thrown (service ownership guards), the business transaction is about to roll back — a same-transaction audit row would vanish with it. Use `recordDetached`:

```java
auditService.recordDetached(ACCESS_DENIED, CLIENT, id, id,
    "Access denied: caller " + actorId + " does not own client " + id);
throw new ClientAccessDeniedException(...);
```

Alternative placement: a single hook in `GlobalExceptionHandler` (`@RestControllerAdvice`) catches every `ClientAccessDeniedException` in one place instead of at each throw site — by the time the advice runs, the transaction has already rolled back, so a plain `record()` works there. Prefer this if throw sites multiply.

---

## 6. API Endpoints

Admin-only. All behind `/api/admin/audit` (covered by the existing `/api/admin/**` → `hasRole("ADMIN")` matcher in `SecurityConfig`).

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/api/admin/audit` | Paginated log (filters: action, resourceType, performedBy, dateFrom, dateTo) |
| `GET` | `/api/admin/audit/clients/{clientId}` | All audit entries for a specific client |
| `GET` | `/api/admin/audit/users/{userId}` | All actions performed by a user |

Response format:

```json
{
  "content": [
    {
      "id": 1042,
      "performedAt": "2026-06-15T14:23:11Z",
      "actorEmail": "jane@gwhaccounting.com",
      "actorRole": "ADMIN",
      "action": "DOCUMENT_UPLOADED",
      "resourceType": "DOCUMENT",
      "resourceId": 88,
      "clientId": 12,
      "ipAddress": "203.0.113.7",
      "description": "Uploaded: T1-2025.pdf (243891 bytes)"
    }
  ],
  "page": 0,
  "size": 50,
  "totalElements": 1204
}
```

`old_values`/`new_values` are returned only on the single-entry detail (or expand-row) payload, not in list rows.

---

## 7. Frontend (Admin UI)

Two surfaces, two intentionally different presentations, one shared API. Decided via design-direction review (mockups: claude.ai artifact "Audit Log — Design Directions"). Both are read-only. Both follow the existing dark admin theme (`docs/ui-design-guide.md`: bg `#0f172a`, surface `#1e293b`, border `#334155`, accent `#38bdf8`).

### 7.1 Shared: action color taxonomy

Six **families**, not per-action colors. Rendered as Material chips (dot + label) with translucent backgrounds:

| Family | Actions | Color |
|--------|---------|-------|
| Create | `CLIENT_CREATED`, `ENGAGEMENT_CREATED`, `DOCUMENT_UPLOADED`, `THREAD_CREATED`, `MESSAGE_POSTED`, `USER_SIGNED_UP`, `USER_CLIENT_LINKED` | emerald `#6ee7b7` on `rgba(52,211,153,.13)` |
| Update | `CLIENT_UPDATED`, `ENGAGEMENT_UPDATED`, `ENGAGEMENT_STATUS_CHANGED` | amber `#fcd34d` on `rgba(251,191,36,.13)` |
| Delete | `CLIENT_DELETED`, `ENGAGEMENT_DELETED`, `DOCUMENT_DELETED`, `THREAD_DELETED`, `USER_CLIENT_UNLINKED` | red `#f87171` on `rgba(248,113,113,.13)` |
| Transfer | `DOCUMENT_DOWNLOADED`, `DOCUMENTS_BULK_DOWNLOADED`, `DATA_EXPORTED` | violet `#c4b5fd` on `rgba(167,139,250,.14)` |
| Auth | `AUTH_LOGIN`, `AUTH_LOGOUT` | sky `#7dd3fc` on `rgba(56,189,248,.13)` |
| Security | `ACCESS_DENIED`, `AUTH_LOGIN_FAILED` | orange `#fb923c` on `rgba(251,146,60,.15)` |

Security events are additionally **striped**: 3px orange inset on the row's left edge + faint orange row tint, so they stay visible while scrolling without a banner.

### 7.2 Global audit page — "Ledger" (`/portal/admin/audit`)

A dense, filterable MatTable. Optimized for scanning volume and answering "what happened last week?"

- **Filter toolbar** (always visible): free-text search over `description`, `mat-date-range-picker`, action-family select, actor select, client select. Active filters echo as removable `mat-chip`s below the toolbar, plus a "Clear all" link. The family select maps to the action list client-side before calling the API (`action` filter accepts multiple values).
- **Columns**: expand caret · When (`MMM d · HH:mm`, `tabular-nums`) · Actor (initials avatar — sky tint for ADMIN, violet tint for portal USER — plus name) · Action (family chip) · Client · Description. Resource type/id are *not* columns; they live in the expanded row.
- **Expandable row** (one at a time) contains:
  - **Field-table diff** for update actions: one row per changed field — field name (muted) / before (red, struck through) / after (green). Rendered from `old_values`/`new_values`.
  - Meta line: `IP · user agent · record #id` in monospace, muted.
- **Pagination**: server-side `MatPaginator`, 50 rows/page default.
- Empty state: "No audit events match these filters" + Clear-all action.

### 7.3 Client-detail Audit tab — "Day Book"

A narrated timeline inside the existing client detail view, fed by `/api/admin/audit/clients/{clientId}`. Optimized for reading one client's story; a non-technical partner should be able to read it.

- **Security alert strip** at top when security events exist in range: "⚠ N access-denied events involving this client in the last 30 days — Review →" (links to the Ledger pre-filtered to this client + security family).
- **Day groups**: uppercase day header ("Today — July 15", "Yesterday — July 14", then "Sunday — July 13") with a muted event count; entries hang on a left timeline rail.
- **Entries**: a colored circular node per action family (same taxonomy) + one plain-language sentence with bold actor and highlighted object, time right of the sentence. Sentence templates are generated per action type from the audit row (e.g. `DOCUMENT_UPLOADED` → "**Jane Wong** uploaded **T1-2025.pdf** (238 KB)"; `ENGAGEMENT_STATUS_CHANGED` → "**Jane Wong** moved engagement **T2 2025** from Start to **In processing** — 'docs received'"). Diffs read as sentences here, not tables; fall back to "updated N fields" beyond 2 changed fields.
- **Pagination**: "Load more" (append), not a paginator.
- This is a custom template component (no MatTable) — same DTO, different rendering.

### 7.4 Build notes

- Services under `src/app/core/services/` (`AuditService` with `search(filters, page)` and `forClient(clientId, page)`); feature components lazy-loaded with the admin routes.
- Timestamps arrive as UTC instants; render in the browser's local time zone.
- Per project convention, the final task group must include a Playwright e2e test in `e2e/` covering: load global page → apply an action-family filter → expand a row and see the diff; and client tab → timeline renders grouped by day.

---

## 8. Relationship to Existing `client_engagement_history`

`client_engagement_history` remains the **canonical** record for engagement status changes. It is not replaced. `audit_logs` adds:

- A **single unified view** across all resource types (not just engagements).
- Extra context: `old_values`/`new_values` diff, `actor_email` snapshot, IP/user agent.
- Auth and access-violation events outside the engagement domain.

Both tables are maintained going forward.

---

## 9. Testing Strategy

The write-timing choice (Section 2) shapes how this is testable — spell it out so tests don't green-light a broken implementation:

- **Same-transaction writes are visible inside rolled-back tests.** In `@DataJpaTest` / `@Transactional` service tests, `record()` joins the test transaction, so `auditLogRepository.count()` assertions work normally — no commit needed. (Had we used `AFTER_COMMIT` events, these tests would pass while production wrote nothing, or vice versa.)
- **`recordDetached` commits for real even when the test rolls back** (`REQUIRES_NEW` is an independent transaction). Tests covering `ACCESS_DENIED` must delete their `audit_logs` rows in `@AfterEach` or they leak into the shared local PostgreSQL.
- **Per category, one test that asserts the row content** (action, actor, resource, client_id, diff maps) — not just row count.
- **Update-path test must prove old ≠ new**: mutate a field, assert `old_values` holds the pre-change value. This is the regression test for the snapshot-aliasing bug (Section 5.3 rule 1).
- **JSONB round-trip**: at least one test that persists non-trivial `Map` content and reads it back, against the real PostgreSQL (per project convention: `@DataJpaTest` + `@AutoConfigureTestDatabase(replace = NONE)` — H2 would not exercise JSONB).
- **Auth-path tests**: logout with no/expired principal must not NPE; email-OTP failure must produce an `AUTH_LOGIN_FAILED` row.

---

## 10. Retention & Storage Estimates

| Volume Assumption | Estimate |
|-------------------|---------|
| 50 clients, 5 operations/day avg | ~250 rows/day |
| 1 year retention | ~91,000 rows |
| Average row size (with JSONB) | ~500 bytes |
| 1-year storage | ~45 MB |

Retention: retain audit records for **7 years** (accounting record-keeping norm), then archive to cold storage via a scheduled job. Note the tension with privacy-law erasure rights: `actor_email` snapshots and changed-field diffs may contain personal data. The whitelist rule (Section 5.3) minimizes exposure; if an erasure request ever lands, the accepted practice is to pseudonymize the affected `actor_email`/diff values in place rather than delete rows — document that procedure when it first arises, don't build it speculatively.

---

## 11. Migration Plan

1. **V16** — `audit_logs` table + indexes (no data migration).
2. `audit/` package: `AuditLog`, `AuditAction`, `AuditResourceType`, `AuditLogRepository`, `AuditService`.
3. Wire `AuditService` into `ClientService`, `ClientEngagementService`, `DocumentService`, `MeDocumentService`, `AdminExportService`.
4. Auth hooks: `OAuth2SuccessHandler` (login), `AuthEmailService` (OTP login/failure/signup), `AuthController.logout()`.
5. `OAuth2FailureHandler` — new class, register in `SecurityConfig`.
6. `ACCESS_DENIED` via `recordDetached` (or `GlobalExceptionHandler` hook).
7. `/api/admin/audit` endpoints + admin UI tab.

Steps 1–6 are backend-only and can ship before the UI in step 7. Recommended verification discipline: **after wiring each category, prove it produces a correct row via a test before wiring the next** — every failure mode in this design (transaction timing, JSONB binding, snapshot aliasing) is one where the code compiles and the table stays silently empty or wrong.

---

## 12. Security Considerations

- **Append-only — enforced honestly.** `@Immutable` on the entity and no repository delete/update methods give app-level protection. DB-level `REVOKE UPDATE, DELETE ON audit_logs FROM <app_user>` only works if the app connects as a **non-owner** role — the table owner bypasses grants, and today the app user runs Flyway and owns the schema. So: app-level enforcement now; add the role separation (`app_user` distinct from migration owner) as a production hardening step, not a claim the current setup can't keep.
- Audit endpoints are `ROLE_ADMIN` only (existing `/api/admin/**` matcher).
- `actor_email` is an immutable snapshot — the durable identity record even if the `users` row is deleted. `performed_by` uses `ON DELETE SET NULL` so user cleanup never fails on the FK.
- Audit writes are **synchronous and transactional with the business change** — an audit failure fails the action. That is the guarantee, not a bug; do not wrap `record()` in try/catch.
- `ip_address` uses `getRemoteAddr()` (direct connections). If a reverse proxy is ever introduced, switch to `server.forward-headers-strategy=framework` — never trust raw `X-Forwarded-For`.
- `AUTH_LOGIN_FAILED` rows have `performed_by = NULL`, `actor_role = 'UNKNOWN'` by design — no authenticated user exists at failure time. The IP/user-agent columns are what make these rows useful.
- Coverage boundary: the trail records application-level actions only; direct DB access is invisible to it (see Section 2).
