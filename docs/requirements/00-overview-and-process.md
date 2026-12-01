# NYW Fare Configuration & Management System

## Requirements and Specification Document

**Date:** 11/30/2026 | **Version:** v3.0 — Iteration 3

## Table of Contents

- [Preface & Version History](#preface-version-history)
- [Introduction & Project Abstract](#introduction-project-abstract)
- [System Architecture & Caracal REST API Integration](#system-architecture-caracal-rest-api-integration)
- [Team Process, Retrospective & Velocity](#team-process-retrospective-velocity)
- [Epic 1: Authentication and Access Control](#epic-1-authentication-and-access-control)
- [Epic 2: Interactive Origin-Destination Rate Grid & Fare Management](#epic-2-interactive-origin-destination-rate-grid-fare-management)
- [Epic 3: Ticket Availability and Product Lifecycle Management](#epic-3-ticket-availability-and-product-lifecycle-management)
- [Epic 4: Pre-Purchase Service Alerts](#epic-4-pre-purchase-service-alerts)
- [Epic 5: Configuration Review, Validation, and Publishing](#epic-5-configuration-review-validation-and-publishing)
- [Future Enhancements, Scope Decisions & Known Limitations](#future-enhancements-scope-decisions-known-limitations)

---

### Change-Tracking Legend (Iterations 2 & 3)

To clearly indicate modifications across project iterations for markers and stakeholders, all text and structural updates in this document follow this color-coding convention:

- <span class="it3-added">**Emerald Green Text / Border:**</span> Brand-new features, architectural sections, or user stories promoted or added specifically for **Iteration 3**.
- <span class="it3-modified">**Purple Highlight:**</span> Existing Iteration 1 or Iteration 2 stories, criteria, or scope notes modified or refined during **Iteration 3**.
- <span class="it2-added">**Blue Text / Border:**</span> Features, sections, or user stories added in **Iteration 2**.
- <span class="it2-modified">**Amber Highlight:**</span> Modifications or scope adjustments made during **Iteration 2**.
- <span class="it2-removed">~~Red Strikethrough:~~</span> Deprecated or explicitly removed features (such as Google SSO, the TVM Kiosk canvas mockup, and out-of-scope bulk percentage or station reassignment UIs) per client feedback.

---

## Preface & Version History

### Expected Readership

This document is prepared for CMPT 276 course instructors, teaching assistants, project markers, and system stakeholders. It defines the finalized software requirements, system architecture, REST API integrations, user stories, verification tests, and agile development process for the NYW Fare Configuration & Management System.

### Version History & Rationale

- **v1.0 (Iteration 1):** Initial baseline proposal and foundational implementation. Established user authentication, role-based access control (`OPERATOR` and `CLIENT_SERVICES`), PostgreSQL persistence, server-rendered UI templates, and initial static mockups.
- <span class="it2-added">**v2.0 (Iteration 2):** Introduced interactive Point-to-Point (O-D) and Zonal rate editing matrices, local PostgreSQL draft persistence, client-side currency input masking, real-time draft status counters, single-cell and global revert workflows, bilingual (EN/ES) service alert management, temporal sales window configuration, and local staging review diff interfaces.</span>
- <span class="it3-added">**v3.0 (Iteration 3):** Completes the end-to-end configuration lifecycle by connecting the service layer to live Caracal platform REST APIs, propagating authenticated `X-Actor` audit headers across outbound requests, enabling Zonal rate tier creation and live matrix hydration, synchronizing availability and temporal rules with Caracal endpoints, expanding multi-day and holiday service alert schedules, implementing baseline discrepancy validation, and enabling `CLIENT_SERVICES`-gated catalog publication and audit/publication history views.</span>

---

## Introduction & Project Abstract

The NYW Fare Configuration & Management System is a centralized administrative web application designed to replace error-prone, manual JSON file manipulation with a robust, structured interface. It empowers transit operators and administrators to manage complex fare grids, schedule availability rules, and pre-purchase service alerts across multi-tenant environments (such as NY Waterway and Metra). The system interfaces directly with the underlying Caracal platform REST API while maintaining local PostgreSQL staging workflows to validate and audit changes before publishing to live Ticket Vending Machines (TVMs).

### Customer

- **Primary Stakeholder:** Eldon Wong (Project Client / Stakeholder).
- **Operational Goals:** Eliminate manual JSON syntax errors, streamline rate updates across both Origin-Destination and Zonal terminal topologies, provide immediate visual feedback on staged changes, validate configurations against baseline discrepancies, and enforce role-based audit trails before platform publication.

### Competitive Landscape

Traditional transit configuration relies on raw spreadsheet editing and direct JSON file commits via Git repositories, which lack built-in validation constraints, role-based guardrails, or live platform diff auditing. Our system introduces a dedicated administrative dashboard featuring strict two-decimal currency sanitization, multi-role access control (`OPERATOR` vs. `CLIENT_SERVICES`), visual draft highlighting, automated discrepancy validation, and direct Caracal REST API publication with actor attribution.

---

::: {.it3-added}

## System Architecture & Caracal REST API Integration

To fulfill the Iteration 3 external web API requirement without exposing browser clients to CORS restrictions or raw platform schemas, the application follows a layered Backend-for-Frontend (BFF) architecture. All communication with Caracal's Go backend is encapsulated within a dedicated server-side integration layer decoupled from the presentation and persistence tiers.

### Core Integration Capabilities

- **Centralized REST Integration Boundary:** Encapsulates outbound HTTP `GET` and `POST` requests to Caracal's `/functions/...` endpoints (`tenant-list`, `tenant-get`, `site-list`, `product-list`, `rate-table-list`, `rate-table-get`, `price-simulate`, `availability-simulate`, `od-matrix-set`, `rate-assignment-update`, `when-condition-create`, `catalog-publish`, `publication-list`, and `audit-log-get`) behind a clean domain interface.
- **Authenticated Actor Attribution (`X-Actor`):** An outbound HTTP interceptor resolves the signed-in operator's email from the server-side security context and attaches the `X-Actor: operator:<email>` header on platform requests, guaranteeing end-to-end accountability in Caracal's audit logs.
- **Multi-Tenant Topology Switching:** A session-scoped tenant context dynamically switches the presentation and service layers between Origin-Destination (`OD` mode for NY Waterway) and Zonal (`ZONAL` mode for Metra) grid structures across views.
- **Resilient Timeout & Error Handling:** Outbound HTTP requests enforce strict 3–5 second connect and read timeouts and translate network failures or unexpected `4xx`/`5xx` responses into typed runtime exceptions so controllers render clear status banners without losing staged local drafts.
- - **Caracal Operator Registration:** An operator or administrator must be registered with the Caracal API through `POST /functions/operator-create` before performing configuration mutations or publishing changes to the Caracal platform. The registered operator's email must match the authenticated application user's email, which is forwarded through the `X-Actor` header. Without this registration, mutation and publication requests may fail with `403 Forbidden`, even if the user has administrator permissions within the application. This registration is required in each Caracal API environment where the operator does not already exist.

### API Limitations Discovered & Architectural Decisions

During Iteration 3 integration and client review discussions, the team identified several platform constraints in Caracal's API surface and made targeted architectural decisions to accommodate them cleanly:

1. **Absence of Bulk Matrix Read Endpoints:** Caracal's API does not provide a single bulk read endpoint to retrieve an entire O-D or Zonal fare grid at once. To hydrate a grid view, the integration layer inspects rate-table metadata and fans out cell-level `price-simulate` requests, returning normalized domain fare objects to the service layer.
2. **Absence of Dimension & Station-to-Zone Read Endpoints:** While Caracal exposes write endpoints for binding stations to zones (`site-dimension-bind`) and updating zonal matrices (`od-matrix-set`), it does not expose read endpoints for querying pricing dimension values, zone definitions, or existing station-to-zone mappings. Rather than hardcoding fragile zone assumptions across the application, the integration layer encapsulates a swappable metadata adapter backed by `metra.json`. This isolates the workaround in one place so Caracal engineers can replace it with a live API call once dimension read endpoints are added.
3. **Time-Gated Simulation (`at` Parameter) & Business `4xx` Responses:** Caracal's `price-simulate` endpoint evaluates fares against a specific timestamp (`at`) and returns HTTP `4xx` responses for normal business rules, such as unpriced routes (`NA`), disabled products (`NOT_SOLD`), or active temporal windows. To ensure time-gated fares remain inspectable and editable regardless of the current day of the week, we added a date selector across both O-D and Zonal grids and configured the integration layer to parse expected simulation `4xx` reasons into valid cell states rather than treating them as server errors.

:::

---

## Team Process, Retrospective & Velocity

### Iteration 1 & Iteration 2 Retrospectives

1. **Vertical Slicing Across Layers:** Following Iteration 1, the team adopted strict vertical slicing across all five members so presentation templates, client-side scripts, controller endpoints, domain services, and automated tests were delivered concurrently rather than near deadlines.
2. **Branching, Pull Requests & CI:** All development strictly uses dedicated feature and documentation branches (`feature/epicX-...`, `docs/...`) with mandatory Pull Requests, automated CI pipelines for unit/integration tests and PDF documentation builds, and peer code reviews prior to merging into `main`.

::: {.it2-added}

### Iteration 2 & Iteration 3 Velocity Progress

Throughout the development lifecycle, the team tracked story points in GitHub Projects strictly for completed, tested, and merged user stories:

| Iteration | Completed Stories | Completed Story Points | Sprint Velocity (Pts / Week) | Per-Member Velocity (Pts / Member / Week) |
| :--- | :--- | :---: | :---: | :---: |
| **Iteration 1** *(Oct 19 – Nov 2)* | Stories `1.1–1.13`, `2.1` *(14 stories)* | **32 pts** | **16.0 pts/wk** | **1.60 pts/member/wk** |
| **Iteration 2** *(Nov 3 – Nov 16)* | Stories `1.15–1.17`, `2.2`, `2.6a`, `2.6b`, `3.1`, `3.3`, `4.1–4.3`, `4.5`*, `5.1` *(13 stories)* | **33 pts** *(31 pts fully closed + 2 pts in 4.5)* | **16.5 pts/wk** | **1.65 pts/member/wk** |
| <span class="it3-added">**Iteration 3** *(Nov 17 – Nov 30)*</span> | <span class="it3-added">Stories `1.15` *(API)*, `2.1` *(live)*, `2.3a–b`, `2.4a`, `2.6b` *(API)*, `3.2`, `3.4–3.6`, `4.4`, `5.2–5.4` *(14 stories)*</span> | <span class="it3-added">**36 pts**</span> | <span class="it3-added">**18.0 pts/wk**</span> | <span class="it3-added">**1.80 pts/member/wk**</span> |

:::

::: {.it3-added}

### Iteration 3 Velocity & Retrospective Discussion

- **Velocity Growth Across Sprints:** Sprint velocity increased steadily from **16.0 pts/week** in Iteration 1 to **16.5 pts/week** in Iteration 2, reaching **18.0 pts/week (1.80 pts/member/week)** in Iteration 3. Having established reusable Spring Boot service patterns, client-side draft state management, and automated unit and HTTP-stubbing test harnesses in earlier sprints enabled the team to deliver full REST API integrations alongside the 20 deferred story points rolled over from Iteration 2.
- **Client-Driven Scope Alignment:**
  - **Completed Roll-Over & New API Scope (36 pts):** Delivered Zonal tier management and new rate tier creation (`2.3a`, `2.3b`, `2.4a`), live Caracal matrix hydration and batch dispatch (`2.1`, `2.6b`), permanent product phase-outs (`3.2`), availability and temporal rule API synchronization (`3.4–3.6`), multi-day and holiday service alert schedules (`4.4`), and baseline discrepancy validation, catalog publication, and audit/publication history logs (`5.2–5.4`).
  - **Pruned / Deferred Per Client Guidance:** During client review discussions, Eldon confirmed that percentage-based bulk rate adjustments (`2.4b`) and a station-to-zone reassignment UI (`2.5`) are unnecessary for day-to-day operations (as agencies adjust rates in fixed increments and manage station topology outside the grid). These items were formally scoped out of Iteration 3 and documented in the **Future Enhancements & Known Limitations** section so the requirements specification matches the delivered codebase 100%.

:::

### Work Distribution

- **Harendeep Singh:** Epic 1 Lead & Epic 4 Backend (Authenticated operator identity tracking and `X-Actor` header resolution in the security and HTTP interceptor layers, user search and account deletion, RBAC enforcement, and service alert persistence and multi-day/holiday validation in the service and persistence layers).
- **Oliver Tadaniewicz:** Epic 2 Lead & DevOps (Interactive O-D and Zonal Rate Grids in the presentation layer, color-coded rate tier chips, Zonal tier editor and new rate tier creation modal, REST integration layer for live fare hydration and matrix dispatch, Zonal metadata adapter, currency formatting, CI/CD automation, cloud deployment, and requirements/handoff documentation).
- **Athan Liu:** Epic 3 Lead (Terminal ticket availability toggles, permanent product phase-out lifecycle controls with, temporal sales window condition builder modal, REST integration layer synchronization for rate assignments and temporal conditions, automated unit/HTTP-stubbing tests, and operational documentation).
- **Tejas Dutt:** Epic 4 Frontend & Controller Lead (Bilingual service alert views, multi-route assignment, expanded multi-day/holiday and weekday/weekend alert schedule controllers and templates, draft/active/archive lifecycle views, and controller-layer automated tests).
- **Lakshya Joshi:** Epic 5 Lead (Configuration staging review diff interface in the presentation and controller layers, baseline discrepancy validation engine in the service layer, catalog publication, Audit Log and Publication History views backed by Caracal's history endpoints, and automated service/controller tests).

### Application Access

To facilitate rapid grading and testing without troubleshooting registration errors, pre-seeded test accounts for both `CLIENT_SERVICES` (Administrator) and `OPERATOR` roles are active on the production deployment:

- **Web Application URL:** `https://nyw-fare-config.onrender.com`
- **Git Repository:** `https://github.com/harpoonwithaz/nyw-fare-config`
- **Login Credentials:** Provided in the accompanying `info.txt` file included in the Canvas submission archive.

::: {.it3-added}

#### Caracal Platform API Access & Environment Notes

- **Private Local Container:** The upstream Caracal platform API runs as a **private, locally hosted Dockerized Go container** distributed through a private developer kit. It is **not a publicly hosted or publicly accessible REST API**, and only developers with access to the private local Docker environment can connect to it directly. Per client security guidelines, the Caracal server package and environment files are kept strictly separate from our public GitHub repository.
- **Behavior on Public Cloud vs. Local Environment:** Because the public Render deployment (`https://nyw-fare-config.onrender.com`) cannot reach a developer's local Docker container, all local database-backed features (login, role-based access control, user management, local draft staging, and bilingual service alerts) work directly on Render, while Caracal API calls fail fast within 3–5 seconds and display a clear connectivity banner without crashing. Full end-to-end live simulation, validation, and catalog publication workflows execute when the Spring Boot application is run alongside the local Caracal Docker stack.

:::

---
