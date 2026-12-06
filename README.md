# NY Waterway Fare Configuration Tool

**Course:** CMPT 276 — Introduction to Software Engineering, Simon Fraser University  
**Repository:** [github.com/harpoonwithaz/nyw-fare-config](https://github.com/harpoonwithaz/nyw-fare-config)  
**Authors:** [Athan L](https://github.com/wishadele), [Harendeep S](https://github.com/harendeep29-eng), [Lakshya J](https://github.com/lakshyajoshipersonal-bit), [Oliver T](https://github.com/harpoonwithaz/), [Tejas D](https://github.com/tejas6433)  

## Abstract

The **NY Waterway Fare Configuration Tool** is an administrative web application built to replace the fragile, spreadsheet-and-email workflow used by Caracal Technologies and New York Waterway (NYW) to configure physical Ticket Vending Machines (TVMs) across commuter ferry terminals.

Built with **Java 25**, **Spring Boot 4.1.1**, **Thymeleaf**, and **PostgreSQL**, the application serves as a Backend-for-Frontend (BFF) and staging workspace for transit operations staff. Authorized users can edit Origin-Destination (O-D) and Zonal fare matrices, configure ticket availability and time-gated sales windows, author bilingual passenger service alerts, validate pending changes against reference datasets, and publish vetted catalog releases directly to Caracal's multi-tenant platform API.

## Core Problem & How We Solve It

### Background

Caracal Technologies manufactures and operates TVMs for municipal and mass-transit clients, including New York Waterway (NYW), which operates commuter ferry routes across multiple terminals with route-based pricing and schedule-dependent ticket offerings.

### Current Workflow & Existing Systems

Previously, NYW operations staff compiled fare adjustments, availability changes, and schedule updates in multi-tab Excel spreadsheets and emailed them to Caracal engineers for manual translation into deeply nested JSON files. That workflow lacked transactional staging, automated validation, or live synchronization with TVM catalog endpoints. Meanwhile, off-the-shelf commercial fare suites are rigid, costly, and incompatible with Caracal's multi-tenant dimensional pricing model.

### What Problem We Solve

- **Eliminates Manual JSON Translation:** Replaces spreadsheet handoffs with an interactive rate grid and automated catalog publishing pipeline.
- **Adds Safe Multi-Day Staging:** Persists uncommitted rate and availability edits in a local PostgreSQL staging buffer so teams can review changes before publishing to the live sandbox catalog.
- **Enforces Input & Business Validation:** Prevents negative prices, invalid decimal precision, and catalog discrepancies before changes reach TVM endpoints.
- **Bridges Platform Schema Gaps:** Introduces local persistence for bilingual (`en-US` / `es-US`) pre-purchase service alerts and route operating schedules not natively stored by Caracal's API.

### Target Audience

- **Caracal Client Services (`CLIENT_SERVICES`):** Administrative staff responsible for managing tenant configurations, user accounts, discrepancy validation, and final catalog publication.
- **Transit Operators & Dispatchers (`OPERATOR`):** Operations personnel who stage fare adjustments, manage product availability windows, and publish pre-purchase route alerts.

## Project Scope & 5 Core Epics

The application is structured as a unified enterprise operational tool organized into five end-to-end architectural epics, with each team member owning a full vertical slice across UI templates, validation, persistence, and API integration.

### Epic 1: Operator Authentication & Role-Based Access Control

**Lead:** *Harendeep S*

Provides secure, session-backed authentication and role-based access control (RBAC) tailored to transit operations:

- **Database-Backed Login & Sessions:** Authenticates staff via email or username with BCrypt-hashed passwords stored in PostgreSQL and managed via Spring Security and JDBC-backed HTTP sessions.
- **Role-Based Permissions:** Enforces strict separation between standard `OPERATOR` users (staging edits, availability, and alerts) and `CLIENT_SERVICES` administrators (user provisioning, alert archiving, and catalog publishing).
- **Platform Audit Attribution:** Maps each signed-in user's email directly to Caracal's `X-Actor: operator:<email>` HTTP header on outbound API requests so every platform mutation is traceable.

### Epic 2: Interactive Fare Grid & Multi-Tenant Rate Management

**Lead:** *Oliver T*

Replaces manual spreadsheet editing with an interactive pricing matrix supporting both **Origin-Destination (O-D)** (e.g., `NYW_SANDBOX`) and **Zonal** (e.g., `METRA`) transit networks:

- **Live Matrix Hydration & Date Simulation:** Dynamically renders destination/product fares for a selected terminal or zone, distinguishing active prices from `NOT_SOLD` and `N/A` states and supporting a Pricing Date filter to preview weekday vs. weekend schedules.
- **Inline Editing & Visual Draft Staging:** Highlights modified cells in real time, supports single-cell or grid-wide reverts, and persists staged changes in PostgreSQL across page reloads and terminal switches.
- **Zonal Rate Tier & Station Mapping:** Provides Zonal tier management and station-to-zone mapping workflows for zone-based rail operators.
- **Two-Tier Validation & Diff Confirmation:** Validates currency inputs in the browser and on the server before summarizing old-vs-new price deltas in a confirmation modal.

### Epic 3: Ticket Availability and Product Lifecycle Management

**Lead:** *Athan L*

Gives operators granular control over where and when ticketing products are available for purchase across terminals:

- **Terminal & Product Sellability Toggles:** Enables operators to stage product availability changes across terminal rate tables, including permanent product phase-outs (such as discontinued senior fares).
- **Temporal Sales Windows:** Models recurring calendar rules and date/time restrictions (such as monthly pass purchase windows or weekday-only commuter tickets) synchronized with Caracal's scheduling rules upon publication.

### Epic 4: Bilingual Pre-Purchase Service Alerts & Route Schedules

**Lead:** *Tejas D*

Bridges a schema gap in Caracal's platform by adding local PostgreSQL persistence for passenger-facing notices and route operating hours:

- **Bilingual Alert Authoring (`en-US` / `es-US`):** Lets staff create, edit, and manage route-specific warning banners in English and Spanish with character-limit validation and custom action button labels.
- **Schedule-Aware Disruption Messaging:** Associates alerts with inactive route schedules (such as weekday-only routes queried on weekends) so passengers receive clear advance-purchase guidance before completing a transaction.

### Epic 5: Configuration Review, Validation, and Publishing

**Lead:** *Lakshya J*

Acts as a release gatekeeper to prevent unverified or inconsistent configurations from reaching physical TVMs:

- **Unified Staging Diff View:** Aggregates all pending fare and availability drafts in one review dashboard, comparing proposed changes against the live Caracal sandbox baseline.
- **Automated Baseline Discrepancy Validation:** Audits the sandbox configuration against the NYW reference fare dataset (`nyw-sheet-2026-09-25.json`) to surface missing, surplus, or mismatched prices before release.
- **Gated Catalog Publication & Audit History:** Restricts live catalog publishing to `CLIENT_SERVICES` administrators on `NYW_SANDBOX` and displays immutable publication releases alongside actor-attributed audit logs.

## Technical Architecture & REST API Integration

- **Backend & Web Layer:** Built on **Java 25** and **Spring Boot 4.1.1** (Spring MVC, Spring Data JPA, Spring Security, Spring Session JDBC) with server-rendered **Thymeleaf** templates, **Bootstrap 5**, and modular vanilla JavaScript.
- **Local PostgreSQL Persistence (Port `5433`):** Stores local staff credentials (`app_users`), HTTP sessions, uncommitted fare and availability drafts, and bilingual service alerts—kept isolated from Caracal's internal database on port `5432`.
- **Server-to-Server Caracal Integration (Port `8080`):** Communicates directly with Caracal's Dockerized Go API (`http://localhost:8080/functions/<noun>-<verb>`) using Spring's synchronous **`RestClient`** and Java 25 Virtual Threads for parallel matrix hydration. Because all platform requests execute server-side in the Spring Boot BFF layer, no browser CORS proxy is required.
- **Tenant Isolation:** Treats `NYW` as a read-only reference baseline, targets `NYW_SANDBOX` for staging and catalog publication, and supports multi-tenant Zonal previews (`METRA`) via externalized JSON metadata (`config/metra.json`).

## Quick Start & Local Setup

> **Full Setup & Verification Guide:** For complete step-by-step instructions, port allocations, database seeding commands, and end-to-end verification checklists (formatted for both developers and AI agents), see **[HANDOFF.md](HANDOFF.md)**.
