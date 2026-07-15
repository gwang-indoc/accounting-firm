# Audit Log — Implementation Notes

Working log for the implementation of `docs/audit-log-design.md`, migration steps 1–6.
Completed 2026-07-15. Final state: **343 tests, 0 failures, BUILD SUCCESS** (baseline before
starting was 311 tests with 14 pre-existing errors — see Deviation 6).

## Progress

- [x] 1. V16 migration + audit package core (entity, enums, repository, AuditService) — 10 tests green, JSONB round-trip + REQUIRES_NEW commit proven against real PostgreSQL
- [x] 2. Service wiring: client / engagement / document / export / messaging / user-client link — 119 tests green incl. update-path old≠new regression test
- [x] 3. Auth hooks: OAuth2 success + failure handler, email OTP login/failure/signup, guarded logout — 38 tests green
- [x] 4. ACCESS_DENIED via `recordDetached` at all 5 `ClientAccessDeniedException` throw sites (ClientService ×3, ClientEngagementService.findClientForAdmin, AdminExportService.validateOwnership)
- [x] 5. Full suite green (343/343)

## Deviations

_Deviations from `docs/audit-log-design.md`, conservative option chosen, logged as encountered._

1. **Download/ZIP audit uses `recordDetached` (REQUIRES_NEW), not `record`.** The design said `record()` "starts its own transaction if none exists" on read paths — but `getDocumentForDownload`, `getMyDocumentForDownload`, and `zipForYear` run inside `@Transactional(readOnly = true)`. A joined write there would not flush (Hibernate flush mode MANUAL) — silently no row. Conservative fix: REQUIRES_NEW for all read-path audit writes; the doc's `recordDetached` semantics were extended to cover "caller transaction cannot carry the write", not just rollback paths.

2. **`DATA_EXPORTED` is recorded in `AdminExportController`, not `AdminExportService`.** The export request fans out over three read-only streaming service methods (CSV-only / docs-ZIP / combined-ZIP); the controller is the single point that sees exactly one export request, after the stream completed. Recording in each service method would double-count the combined path and audit rows for aborted streams.

3. **Several designed actions have no code path yet and are wired nowhere:** `ENGAGEMENT_UPDATED`, `ENGAGEMENT_DELETED` (no update/delete engagement endpoints exist), `THREAD_DELETED` (no thread deletion endpoint), `USER_CLIENT_UNLINKED` (no unlink flow — linking is auto-only). The enum values exist so the vocabulary is stable; wire them when the endpoints appear.

4. **`ClientService.create/update/deleteClient` gained `@Transactional`.** They previously ran on repository-level transactions only; without a method-level transaction the audit row would not be atomic with the business change (the design's core guarantee). Behavior is otherwise unchanged.

5. **`MessagingService.post*Reply` now uses the `save()` return value for the audit resource id.** The methods previously ignored the return; with JPA these are the same instance, so production behavior is identical — but the audit call needs the persisted id and mocked repositories may return a different instance.

6. **The baseline was NOT green — CLAUDE.md's "fix a failing baseline first" applied mid-flight.** The initial baseline run reported exit 0 only because the output was piped through `tail` (pipeline exit code masked Maven's failure); it actually had 14 pre-existing errors. All were fixed as part of this change since they blocked verification:
   - `ClientRepositoryTest` / `ClientBusinessTypeTest` (9 errors): `@BeforeEach` cleanup called `deleteAll()` on `clients` while committed dev data (client 1460 with 5 engagements from June) violated the `client_engagements → clients` FK. Fixed the cleanup order: history → engagements → documents → clients. All deletions roll back with the test transaction — the dev data is untouched.
   - `JwtAuthFilterTest` (2 errors): stale `@MockitoBean` list — `AdminEngagementController` had been added without mocking `ClientEngagementService`. Added it (plus the new `AuditService` mock this change requires).
   - `ContactSecurityTest` / `ContactIntegrationTest` (3 errors): these `@SpringBootTest`s only passed with `SPRING_DATASOURCE_*` env vars exported, because `src/test/resources/application.yml` shadows the main `application.yml` on the test classpath (so datasource, `spring.mail.host`, and `contact.notification-email` were undefined). Added the missing properties to their `@DynamicPropertySource` blocks; the tests are now hermetic. `ContactService` catches `MailException`, so the unreachable localhost SMTP host is safe.

7. **`OAuth2FailureHandler` redirects to `/login?error`** — the same target Spring Security uses when no failure handler is registered, so observable login-failure behavior is unchanged; the handler only adds the audit write.

## Stage 1 test summary

