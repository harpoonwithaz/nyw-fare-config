## Future Enhancements, Scope Decisions & Known Limitations

::: {.it3-added}
In **Iteration 3 (v3.0)**, the team completed the core end-to-end fare configuration lifecycle, promoting the Iteration 2 backlog items for live Caracal REST API integration (`Stories 1.15`, `2.1`, `2.6b`, `3.4-3.6`, `5.2-5.4`), Zonal rate tier inspection and creation (`Stories 2.3a`, `2.3b`, `2.4a`), permanent product phase-outs (`Story 3.2`), and the full service alert workflow (`Stories 4.4`, `4.5`, `4.7-4.12`) into their respective Epic specification sections.

Because Iteration 3 concludes the initial project release, this section documents:

1. **Agile Scope Decisions:** Features refined, deferred, or removed based on client review discussions and sprint prioritization.
2. **Post-Iteration 3 Product Backlog:** Future enhancements recommended for subsequent development phases.
3. **Known Technical & Platform Limitations:** Architectural boundaries and environment constraints documented for system handoff.
:::

### 1. Iteration 3 Agile Scope Evolution & Completed Promotions

::: {.it3-added}
During Iteration 3, the team prioritized delivering a complete, end-to-end production workflow for Origin-Destination (`NYW_SANDBOX`) tenants, from live fare hydration and local staging through baseline discrepancy validation and `CLIENT_SERVICES` catalog publication, while scoping Zonal (`METRA`) capabilities cleanly around available platform endpoints and sprint capacity:

- <span class="it3-added">**Promoted & Delivered in Iteration 3 (Moved to Epics 1–5):**</span>
  - **Epic 1:** Authenticated operator identity propagation (`X-Actor` header) across outbound Caracal REST requests (`Story 1.15`).
  - **Epic 2:** Live matrix hydration via `price-simulate` with a pricing date (`at`) selector, live Zonal hydration (with backend `FARE_CLASS` support defaulting to `FULL`), deterministic rate-tier color indicators, symmetric rate tier inspection and new tier creation (`Stories 2.1`, `2.3a`, `2.3b`, `2.4a`), and batch matrix dispatch to `od-matrix-set` (`Story 2.6b`).
  - **Epic 3:** Permanent product phase-out lifecycle persistence with `CLIENT_SERVICES` guardrails (`Story 3.2`), live Caracal API synchronization for `rate-assignment-update` and `when-condition-create` (`Story 3.4`), expanded automated verification tests (`Story 3.5`), and operational availability documentation (`Story 3.6`).
  - **Epic 4:** Alert schedules by closed days, service hours, holidays and end date (`Story 4.4`), suggested button labels (`Story 4.5`), a tenant holiday calendar (`Story 4.7`), a 14-day "when will this show" preview (`Story 4.8`), archived alerts with copy as draft (`Story 4.9`), change review and version history (`Story 4.10`), a "showing now" view (`Story 4.11`), and routes, tickets and languages loaded live from Caracal (`Story 4.12`).
  - **Epic 5:** Baseline discrepancy validation against the NY Waterway reference dataset (`Story 5.2`), `CLIENT_SERVICES`-gated catalog publication via `catalog-publish` (`Story 5.3`), and read-only Audit Log and Publication History views (`Story 5.4`).
- <span class="it2-removed">~~**Removed from Scope per Client Feedback:**~~</span>
  - <span class="it2-removed">~~**Story 1.14 — Google OAuth2 SSO Login (`3 pts`):** Excluded to concentrate engineering capacity on core pricing, availability, validation, and publishing workflows.~~</span>
  - <span class="it2-removed">~~**Story 4.6 — Live TVM Kiosk Canvas Preview (`3 pts`):** Removed per client guidance in favor of clear bilingual message authoring, configurable button labels, and accurate schedule triggers.~~</span>

:::

### 2. Future Enhancements (Post-Iteration 3 Backlog)

::: {.it3-added}
#### Epic 1: Authentication & Enterprise Identity
- **Enterprise OAuth2 / SSO Integration:** Re-introduce third-party identity provider login (such as Google OAuth2) if transit agency operators require centralized single sign-on in production.
- **Granular Tenant-Scoped Permissions:** Extend the current two-role model (`OPERATOR` and `CLIENT_SERVICES`) to support tenant-specific operator assignments and read-only auditor accounts.

#### Epic 2: Zonal Rate Grid, Topology & Bulk Pricing Tooling

