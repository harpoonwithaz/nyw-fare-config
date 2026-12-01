## Epic 3: Ticket Availability and Product Lifecycle Management

This document defines the formal user stories and technical tasks for Epic 3 of the NY Waterway Fare Configuration Tool. Each story adheres strictly to the CMPT 276 agile project specification, INVEST criteria, and standardized persona definitions.

::: {.it2-added}
**Iteration 2 Architectural Update:** Stories **3.1** and **3.3** were delivered in Iteration 2 using dedicated PostgreSQL tables (`availability_rules` and `temporal_conditions`), canonical product codes (`ADULT_ONEWAY`, `CHILD_ONEWAY`, `SENIOR_ONEWAY`, `FULL_10TRIP`, `FULL_MONTHLY`), CSRF-protected batch staging (`POST /availability/api/stage`), and automated MockMvc integration tests (`AvailabilityControllerMockMvcTests`). Story **3.2** (Permanent Phase-Outs) and live Caracal REST API synchronization (Stories **3.4–3.6**) are scheduled for Iteration 3.
:::

::: {.it3-added}
**Iteration 3 Architectural Update (v3.0):** Completed end-to-end Epic 3 delivery by hydrating terminals, products, rate tables (`RT-<site>`), and route connectivity directly from Caracal's REST API, adding Origin-Destination route overrides (`ORIGIN->DEST`) and connected-only destination filtering, introducing an Effective Date (`pricingDate`) preview selector synced with `TenantContext`, delivering permanent product phase-out lifecycle controls with `CLIENT_SERVICES` RBAC enforcement (**Story 3.2**), integrating Caracal synchronization (`rate-assignment-update` and `when-condition-create`) with `X-Actor` audit attribution (**Story 3.4**), expanding MockMvc/integration verification tests (**Story 3.5**), and finalizing operational documentation (**Story 3.6**).
:::

---

### Story 3.1: Terminal Ticket Availability UI Controls

- **GitHub Issue Title:** `[Availability] Terminal Ticket Availability UI Controls`

- **Iteration:** <span class="it3-modified">`2` (Refined in `3`)</span>

- **Story Points:** `3`

- **Story Description:** As an authenticated operator, I want interactive toggle switches for individual ticket classes across specific terminal rate tables <span class="it3-added">and connected Origin-Destination routes</span>, so that I can easily manage product availability and control offerings at each station.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* An operator is logged into the application, <span class="it2-added">has selected an active tenant (`NYW_SANDBOX` or `METRA`),</span> and navigates to the Availability view (`/availability`) with <span class="it3-modified">a live Caracal-hydrated terminal selected (and an optional connected destination terminal in `OD` mode)</span>.
  - *Trigger:* The operator flips an availability toggle switch for a ticket product.

- **Actions / Postconditions:**
  - *Action:* The operator clicks a toggle switch corresponding to a ticket class.
  - *Postcondition:* The switch updates its visual state, changes the row status label to `Available` or `Unavailable` with <span class="it3-modified">an `UNSAVED CHANGE` badge, and registers the modification in `stagedAvailabilityDrafts` before batch persistence to PostgreSQL (`availability_rules` with `pending_publish = true`) via `POST /availability/api/stage`, displaying plain-language confirmation banners (`"saved to database"`).</span>

#### Acceptance Criteria

1. <span class="it3-modified">Each active ticket product hydrated from Caracal (`GET /functions/product-list` and `POST /functions/rate-table-get` for `RT-<site>`) per terminal or connected route displays an active/inactive toggle switch, with pending Fare Grid status drafts overlaid automatically.</span>
2. <span class="it3-modified">In Origin-Destination (`OD`) mode, the Destination Terminal dropdown (`#destSelect`) filters out unserved/disconnected destinations via `price-simulate`, supports terminal-wide (`ALL`) and route-specific (`ORIGIN->DEST`) rules, and persists the active destination per tenant in `HttpSession`.</span>
3. <span class="it3-modified">Disabling a ticket class instantly updates its visual status on the table (`Unavailable` and `UNSAVED CHANGE`), guards against accidental navigation/filter loss via a confirmation modal, and persists across page refreshes upon clicking **Save Availability Drafts**.</span>
4. <span class="it2-modified">Accessing `/availability` without an active tenant renders the `"No Tenant Selected"` guidance card, <span class="it3-added">Caracal API outages render a non-blocking error banner without silent mock fallback,</span> and unauthenticated or CSRF-missing `POST /availability/api/stage` requests are rejected (`403 Forbidden`).</span>

#### Test Scenarios