- New audit tests: `AuditLogRepositoryTest` (JSONB round-trip vs real PostgreSQL), `AuditServiceIntegrationTest` (actor resolution, SYSTEM/UNKNOWN fallbacks, REQUIRES_NEW commit proof), `AuditServiceStaticsTest` (diff/maskEmail), per-service `*AuditTest` classes asserting exact row content, `OAuth2FailureHandlerTest`, plus audit assertions in `AuthControllerTest`/`AuthEmailControllerTest`/`OAuth2SuccessHandlerTest`.
- The update-path test (`ClientServiceAuditTest.updateClient_recordsDiffOfChangedFieldsOnly_…`) is the regression guard for the snapshot-aliasing bug (design doc §5.3 rule 1).
- `AuditServiceIntegrationTest.recordDetached_…` commits real rows (REQUIRES_NEW); the class purges `audit_logs` in a committed transaction in `@BeforeEach` so residue never accumulates.

## Notes (not deviations, but worth knowing)

- Project uses no Lombok — the design doc's `@RequiredArgsConstructor` sketches are implemented as plain constructors, matching codebase style.

---

# Stage 2 — read API + admin UI (2026-07-15)

## What was built

**Backend (design doc §6):** `AuditController` at `/api/admin/audit` (covered by the existing
`/api/admin/**` ADMIN matcher) with the paginated list, `/clients/{clientId}`, and
`/users/{userId}` endpoints. Filtering via `AuditQueryService` (JPA Specification): action list,
resourceType, performedBy, clientId, actorEmail-contains, description-contains (`q`), and date
range; sorted `performed_at DESC, id DESC`; page size capped at 200. Response is the §6 shape
(`content/page/size/totalElements`).

**Frontend (design doc §7):**
- `core/models/audit.model.ts` — DTOs + the six-family action taxonomy (§7.1) as
  `FAMILY_ACTIONS`/`familyOf()`.
- `core/services/admin-audit.service.ts` — `search(params)` and `forClient(clientId, page, size)`.
- **Ledger** (`/admin/audit`, §7.2): filter toolbar (search, date range, action family, client,
  actor email) with removable active-filter chips, server-side pagination, expandable rows with
  the before/after field-diff table + IP/user-agent/record meta line, orange striping on
  security rows. Accepts `?clientId=&family=` query params (used by the Day Book alert link).
- **Day Book** (`/admin/clients/:id/audit`, §7.3): day-grouped timeline with family-colored
  nodes, actor + description sentences (updates get an inline `field: old → new` summary for
  ≤2 fields), security alert strip linking to the pre-filtered Ledger, Load-more pagination.
- Navbar "Audit Log" link (admin only) + "Audit" row action in the clients list; `audit.*`
  i18n keys added to both `en` and `zh` admin dictionaries.

## Stage 2 deviations

8. **The Day Book is a sibling route, not a tab.** §7.3 assumed a client-detail view with tabs;
   the app has no such shell — every client sub-page (`documents`, `messages`, `workflow`) is a
   separate full-page route reached from the clients list. The audit timeline follows that
   pattern (`/admin/clients/:id/audit` + an "Audit" action button per client row).
9. **Plain HTML table + manual pagination, not MatTable/MatPaginator.** §7.2 named the Material
   components, but nothing in this codebase uses them — all lists are hand-styled tables with
   signal-driven Prev/Next pagination. The Ledger matches the house pattern (server-side rather
   than client-side paging, since audit volume grows unbounded).
10. **Actor filter is an email-contains text input, not a user dropdown.** No endpoint lists
    users, and building one for a filter widget wasn't justified. The backend also supports
    `performedBy` (exact user id) for the `/users/{userId}` endpoint.
11. **`old_values`/`new_values` are returned in list rows**, not a separate detail request —
    §6 suggested detail-only, but at 50 rows/page the payload cost is negligible and the
    expand-row interaction needs no second round-trip.
12. **The frontend Vitest suite was already failing before Stage 2** — ~101 failures across
    13–14 spec files (e.g. missing `TranslateService` providers in portal specs), plus
    run-to-run flaky "victims" where a spec that passes in isolation fails in the full run.
    Verified by stashing all Stage 2 changes and re-running: the failing-file sets are
    identical with and without the changes (modulo one flaky victim per run). All 14 new
    audit tests pass; repairing the pre-existing suite is a separate effort.

## Stage 2 test summary

- Backend: `AuditQueryServiceIntegrationTest` (7 filter/pagination/diff tests against real
  PostgreSQL), `AuditControllerTest` (4 tests: §6 JSON shape, full param binding, forced
  client/user filters). Full backend suite green.
- Frontend: `admin-audit.service.spec.ts` (URL/param building), `admin-audit.component.spec.ts`
  (rows, security striping, expandable diff, family-filter query, empty state),
  `admin-client-audit.component.spec.ts` (day grouping, security strip, inline diff sentence,
  load-more append). All pass.
- E2E: `e2e/admin-audit.spec.ts` — Ledger: rows render → expand shows diff + meta → family
  filter narrows via `action` params; Day Book: day-grouped timeline + security alert strip →
  Review link lands on the pre-filtered Ledger. Both pass (mocked API, per house pattern).