- **Frontend `FARE_CLASS` Selector (`FULL` / `REDUCED`) in Zonal Mode:** Support for `FARE_CLASS` filtering is already implemented in the backend service layer and works with Caracal's `price-simulate` endpoint for Zonal tenants, but it is not yet wired into the frontend UI (defaulting to `FULL`). Exposing a Fare Class selector dropdown in the Zonal toolbar and propagating the chosen class through the controller and draft staging flow will allow operators to view and edit `REDUCED` fares alongside `FULL` fares.
- **End-to-End Zonal Draft Staging & Live Caracal Publishing (`METRA`):** While Zonal mode supports live matrix hydration, visual rate-tier grouping, and rate tier creation/editing in the UI, full multi-session Zonal draft persistence and live Caracal publishing remain scoped as a proof of concept due to sprint time constraints and Caracal's two-dimensional `od-matrix-set` payload structure. Completing live Zonal write support (via `price-rule-set-supersede` or multi-dimensional matrix endpoints) is a high-priority Epic 2 follow-up.
- **Cross-Epic Availability Draft Overlay on the Fare Grid:** Currently, the Fare Grid overlays pending price drafts from PostgreSQL (`fare_drafts`) onto Caracal baseline rates, but does not overlay staged availability rule changes from Epic 3 (`availability_rules`). Integrating pending availability drafts into the Fare Grid hydration overlay will ensure that toggling a fare to `NOT_SOLD` in Availability Rules immediately reflects as a staged status in the Fare Grid prior to publication.
- **Condition-Aware Date Preview for Staged Time-Gated Drafts:** Enhance Zonal grid hydration so staged drafts for time-gated products (such as `WEEKEND`) retain an explicit schedule-window indicator when previewed on off-window pricing dates (such as weekdays), rather than masking the off-window `NOT_SOLD` badge with the staged draft price.
- **Interactive Station-to-Zone Topology Management (`Story 2.5` — Deferred):** Station-to-zone mappings are currently exposed in a read-only slide-out drawer backed by a swappable `config/metra.json` adapter. Once Caracal exposes dimensional read endpoints, this drawer can be upgraded to support interactive station reassignment (`POST /functions/site-dimension-bind`) and live topology persistence.
- **Bulk Percentage & Flat Fare Adjustment Engine (`Story 2.4b` — Deferred):** Per client feedback, staged tier editing and symmetric rate tier updates provide higher operational value than automated percentage-based bulk increases. An automated percentage (`+%`) and flat (`+$`) bulk adjustment engine with cent-rounding previews can be added in a future release to streamline annual network-wide tariff revisions.
- **Asymmetric Zone-Pair Pricing & Cell-Level Zonal Availability:** Zonal edits currently enforce directional symmetry ($A \leftrightarrow B$) and delegate `NOT_SOLD` availability toggles to Epic 3. Future iterations can support asymmetric directional overrides or cell-level availability flags if required by future Zonal tenants.

#### Epic 3: Advanced Ticket Availability & Device-Level Controls
- **Route-Specific & Temporal Condition Sandbox Catalog Publishing:** Extend sandbox catalog publication (`AvailabilityPublicationService`) beyond base terminal-wide (`ALL`) rate-assignment toggles to automatically dispatch `ORIGIN->DEST` route overrides, `TemporalCondition` schedules (`when-condition-create`), and permanent product phase-outs to Caracal.
- **Sales-Channel & Device-Level Availability Granularity:** Support per-channel availability overrides (differentiating `UNATTENDED` TVMs, mobile ticketing apps, and staffed ticket windows) rather than evaluating availability against a single default sales channel.
- **Cell-Level Zonal Availability Overrides:** Enable Zonal (`METRA`) operators to toggle `NOT_SOLD` availability per `(ORIGIN_ZONE, DEST_ZONE)` pair in addition to station-level availability rules.

#### Epic 4: Extended Service Alert Workflows & Multi-Locale Expansion
- **Per-Terminal Time Zones:** Alert schedules are checked in New York time for every tenant. Reading each terminal's time zone from Caracal's site data would make schedules correct for tenants elsewhere, such as Metra in Chicago.
- **Only Routes Caracal Serves:** The alert form lists every origin and destination pair from `site-list`, including pairs with no service. Filtering to served routes, using the rate-table lookup Epic 2 already does for the fare grid, would keep the route list short and accurate.
- **Sending Active Alerts to Ticket Machines:** Alerts are stored and managed in our database, but Caracal has no endpoint for pushing them to TVMs. If Caracal adds one, active alerts could be published alongside the fare catalog in Epic 5.
- **Client-Confirmed Limits:** The 200 character message limit, the 20 character button limit and the default service hours are our best estimates. These should be confirmed against the real TVM screen with the client.
- **Automatic Archiving of Ended Alerts:** An alert past its end date stops showing and is marked Ended on the list, but stays Active until someone archives it. A daily job could archive ended alerts so the Active tab stays clean.

#### Epic 5: Multi-Tenant Reference Baselines & Cross-Epic Guardrails