- **Manual (Success):** Select tenant `NYW_SANDBOX`, navigate to `/availability?site=MIDTOWN`, verify disconnected stations do not appear in the Destination dropdown, flip `SENIOR_ONEWAY` to "Off", and click **Save Availability Drafts**. Refresh the page and verify `SENIOR_ONEWAY` remains `Unavailable` (`Saved in DB`).
- **Manual (Failure / Edge Case):** <span class="it2-modified">Navigate to `/availability` with no tenant selected in the global navbar. Verify the `"No Tenant Selected"` feedback card displays and product controls remain hidden.</span>
- **Automated (Unit / Slice / Integration):** <span class="it3-modified">`AvailabilityControllerMockMvcTests` (`@SpringBootTest` + `@AutoConfigureMockMvc` with H2 and mocked `CaracalApiClient`) asserting `GET /availability` shows `"No Tenant Selected"` when no tenant is bound, filters unserved stations out of `#destSelect`, displays a Caracal error banner on outage, rejects missing CSRF tokens (`403 Forbidden`), and persists valid submissions to `AvailabilityRuleRepository`.</span>

#### Actionable Sub-tasks

- [x] Build availability table view with Bootstrap toggle switches (`form-check-input`).
- [x] Connect toggle change listeners to client-side `stagedAvailabilityDrafts` buffer <span class="it3-added">and unsaved-changes navigation/filter confirmation modal</span>.
- [x] Add visual badge rendering (`Available` vs `Unavailable` and `UNSAVED CHANGE` / `Saved in DB`) <span class="it3-added">with non-technical employee-friendly alert copy</span>.
- [x] Implement controller endpoints `GET /availability` and `POST /availability/api/stage` with <span class="it3-added">live Caracal catalog/route hydration, session destination persistence,</span> `AvailabilityRuleRepository` persistence, and `ActorService` audit tracking.
- [x] Write `AvailabilityControllerMockMvcTests` covering view rendering, <span class="it3-added">connected-destination filtering, Caracal outage handling,</span> tenant guardrails, CSRF enforcement, and H2 persistence.

---

### Story 3.2: Permanent Phase-Out Handling & Local Persistence

- **GitHub Issue Title:** `[Availability] Permanent Phase-Out Handling & Local Persistence`

- **Iteration:** <span class="it3-modified">3 (Promoted from Iteration 2)</span>

- **Story Points:** `2`

- **Story Description:** As a Caracal administrator, I want permanent product phase-outs (such as network-wide Senior fare discontinuations) to persist across session reloads, so that discontinued tickets are permanently blocked without breaking underlying database schemas.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* An operator or administrator is logged in with access to product lifecycle settings.
  - *Trigger:* The user flags a ticket product for permanent phase-out <span class="it3-added">or attempts to modify an existing phased-out rule</span>.

- **Actions / Postconditions:**
  - *Action:* <span class="it3-modified">A `CLIENT_SERVICES` administrator stages a rule with `phasedOut = true` (or reactivates a phased-out product).</span>
  - *Postcondition:* <span class="it3-modified">The application updates PostgreSQL (`availability_rules.phased_out`) to permanently disable the product (`PHASED_OUT` / `Unavailable`) across reloads, while rejecting any unauthorized phase-out or reactivation attempt by standard `OPERATOR` accounts with HTTP `403 Forbidden`.</span>

#### Acceptance Criteria

1. Permanent phase-outs completely disable purchasing permissions (`NOT_SOLD` / `PHASED_OUT`) for specified products across terminals/routes.
2. Phased-out states persist in PostgreSQL (`phased_out` column with schema migration default `false`) across session reloads and browser restarts.
3. Phased-out products cannot be flagged or re-enabled by standard `OPERATOR` users without `CLIENT_SERVICES` clearance (`AccessDeniedException` $\rightarrow$ `403 Forbidden`).
4. <span class="it3-modified">Phased-out rows are clearly labeled in the UI and excluded from standard operator toggling without `CLIENT_SERVICES` authorization.</span>

#### Test Scenarios

- **Manual (Success):** Log in as `CLIENT_SERVICES`, phase out a product rule, and refresh the browser. Verify the product remains disabled and labeled as phased out across reloads.
- **Manual (Failure / Edge Case):** Log in as `OPERATOR` and attempt to re-enable or modify a permanently phased-out ticket product via `/availability/api/stage`. Verify the action is blocked with `403 Forbidden` and an error banner displays.
- **Automated (Unit / Slice / Integration):** <span class="it3-modified">`AvailabilityControllerMockMvcTests.operatorCannotModifyPhasedOutStateWhileClientServicesCan` verifying `OPERATOR` reactivation requests return `403 Forbidden` while `CLIENT_SERVICES` requests succeed (`200 OK`) and persist `phasedOut` state.</span>

