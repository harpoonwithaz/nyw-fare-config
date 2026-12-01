## Epic 5: Configuration Review, Validation, and Publishing

### Story 5.1: View Pending Configuration Changes

- **GitHub Issue Title:** `[Epic 5] View Pending Configuration Changes`
- **Iteration:** <span class="it3-modified">2-3 (Fare-draft review implemented in iteration 2; availaibility draft review and publishing integration implemented in Iteration 3)</span>
- **Story Points:** `3`
- **Story Description:** <span class="it3-modified">As an authenticated NY Waterway Operator, I want to review pending fare and availaibility configuration drafts before publication, so that I can verify configuration changes without modifying the published catalog.</span>
- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`).

#### Preconditions & Triggers

- **Precondition:** The user is authenticated and has access to the Review & Publish page.
- **Precondition:** Pending fare drafts, if any, are stored in the application's PostgreSQL database for the selected tenant.
- **Trigger:** The user opens the Review & Publish page (`GET /publishing/review`).

#### Actions / Postconditions

- **Action:** Spring Boot backend retrieves tenant-specific pending drafts using `FareDraftService` and prepares the review data through `StagingService`.
- **Action:** The page displays changed fare entries, including origin, destination, product, original rate, staged draft rate, and status.
- **Action:** Both multi-origin and zonal fare drafts are supported.
- **Action:** The pending-changes API (`GET /api/publishing/pending-changes`) supplies review data to the frontend.
- **Action:** <span class="it3-added">The backend retrieves pending availability rules through `AvailabilityRuleRepository` using the selected tenant code and pending publication status.</span>
- **Action:** <span class="it3-added">The page displays availability changes, including the affected terminal, route scope, product, and proposed availability status.</span>
- **Action:** <span class="it3-added">The page displays individual fare and availability change counts and a combined pending-change count.</span>
- **Action:** <span class="it3-added">Availability changes outside the supported publishing scope are identified in the review interface.</span>
- **Postcondition:** The user can inspect pending changes without publishing them.
- **Postcondition:** If no changed drafts exist, the page displays an empty-state message.
- **Postcondition:** <span class="it3-modified">Authorized administrators can initiate the publication workflow described in Story 5.3.</span>

#### Acceptance Criteria

1. Authenticated users with the appropriate roles can access the Review & Publish page. Unauthenticated users must log in before accessing it.
2. The review lists pending fare changes for the selected tenant from locally staged PostgreSQL records.
3. Each changed fare row displays the tenant, fare mode, origin, destination, product, original rate, staged draft rate, and status, as applicable.
4. Changed fare drafts are identifiable in the review interface.
5. Both multi-origin and zonal fare drafts are represented correctly.
6. If no pending changed fares exist, the application displays an appropriate empty-state message.
7. Configuration retrieval and preparation are performed server-side through Java services. JavaScript handles frontend rendering and interactions.
8. Viewing pending changes does not modify drafts or publish configuration data.
9. <span class="it3-added">Pending availability changes are retrieved from PostgreSQL and displayed alongside fare changes.</span>
10. <span class="it3-added">The combined pending-change count reflects both fare and availability drafts.</span>
11. <span class="it3-added">The review interface identifies availability changes that are outside the supported publication scope.</span>
12. <span class="it3-added">Authorized administrators can proceed to the publication workflow.</span>

#### UI Mockup

```text
Review & Publish - NYW_SANDBOX

Total Pending Changes: 3
Fare Changes: 2
Availability changes: 1

Fare Changes:
Origin    Destination  Product       Original   Staged
HOB14ST   BROOKFD      ADULT_ONEWAY   $12.75     $12.00
HOB14ST   BROOKFD      FULL_10TRIP    $116.50    $110.00

Availability Changes:
Terminal  Route Scope  Product       Proposed Status
BELFORD   ALL          BIKE_ONEWAY   Not Available

