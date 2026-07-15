# Audit Log — Implementation Notes (Stage 1: backend)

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

## Test summary

- New audit tests: `AuditLogRepositoryTest` (JSONB round-trip vs real PostgreSQL), `AuditServiceIntegrationTest` (actor resolution, SYSTEM/UNKNOWN fallbacks, REQUIRES_NEW commit proof), `AuditServiceStaticsTest` (diff/maskEmail), per-service `*AuditTest` classes asserting exact row content, `OAuth2FailureHandlerTest`, plus audit assertions in `AuthControllerTest`/`AuthEmailControllerTest`/`OAuth2SuccessHandlerTest`.
- The update-path test (`ClientServiceAuditTest.updateClient_recordsDiffOfChangedFieldsOnly_…`) is the regression guard for the snapshot-aliasing bug (design doc §5.3 rule 1).
- `AuditServiceIntegrationTest.recordDetached_…` commits real rows (REQUIRES_NEW); the class purges `audit_logs` in a committed transaction in `@BeforeEach` so residue never accumulates.

## Notes (not deviations, but worth knowing)

- Project uses no Lombok — the design doc's `@RequiredArgsConstructor` sketches are implemented as plain constructors, matching codebase style.