#### Actionable Sub-tasks

- [x] Add `phasedOut` (`phased_out`) attribute with non-null default to `AvailabilityRule` schema.
- [x] Render phased-out status indicators and guardrails in the availability table UI.
- [x] Enforce `CLIENT_SERVICES` authorization checks in `AvailabilityService.stageAvailabilityDrafts(...)` for phasing out and reactivating products.
- [x] Write RBAC and persistence tests in `AvailabilityControllerMockMvcTests`.

---

### Story 3.3: Temporal Sales Window & Condition Builder Modal

- **GitHub Issue Title:** `[Availability] Temporal Sales Window & Condition Builder Modal`

- **Iteration:** <span class="it3-modified">`2` (Refined in `3`)</span>

- **Story Points:** `3`

- **Story Description:** As an authenticated operator, I want a dedicated modal to define and attach temporal availability conditions (such as <span class="it2-modified">recurring weekly day/time schedules or promotional date ranges</span>) to specific ticket products <span class="it3-added">and preview active availability by calendar date</span>, so that automated calendar rules and recurring sales windows are properly enforced.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* An operator is on the availability matrix with an active tenant, terminal, <span class="it3-added">and Effective Date (`pricingDate`)</span> selected.
  - *Trigger:* The operator clicks the "Configure" gear button (`btn-configure-rule`) on a ticket product row <span class="it3-added">or changes the Effective Date selector</span>.

- **Actions / Postconditions:**
  - *Action:* The user selects a condition type (<span class="it2-modified">`RECURRING_WEEKLY` with day-of-week checkboxes and start/end times, or `TEMPORARY_PROMO` with start/end calendar dates</span>) and clicks **Apply Temporal Rule to Staging**.
  - *Postcondition:* The condition is staged in `stagedAvailabilityDrafts`, updates the row's constraint badge immediately, persists to `temporal_conditions` upon clicking **Save Availability Drafts**, <span class="it3-added">and evaluates active vs. `Closed on Selected Date` status against the chosen `pricingDate`</span>.

#### Acceptance Criteria

1. <span class="it2-modified">A dedicated modal interface (`#conditionBuilderModal`) allows configuration of recurring weekly windows (days of week + `LocalTime` start/end range) and temporary promotional windows (`LocalDate` start/end range, rejecting end dates earlier than start dates).</span>
2. Day-of-week filtering (`1 = Mon` through `7 = Sun`) isolates weekday commuter products from weekend schedules and evaluates active status via `TemporalCondition.isActiveAt(LocalDateTime)` <span class="it3-added">and date-level preview evaluation against `pricingDate`</span>.
3. <span class="it3-added">An Effective Date selector (`#pricingDateInput`) synced with `TenantContext.selectedDate` evaluates all product temporal rules for the chosen date, flagging inactive offerings as `Closed on Selected Date` (`OUTSIDE_WINDOW`) and sorting active offerings to the top.</span>
4. <span class="it2-added">Saved temporal conditions eagerly load (`FetchType.EAGER`) and render human-readable constraint summaries on the availability table across page refreshes.</span>

#### Test Scenarios

- **Manual (Success):** Open the condition modal for `ADULT_ONEWAY`, select `Recurring Weekly`, check Mon–Fri (`1–5`), set `06:00` to `22:00`, apply, and save. <span class="it3-added">Set the Effective Date to a Thursday to confirm `ADULT_ONEWAY` is active, then switch to a Saturday and verify it displays `Closed on Selected Date` and sorts below active offerings.</span>
- **Manual (Failure / Edge Case):** <span class="it2-modified">Switch the condition radio button to `Temporary Promo` and verify day-of-week checkboxes hide while calendar date pickers appear cleanly.</span>
- **Automated (Unit / Slice / Integration):** <span class="it3-modified">`AvailabilityControllerMockMvcTests` verifying `POST /availability/api/stage` with a `RECURRING_WEEKLY` payload (`daysOfWeek = [1, 2, 3, 4, 5]`) renders the saved constraint summary on a weekday (`2026-11-26`) and displays `"Closed on Selected Date"` on a weekend (`2026-11-28`).</span>

#### Actionable Sub-tasks