[Publish Configuration]
```

*Illustrative values only; not actual database records.*

#### Test Scenarios

- **Manual (Fare Review):** Stage a changed fare draft and verify that the original and staged prices appear side by side.
- **Manual (Availability Review):** Stage a terminal-wide availability change and verify that it appears in the availability review table.
- **Manual (Combined Review):** Stage both fare and availability changes and verify that the individual and combined pending-change counts are correct.
- **Manual (No Changes):** Open the Review & Publish page without pending changes and verify the empty state.
- **Manual (Read-only):** Verify that opening the review page does not publish configuration data.
- **Manual (Access Control):** Verify that authenticated users can access the review page and unauthenticated users must log in.
- **Automated (Spring MVC Test):** Use JUnit and `MockMvc` to verify pending-changes retrieval and controller behavior.
- **Automated (Backend Service Test):** Verify that `StagingService` maps pending fare drafts correctly and excludes unchanged entries.

#### Actionable Sub-tasks

- [x] Create the Review & Publish page.
- [x] Retrieve locally staged fare drafts through `FareDraftService` and `StagingService`.
- [x] Display original and staged fare prices side by side.
- [x] Identify changed fare entries.
- [x] Support multi-origin and zonal fare draft review.
- [x] Implement the tenant-specific pending-changes API.
- [x] Implement automated tests for pending-changes retrieval.
- [x] Retrieve pending availability changes from PostgreSQL.
- [x] Display availability changes alongside fare changes.
- [x] Update individual and combined pending-change counters.
- [x] Integrate the review page with the publication workflow.
- [x] Manually verify fare and availability review functionality.
- [ ] Implement comprehensive schedule-change review.
- [ ] Implement mandatory review-completion tracking.

---

### Story 5.2: Validate Configuration Discrepancies

- **GitHub Issue Title:** `[Epic 5] Validate Configuration Discrepancies`
- **Iteration:** `3`
- **Story Points:** `3`
- **Story Description:** <span class="it3-modified">As a NY Waterway Operator, I want to validate the sandbox ticket configurations against the provided reference dataset, so that I can identify incorrect settings and progressively correct configuration discrepancies.</span>
- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`).

#### Preconditions & Triggers

- **Precondition:** The user is authenticated with either the `OPERATOR` or `CLIENT_SERVICES` role.
- **Precondition:** The `NYW_SANDBOX` configuration is accessible through the Caracal backend API.
- **Precondition:** <span class="it3-modified"> The provided reference dataset is available at `config/nyw-sheet-2026-09-25.json`, or at a custom location specified through `CARACAL_NYW_SHEET_PATH`.</span>
- **Trigger:** The user navigates to the Configuration Validation page and clicks the "Run Validation" button.

#### Actions / Postconditions

- **Action:** The Spring Boot application retrieves current sandbox configuration information through the Java `CaracalApiClient`.
- **Action:** `ValidationService.java` compares the current sandbox configuration against the expected values in `nyw-sheet-2026-09-25.json`.
- **Action:** The service identifies supported ticket pricing and availability discrepancies.
- **Action:** The application displays detected discrepancies, their expected and actual values, and the total number of remaining issues.
- **Action:** <span class="it3-added">The reference dataset is loaded from an external configurable file rather than being bundled into the application resources.</span>
- **Action:** <span class="it3-added">Missing, malformed, or structurally invalid reference files are handled through explicit validation errors.</span>
- **Postcondition:** Users can identify incorrect configurations and use the appropriate editing features to correct them before publication.
- **Postcondition:** Users can rerun validation after configuration changes to obtain updated results.
- **Postcondition:** Validation does not modify or publish configuration data.

#### Acceptance Criteria

1. Both `OPERATOR` and `CLIENT_SERVICES` users can access configuration validation, subject to application authorization.
2. The application retrieves the current `NYW_SANDBOX` configuration through the Java `CaracalApiClient`.
3. `ValidationService.java` compares sandbox configuration against the provided reference dataset.
4. Validation identifies supported ticket pricing and availability discrepancies.
5. Each discrepancy displays its category, affected terminal or destination route, ticket type, expected value, and actual value, where applicable.
6. The application displays the total number of remaining discrepancies.
7. Users can rerun validation after configuration changes.
8. Matching reference and sandbox values do not produce discrepancies.
9. Missing or malformed reference data produces an appropriate error rather than misleading validation results.
10. Validation is read-only and does not modify or publish configuration data.
11. Configuration comparison logic is implemented server-side in Java.
12. <span class="it3-added">The reference dataset is configurable through `CARACAL_NYW_SHEET_PATH` and is excluded from the Git repository.</span>
13. <span class="it3-added">Automated tests use synthetic reference fixtures rather than requiring the employer-provided dataset.</span>

#### Test Scenarios

- **Manual (Success):** Open the Configuration Validation page with a valid reference dataset and verify that discrepancies are displayed.
- **Manual (Partially Resolved):** Correct supported fare or availability discrepancies, publish the changes, and rerun validation to verify that the updated sandbox configuration is reflected.
- **Manual (External Configuration):** Place the reference dataset in the configured directory and verify that validation operates successfully.
- **Manual (Failure / Edge Case):** Remove or replace the reference file with invalid data and verify that validation reports an appropriate error.
- **Manual (Access Control):** Verify that authorized users can access validation and unauthenticated users cannot.
- **Automated (JUnit Service Test):** Test `ValidationService` using synthetic JSON fixtures and mocked Caracal responses.
- **Automated (Missing File):** Verify that an unavailable reference file produces an appropriate exception.
- **Automated (Malformed File):** Verify that invalid JSON produces an appropriate exception.
- **Automated (Invalid Structure):** Verify that a reference dataset without the required machine data is rejected.
- **External Integration Verification:** Run the employer-provided `check-against-sheet.mjs` script to independently verify changes to the live sandbox configuration.