- Extend publication support to zonal fare configurations and additional tenant environments.
- Support route-specific availability changes, temporal conditions, and product phase-outs.
- Improve publication feedback by explicitly identifying skipped drafts and explaining why they could not be published.
- Support missing remote rate assignments where permitted by the Caracal API.
- Improve handling of time-gated fare drafts, including legacy drafts and changes across different pricing dates.
- Add dedicated regression tests for time-gated fare publication.
- Improve recovery and reconciliation following partial publication failures.
- Enhance configuration history with detailed change comparisons and filtering.
- Improve discrepancy resolution workflows by connecting validation results with relevant configuration editing pages.

### 3. Known Technical & Platform Limitations

::: {.it3-added}
The following architectural boundaries and environment constraints were identified during Iteration 3 integration and are documented for ongoing system maintenance:

1. **No Bulk Matrix Read Endpoint in Caracal:** Caracal does not expose an endpoint to retrieve an entire O-D or Zonal price matrix in a single call. Hydrating a grid requires inspecting rate-table metadata and fanning out cell-level `POST /functions/price-simulate` requests, which executes sequentially per terminal load. Parallelizing simulation calls in the service layer using multi-threading will significantly reduce load times on large networks.
2. **Absence of Dimensional Read Endpoints (`config/metra.json` Dependency):** Caracal provides write endpoints for binding stations to zones (`site-dimension-bind`) but lacks read endpoints for querying pricing dimensions, zone definitions, or current station-to-zone assignments. Zonal metadata is therefore loaded through a swappable adapter in the REST integration layer backed by a local `config/metra.json` file; replacing this adapter with a live API call requires no changes to upper layers once Caracal adds dimensional query endpoints.
3. **Unwired Frontend `FARE_CLASS` Selector & Two-Dimensional Zonal Publishing Limit:** While `FARE_CLASS` (`FULL` vs. `REDUCED`) is implemented in the backend service layer and works with Caracal's `price-simulate` endpoint for Zonal tenants, it is not wired into the frontend UI and no selector dropdown is exposed on the grid page—causing Zonal grid hydration to default to `FARE_CLASS = FULL`. Additionally, Caracal's `od-matrix-set` endpoint accepts only two dimension keys (`ORIGIN_ZONE × DEST_ZONE`), so `FARE_CLASS` is omitted from publish payloads.
4. **Fare Grid Does Not Overlay Staged PostgreSQL Availability Drafts:** When hydrating `/fares`, the service layer overlays uncommitted price drafts from PostgreSQL (`fare_drafts`) onto the Caracal API baseline, but does not query or overlay staged availability modifications stored in PostgreSQL (`availability_rules`). Consequently, if an operator changes a product's availability rule to `NOT_SOLD` and stages it in Epic 3, the corresponding cell in the Fare Grid continues displaying the baseline availability from the Caracal API (overlaid only with any pending fare price drafts) until published.
5. **Zonal Draft Overlay Precedence Across Pricing Dates (`price-simulate` vs. `od-matrix-set`):** Caracal's `price-simulate` endpoint requires a specific pricing timestamp (`at`) and enforces `WhenCondition` schedule gates on read, whereas `od-matrix-set` writes date-independent `PriceRuleSet` entries and accepts no date parameter. Because pending PostgreSQL drafts (`fare_drafts`) are overlaid onto the Zonal grid by `(tenant, originZone, destZone, product)` regardless of the selected preview date, staging a fare draft for a time-gated product (such as `WEEKEND`) on an active date and then switching the pricing date selector to an off-window date (such as a weekday) still displays the overlaid PostgreSQL draft price instead of a `NOT_SOLD` badge.
6. **Timestamp-Dependent Fare Simulation (`at` Parameter):** Because `price-simulate` evaluates `WhenCondition` rules against a specific timestamp, time-gated products (such as weekend-only tickets or monthly passes sold between the 20th and 10th) return business `4xx` responses outside their active window. Operators must use the grid's date selector to preview and edit time-gated fares on off-days.
7. **Explicit Tenant-to-Grid-Mode Resolution:** Grid mode selection (`METRA` mapped to Zonal mode; all other tenants mapped to O-D mode) is currently resolved explicitly in the tenant service layer and should be migrated to metadata-driven configuration once Caracal exposes tenant grid-mode attributes.
8. **Private Local Caracal Container vs. Public Cloud Deployment:** The upstream Caracal Go server runs inside a private local Docker container rather than a publicly hosted endpoint. As a result, the public Render deployment supports all local PostgreSQL features (authentication, RBAC, user management, local draft staging, and bilingual service alerts) while displaying a non-blocking connectivity banner on live Caracal API calls; full live simulation and catalog publication require running the application alongside the local Caracal Docker environment.
9. **One Time Zone for Service Alert Schedules:** Alert schedules use `America/New_York` for every tenant because Caracal's site data does not yet give a time zone per terminal. A route that closes at 9:30 PM is checked against 9:30 PM New York time even for a tenant in another zone.

:::