- [x] Build Bootstrap condition builder modal (`group-edit-modal.html`) in Thymeleaf template.
- [x] Implement `RECURRING_WEEKLY` (day checkboxes + time range) and `TEMPORARY_PROMO` (date range) dynamic form inputs in `availability.js`.
- [x] Persist `TemporalCondition` via `@OneToOne(cascade = CascadeType.ALL)` on `AvailabilityRule` and display active condition badges on the availability grid.
- [x] <span class="it3-added">Add Effective Date (`pricingDate`) selector synced with `TenantContext`, date-aware rule evaluation, and active-first sorting.</span>
- [x] Write `AvailabilityControllerMockMvcTests` verifying temporal rule persistence, <span class="it3-added">weekday vs. weekend date filtering,</span> and reload hydration.

---

### Story 3.4: Backend REST API Integration for Availability & When-Conditions

- **GitHub Issue Title:** `[Availability] Backend REST API Integration for Availability & When-Conditions`

- **Iteration:** <span class="it3-added">`3`</span>

- **Story Points:** `3`

- **Story Description:** As an authenticated operator, I want local availability toggles and temporal sales rules to synchronize with Caracal's backend via REST API endpoints, so that live ticket vending machines enforce the configured sales restrictions and remote rate assignments.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* Availability edits or temporal conditions are persisted locally in PostgreSQL (`pending_publish = true`).
  - *Trigger:* An operator loads live availability from Caracal or a `CLIENT_SERVICES` administrator publishes reviewed configurations in Epic 5.

- **Actions / Postconditions:**
  - *Action:* The Spring Boot backend queries live Caracal catalog/simulation endpoints (`site-list`, `product-list`, `rate-table-get`, `price-simulate`) during hydration and dispatches validated rate-assignment updates to `/functions/rate-assignment-update` (plus `when-condition-create` support in `CaracalApiClient`) during catalog publication.
  - *Postcondition:* Caracal updates remote rate assignments (`VALUE` / `NOT_SOLD`) with the operator's `X-Actor` header recorded and clears `pending_publish` flags in PostgreSQL upon confirmed publication.

#### Acceptance Criteria

1. <span class="it3-added">`HttpCaracalApiClient` packages availability updates into `POST /functions/rate-assignment-update` (`VALUE` vs. `NOT_SOLD`) and supports temporal rule creation via `POST /functions/when-condition-create`.</span>
2. <span class="it3-added">Live availability hydration inspects `rate-table-get` (`RT-<site>`) and `price-simulate` so terminal and route availability reflects real Caracal catalog state.</span>
3. <span class="it3-added">Authentication headers (`X-Actor: operator: <email>`) resolved via `ActorService` are attached automatically to all outgoing Caracal API requests.</span>
4. <span class="it3-added">If Caracal's backend is unreachable or returns an error (`4xx`/`5xx`), local rule state is retained in PostgreSQL and a non-blocking error banner is displayed.</span>

#### Test Scenarios

- **Manual (Success):** Toggle a ticket's availability at `MIDTOWN`, save drafts, and publish via `/publishing/review` (`CLIENT_SERVICES`). Verify `/functions/rate-table-get` reflects the updated `VALUE` or `NOT_SOLD` assignment status.
- **Manual (Failure / Edge Case):** Stop the local Caracal Docker container and load `/availability` or attempt publication. Verify a clear connectivity error banner displays without losing staged PostgreSQL rules.
- **Automated (Unit / Slice / Integration):** <span class="it3-added">`HttpCaracalApiClientTests` and `AvailabilityControllerMockMvcTests` verifying JSON request serialization, `X-Actor` header propagation, and graceful `CaracalUnavailableException` error banner rendering.</span>

#### Actionable Sub-tasks

- [x] Implement `CaracalApiClient.updateRateAssignment()` and `createWhenCondition()` alongside live `site-list`, `product-list`, `rate-table-get`, and `price-simulate` hydration.
- [x] Propagate `X-Actor` header via `ActorService` interceptor and record `updatedBy` on `AvailabilityRule`.
- [x] Coordinate batch validation, Caracal mutation, post-write verification, and `pending_publish` commit with Epic 5 publishing (`AvailabilityPublicationService`).
- [x] Write HTTP client and controller integration tests covering Caracal API success and outage paths.

---

### Story 3.5: Automated Unit & Integration Testing for Epic 3

- **GitHub Issue Title:** `[Availability] Automated Unit & Integration Testing for Epic 3`

- **Iteration:** <span class="it3-added">`3`</span>

- **Story Points:** `2`

- **Story Description:** As a developer, I want expanded automated unit and integration tests covering temporal date evaluators, route filtering, RBAC guardrails, and Caracal API payload serialization, so that regressions are prevented before merging code into main releases.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* Caracal REST client integration and Epic 3 business rules are implemented.
  - *Trigger:* A developer runs local test suites (`./mvnw test`) or triggers GitHub Actions CI.