#### Actionable Sub-tasks

- [x] Create the Configuration Validation page.
- [x] Implement backend validation functionality.
- [x] Retrieve sandbox configuration through `CaracalApiClient`.
- [x] Load and parse the employer-provided reference dataset.
- [x] Implement server-side reference comparison in `ValidationService`.
- [x] Display supported configuration discrepancies.
- [x] Display the remaining discrepancy count.
- [x] Support rerunning validation.
- [x] Externalize the reference JSON configuration.
- [x] Exclude the local configuration directory from Git.
- [x] Handle missing, malformed, and structurally invalid reference files.
- [x] Implement automated JUnit validation tests using synthetic fixtures.
- [x] Manually verify validation with the configured reference dataset.
- [x] Independently verify live configuration corrections using the employer-provided checker.
- [ ] Resolve every remaining sandbox discrepancy.

---

### Story 5.3: Publish Verified Configurations

- **GitHub Issue Title:** `[Epic 5] Publish Verified Configurations`
- **Iteration:** `3`
- **Story Points:** `2`
- **Story Description:** <span class="it3-modified">As a Caracal Administrator, I want to publish reviewed fare and availability configuration drafts, so that supported corrections can be applied to the NY Waterway sandbox and released through the Caracal publication workflow.</span>
- **Actors / Personas:** Caracal Administrator (`CLIENT_SERVICES`), Authenticated Operator (`OPERATOR`) with view-only publication access.

#### Preconditions & Triggers

- **Precondition:** The user is authenticated with the `CLIENT_SERVICES` role.
- **Precondition:** The selected tenant is `NYW_SANDBOX` and uses the origin-destination fare model.
- **Precondition:** The Caracal backend API is accessible.
- **Precondition:** At least one supported pending fare or availability draft exists in PostgreSQL.
- **Precondition:** Pending changes satisfy the applicable publication-service checks.
- **Trigger:** An authorized administrator clicks the Publish Configuration button and confirms the publication.

#### Actions / Postconditions

- **Action:** The application presents a confirmation prompt before initiating publication.
- **Action:** <span class="it3-added">`PublishingService` coordinates the fare and availability publication workflow and prevents overlapping publication requests within the application instance.</span>
- **Action:** <span class="it3-added">`FarePublicationService` retrieves pending fare drafts through `FareDraftService` and verifies their current baseline values using `FareService`.</span>
- **Action:** <span class="it3-added">Supported fare changes are applied through `POST /functions/od-matrix-set` using the appropriate price rule set, origin, destination, and target price.</span>
- **Action:** <span class="it3-added">`AvailabilityPublicationService` retrieves pending availability rules from PostgreSQL and resolves their corresponding Caracal rate assignments using `POST /functions/rate-table-get`.</span>
- **Action:** <span class="it3-added">Supported terminal-wide availability changes are applied through `POST /functions/rate-assignment-update`.</span>
- **Action:** <span class="it3-added">The publication services verify the applied fare and availability values against the Caracal backend.</span>
- **Action:** The backend sends `POST /functions/catalog-publish` through `CaracalApiClient`, with `tenantCode` set to `NYW_SANDBOX` and the appropriate `X-Actor` header.
- **Action:** The application retrieves publication records through `GET /functions/publication-list` and verifies the newly returned publication identifier.
- **Action:** <span class="it3-added">After successful publication verification, fare drafts are marked as committed and availability rules are marked as no longer pending publication.</span>
- **Postcondition:** Successful publication is reported only after the expected publication record has been verified.
- **Postcondition:** Publication failures and uncertain publication outcomes are reported without falsely indicating success.
- **Postcondition:** Published changes are reflected in the Caracal sandbox configuration and publication history.

#### Acceptance Criteria