- **Actions / Postconditions:**
  - *Action:* JUnit, MockMvc, and HTTP mock server tests execute across availability and Caracal client components.
  - *Postcondition:* All tests pass, verifying temporal condition evaluations, route connectivity filtering, RBAC enforcement, and external Caracal API payload serialization.

#### Acceptance Criteria

1. <span class="it3-added">Integration tests in `AvailabilityControllerMockMvcTests` verify canonical product rendering, disconnected destination filtering (`#destSelect`), weekday vs. weekend `TemporalCondition` evaluation, CSRF rejection, Caracal outage banners, and `CLIENT_SERVICES` vs. `OPERATOR` phase-out RBAC.</span>
2. <span class="it3-added">HTTP client tests in `HttpCaracalApiClientTests` verify `rate-assignment-update`, `when-condition-create`, `rate-table-get`, and `X-Actor` header serialization.</span>
3. <span class="it3-added">Full Maven CI test suite executes cleanly with 0 failures and 0 errors.</span>

#### Test Scenarios

- **Manual (Success):** Run `./mvnw test` locally; verify all Epic 3 unit and MockMvc integration tests execute with 0 failures and 0 errors.
- **Manual (Failure / Edge Case):** Introduce a failing assertion in `AvailabilityControllerMockMvcTests`; run Maven tests and verify the Surefire report flags the exact failure.
- **Automated (Unit / Slice / Integration):** <span class="it3-added">GitHub Actions CI pipeline executes `./mvnw test` on every pull request into `main`.</span>

#### Actionable Sub-tasks

- [x] Expand `AvailabilityControllerMockMvcTests` for weekday/weekend `pricingDate` evaluation, `#destSelect` disconnected route filtering, Caracal outage handling, and `CLIENT_SERVICES` phase-out RBAC.
- [x] Verify Caracal `rate-assignment-update` and `when-condition-create` request serialization and `X-Actor` header propagation in `HttpCaracalApiClientTests`.

---

### Story 3.6: Documentation for Availability & Temporal Rules Management

- **GitHub Issue Title:** `[Availability] Documentation for Availability & Temporal Rules Management`

- **Iteration:** <span class="it3-added">`3`</span>

- **Story Points:** `1`

- **Story Description:** As an authenticated operator or developer, I want clear internal documentation detailing how to configure ticket availability toggles, date previews, temporal sales windows, and phase-outs, so that team members and future maintainers understand the workflow and API mappings.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* Epic 3 features are implemented and verified.
  - *Trigger:* A developer, marker, or transit operator reviews repository documentation.

- **Actions / Postconditions:**
  - *Action:* Developer updates the Iteration 3 requirements specification and operational workflow guide.
  - *Postcondition:* Complete documentation outlines employee UI workflows, date-aware evaluation rules, RBAC guardrails, and Caracal API mappings.

#### Acceptance Criteria

1. <span class="it3-added">Documentation explains how operators and `CLIENT_SERVICES` admins interact with terminal/route availability toggles, Effective Date previews, temporal condition modals, and permanent phase-outs.</span>
2. <span class="it3-added">Caracal API endpoints (`site-list`, `product-list`, `rate-table-get`, `price-simulate`, `rate-assignment-update`, and `when-condition-create`) and PostgreSQL staging states (`pending_publish`, `phased_out`) are documented.</span>
3. <span class="it3-added">Instructions for running Epic 3 automated tests and verifying behavior in local Docker vs. Render environments are clearly outlined.</span>

#### Test Scenarios

- **Manual (Success):** Follow the operational workflow in the Iteration 3 specification against `/availability` on `NYW_SANDBOX`; verify all documented UI controls, badges, and API behaviors match the running application.
- **Manual (Failure / Edge Case):** Verify that Pandoc PDF compilation (`./docs/templates/build-pdf.sh`) renders all Iteration 3 color-coded spans and sections cleanly without broken links.
- **Automated (Unit / Slice / Integration):** <span class="it3-added">Markdown formatting, CSS classes (`it3-added`, `it3-modified`), and PDF build verified on `docs/iteration3`.</span>

#### Actionable Sub-tasks

- [x] Document Iteration 3 Epic 3 user stories, acceptance criteria, and operational workflow walkthrough in `docs/requirements/`.
- [x] Document Caracal API integration mappings, RBAC guardrails, and post-Iteration 3 roadmap items in `06-future-roadmap.md`.
- [x] Verify test execution steps and Iteration 3 PDF compilation (`build-pdf.sh`).