1. Only authenticated users with the `CLIENT_SERVICES` role can initiate publication.
2. `OPERATOR` users can review configuration changes but cannot initiate publication.
3. Publication is restricted to the supported `NYW_SANDBOX` origin-destination configuration.
4. The application requires explicit confirmation before submitting a publication request.
5. The backend retrieves pending fare and availability drafts from PostgreSQL.
6. Supported fare drafts are checked against current Caracal baseline values before being applied.
7. Supported fare changes are applied through `POST /functions/od-matrix-set`.
8. Supported terminal-wide availability changes are applied through `POST /functions/rate-assignment-update`.
9. Unsupported availability changes, including route-specific changes, temporal conditions, and permanent phase-outs, are rejected by the publication service.
10. Applied fare and availability changes are verified against the backend.
11. The application sends `POST /functions/catalog-publish` with the correct tenant code and actor header.
12. The application verifies the expected publication identifier using `GET /functions/publication-list?tenant=NYW_SANDBOX`.
13. Publication is reported as successful only after backend publication verification.
14. Successfully published fare drafts are marked as committed.
15. Successfully published availability rules are marked as no longer pending publication.
16. Publication failures produce appropriate error messages.
17. The application prevents overlapping publication requests within the running application instance.
18. Publication requests are associated with the initiating actor through the `X-Actor` header.
19. Supported corrections can be independently verified using the employer-provided spreadsheet-checking script.

#### Test Scenarios

- **Manual (Fare Publication):** Stage a supported fare price correction, review the draft, confirm publication, and verify the updated fare through the Caracal backend.
- **Manual (Availability Publication):** Stage a terminal-wide product availability correction, publish the draft, and verify that the corresponding rate assignment has been updated.
- **Manual (Combined Publication):** Stage both fare and availability changes, publish them through the same workflow, and verify both configuration updates.
- **Manual (Draft Finalization):** Verify that successfully published fare drafts are marked as committed and availability rules have `pendingPublish` set to `false`.
- **Manual (External Verification):** Run `check-against-sheet.mjs` before and after publication to verify that supported configuration discrepancies have been corrected.
- **Manual (Cancellation):** Cancel the publication confirmation and verify that no publication request is submitted.
- **Manual (Access Control):** Verify that an `OPERATOR` cannot initiate publication.
- **Manual (Failure / Edge Case):** Verify that unsupported drafts or backend failures do not produce a false publication-success message.
- **Automated (Fare Publication Service):** Use `FarePublicationServiceTest` to verify baseline checking, supported fare updates, backend verification, invalid drafts, and failure handling.
- **Automated (Availability Publication Service):** Use `AvailabilityPublicationServiceTest` to verify rate assignment resolution, availability updates, unsupported changes, backend verification, and draft finalization.
- **Automated (Publishing Service):** Use `PublishingServiceTest` to verify workflow coordination, publication verification, failure handling, duplicate-request prevention, and successful draft finalization.
- **Automated (Integration Test):** Use `PublicationIntegrationTest` to verify publication endpoint behavior and integration with the publication services.

#### Actionable Sub-tasks

- [x] Create the publication interface.
- [x] Implement Spring Boot publication controller endpoints.
- [x] Integrate the review interface with the publication workflow.
- [x] Retrieve pending fare drafts from PostgreSQL.
- [x] Retrieve pending availability rules from PostgreSQL.
- [x] Implement fare baseline verification.
- [x] Implement fare updates through `od-matrix-set`.
- [x] Implement rate assignment retrieval through `rate-table-get`.
- [x] Implement terminal-wide availability updates through `rate-assignment-update`.
- [x] Verify applied fare and availability changes against Caracal.
- [x] Reject unsupported availability changes.
- [x] Add a publication confirmation prompt.
- [x] Implement catalog publication through `catalog-publish`.
- [x] Verify publication identifiers through `publication-list`.
- [x] Finalize successfully published fare drafts.
- [x] Finalize successfully published availability rules.
- [x] Implement publication success and failure feedback.
- [x] Implement application-level protection against overlapping publication requests.
- [x] Implement automated publication service and integration tests.
- [x] Manually verify live fare publication.
- [x] Manually verify live availability publication.
- [x] Manually verify combined fare and availability publication.
- [x] Independently verify configuration corrections using the employer-provided checker.
- [x] Demonstrate the publication workflow to the employer.
- [ ] Verify all authorization and cancellation scenarios on the final integrated branch.
- [ ] Implement mandatory review-completion tracking.
- [ ] Implement route-specific availability, temporal conditions, and permanent phase-out publication.
- [ ] Implement transactional recovery or reconciliation for partially applied remote changes.

#### Scope Adjustments and Known Limitations

The original story proposed requiring zero remaining configuration discrepancies before allowing publication. The implemented Iteration 3 workflow instead supports incremental publication of supported configuration corrections, consistent with the team's agreed implementation scope.

Mandatory review-completion tracking, zero-discrepancy gating, and validation freshness tracking have not been implemented.

Route-specific availability changes, temporal availability conditions, permanent product phase-outs, schedule changes, and zonal fare publication are outside the supported publication scope.

Remote Caracal configuration updates are performed through separate API requests and are not atomic. If a later request fails, earlier remote changes may already have been applied. Additional recovery and reconciliation mechanisms would be required for stronger production-level guarantees.

Concurrent publication protection is implemented within the running application instance and does not provide distributed locking across multiple application instances.

---

### Story 5.4: View Configuration Change and Publication History

- **GitHub Issue Title:** `[Epic 5] View Configuration Change and Publication History`
- **Iteration:** `3`
- **Story Points:** `2`
- **Story Description:** As a NY Waterway Operator, I want to view the history of ticket configuration changes and publications, so that I can track who made changes, when they were made, and maintain accountability for configuration updates.
- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`).

#### Preconditions & Triggers

- **Precondition:** The user is authenticated with an appropriate application role.
- **Precondition:** The `NYW_SANDBOX` environment is accessible through the Caracal backend API.
- **Trigger:** The user navigates to the Configuration History page.

#### Actions / Postconditions

- **Action:** The Spring Boot application retrieves configuration change records through `/functions/audit-log-get` using `CaracalApiClient`.
- **Action:** The application retrieves publication records through `/functions/publication-list` using `CaracalApiClient`.
- **Action:** The history interface presents configuration activity and publication information returned by the backend.
- **Action:** Available operation, actor, timestamp, publication identifier, and configuration details are displayed where supported by the backend.
- **Action:** <span class="it3-added">Publication history retrieval is also used by Story 5.3 to verify successful catalog publications.</span>
- **Postcondition:** Users can inspect configuration changes and publication records without modifying configuration data.
- **Postcondition:** History retrieval does not initiate publication.

#### Acceptance Criteria

1. Authorized users can access the Configuration History page.
2. The application retrieves configuration change records through `/functions/audit-log-get`.
3. Audit records display available operation, actor, and timestamp information.
4. Additional configuration change details are displayed where available.
5. Publication records are retrieved through `/functions/publication-list`.
6. Publication records display available identifiers, timestamps, and actor information.
7. Configuration activity and publication records are distinguishable.
8. Empty history responses are handled appropriately.
9. Backend retrieval failures are handled without presenting misleading history results.
10. History retrieval is performed server-side through Java.
11. Viewing configuration history does not modify or publish configuration data.

#### Test Scenarios

- **Manual (Configuration History):** Modify a supported sandbox configuration, open the history page, and verify that the corresponding configuration activity is displayed.
- **Manual (Publication History):** Publish a supported configuration change and verify that the new publication appears in the publication history.
- **Manual (No History):** Verify that empty history responses produce an appropriate empty state.
- **Manual (Failure / Edge Case):** Simulate a backend retrieval failure and verify appropriate error handling.
- **Manual (Access Control):** Verify that authorized users can access the history page and unauthenticated users cannot.
- **Automated (Controller Test):** Use JUnit and `MockMvc` to verify history page retrieval, model attributes, and authorization.
- **Automated (Service Test):** Mock Caracal audit and publication responses to verify record retrieval, empty responses, and failure handling.
- **Automated (Publication Verification):** Verify that `PublishingService` checks for the expected publication identifier before reporting successful publication.

#### Actionable Sub-tasks

- [x] Create the Configuration History page.
- [x] Implement backend history retrieval functionality.
- [x] Extend `CaracalApiClient` to retrieve audit records.
- [x] Extend `CaracalApiClient` to retrieve publication records.
- [x] Integrate publication history verification with Story 5.3.
- [x] Implement automated publication history verification tests.
- [x] Verify publication records through the live Caracal publication workflow.
- [ ] Confirm all history-specific automated test coverage.
- [ ] Complete final manual verification of audit record display, empty states, and backend failure handling.
- [ ] Verify history-specific access control on the final integrated branch.

---

### Epic 5: Iteration 3 Progress and Velocity

| Story | Story Points | Planned Iteration | Implementation Status |
|---|---:|---|---|
| 5.1 - View Pending Configuration Changes | 3 | 2, extended in 3 | Core review functionality completed; extended to availability drafts |
| 5.2 - Validate Configuration Discrepancies | 3 | 3 | Core validation functionality implemented |
| 5.3 - Publish Verified Configurations | 2 | 3 | Agreed publication scope implemented and demonstrated |
| 5.4 - View Configuration Change and Publication History | 2 | 3 | Core history functionality implemented; final verification pending |
| **Total Epic 5 Story Points** | **10** | | |
