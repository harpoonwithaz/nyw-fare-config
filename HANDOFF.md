# Local Development & Verification Guide (`nyw-fare-config`)

> **Purpose:** Step-by-step instructions for setting up, running, and verifying `nyw-fare-config` locally against the Dockerized Caracal platform, including system architecture notes and known limitations.

---

## 1. System Overview & Local Architecture (Agent Context)

### Repository Naming Disambiguation (`nyw-fare-config` vs. `nyw-fare-config-project`)

Two directories with similar names are used side-by-side locally. Do not confuse them:

| Name | Artifact / Origin | Role in Local Stack |
| :--- | :--- | :--- |
| **`nyw-fare-config`** | **Our Application Repository** (cloned from GitHub) | **Spring Boot 4.1.1 / Java 25 MVC + BFF Web App** running on **`http://localhost:9876`**. Renders Thymeleaf UI views, manages local users/drafts/alerts in its own PostgreSQL DB (`5433`), and proxies API calls to Caracal. |
| **`nyw-fare-config-project`** | **Caracal Onboarding Kit** (extracted from `nyw-fare-config-project.zip`) | **Upstream Caracal Platform (`student-kit/` and `poc/`)** running on **`http://localhost:8080`**. Contains the Go API server, 6-container Docker Compose stack, Prisma schemas, and demo/reference JSON datasets. |

### Dual-Repository Layout

1. **`nyw-fare-config` (This Repository — Spring Boot MVC + BFF):**
   - Runs locally on **`http://localhost:9876`**.
   - Owns its **own separate PostgreSQL database** (`nyw_fare_config` on port `5433`) storing local staff accounts (`app_users`), HTTP sessions (`SPRING_SESSION`), staged fare/availability drafts (`fare_drafts`, `availability_rules`, `temporal_conditions`), and service alerts (`service_notices`, `tenant_holidays`, `route_schedules`).
2. **`nyw-fare-config-project` (Caracal `student-kit` / `poc` — Go API + 6-Container Docker Stack):**
   - Kept strictly outside this repository; never commit `nyw-fare-config-project` files or `.env` secrets into `nyw-fare-config`.
   - Runs a 6-container Docker Compose stack (`postgres`, `mariadb`, `redis`, `flipt`, `keycloak`, and the Go `server` API on **`http://localhost:8080`**).

### `docker-compose.yml` vs. `Dockerfile` in `nyw-fare-config`

- **`docker-compose.yml` (Local PostgreSQL Database):** Used for local development (`make nyw-fare-config-db`) to run a dedicated PostgreSQL 16 container (`nyw-fare-config-db`) on host port `5433` and auto-seed `app_users` via `docker/postgres/init/01-seed-users.sql`.
- **`Dockerfile` (Cloud Application Deployment):** Used to package the Spring Boot web application itself into a container image when hosting on Render.com. When running locally, Spring Boot executes directly on your host via `./run.sh` or `.\run.ps1` (`http://localhost:9876`) rather than through `Dockerfile`.

### `X-Actor` Header Flow & Operator Onboarding Constraint

- Outbound HTTP requests from `HttpCaracalApiClient` attach an `X-Actor` header via `CaracalActorInterceptor`:
  - **System discovery calls** (e.g., `GET /functions/tenant-list`) send `X-Actor: system`.
  - **Authenticated operator reads/writes** (e.g., `od-matrix-set`, `rate-assignment-update`, `catalog-publish`) resolve the signed-in user's email from Spring Security (`ActorService`) and send `X-Actor: operator:<email>`.
- **Manual Operator Onboarding Required (`POST /functions/operator-create`):** `nyw-fare-config` manages local users in `app_users` (`UserService`) and **does not** call Caracal's `POST /functions/operator-create` when provisioning accounts. Caracal rejects mutating `/functions/*` requests with `HTTP 403 Forbidden` (`{"error":"no operator for <email>"}`) unless that email is registered in Caracal's database. Every local user email used to publish changes must be manually onboarded once via `POST /functions/operator-create` (see Section 3.5).

### Agent Execution Instructions

- **Claude Code (Autonomous CLI Execution):**
  - Execute shell commands directly in the terminal (`nvm use`, `make up`, `curl`, `git clone`, `make nyw-fare-config-db`, `./run.sh`).
  - Remember that `nvm use` applies only to the current shell session; re-run `nvm use` if spawning a new subshell inside `nyw-fare-config-project`.
  - Validate every checkpoint's expected output before advancing to the next step.
- **Claude Desktop / Web (Operator-Assisted Execution):**
  - Present exact, copy-pasteable shell commands explicitly labeled with the target directory (`<nyw-fare-config-project>` vs. `<nyw-fare-config>`).
  - State the exact expected terminal/JSON output for each step and pause for operator confirmation at browser login or verification checkpoints.

---

## 2. Prerequisites & Local Port Allocation

### Required Tools & Platform Notes

| Tool | Required Version | Platform & Setup Notes |
| :--- | :--- | :--- |
| **Git** | Any recent version | Required to clone `nyw-fare-config` from GitHub. |
| **JDK** | **Java 25** | Required by `pom.xml` (`<java.version>25</java.version>`). Maven wrapper (`./mvnw` / `mvnw.cmd`) is bundled in `nyw-fare-config`. |
| **Node.js & `nvm`** | **`v20.19.4`** (`>= 20.19`) | Pinned in Caracal's `.nvmrc`. Older Node versions fail Prisma schema pushes with a parse error. |
| **Docker & Compose v2** | Current | Required for both Caracal (`make up`) and `nyw-fare-config`'s PostgreSQL container (`make nyw-fare-config-db`).<br>• **macOS & Windows:** Install and launch **Docker Desktop** (on Windows, enable the **WSL 2** backend). Wait for the Docker daemon to finish starting before running `make` commands.<br>• **Linux (Ubuntu / Pop!_OS / Fedora):** Install **Docker Engine** and the **`docker-compose-plugin`** (`docker compose version`), start the daemon (`sudo systemctl enable --now docker`), and ensure your user is in the `docker` group (`sudo usermod -aG docker $USER`). |
| **GNU `make`** | Any recent version | Runs Caracal targets (`make up`, `make student`, `make demo`, `make down`) and `nyw-fare-config` database targets (`make nyw-fare-config-db`). *(On Windows without `make`, run `docker compose up -d --wait` directly in PowerShell or WSL 2.)* |
| **PostgreSQL** | **PostgreSQL 16 (Docker)** | No native host OS PostgreSQL installation is required. `make nyw-fare-config-db` runs PostgreSQL 16 inside Docker (`nyw-fare-config-db`) mapped to host port **`5433`** so it does not collide with Caracal's Docker Postgres on `5432`. |

### Required Local Config Files (`nyw-fare-config`)

Before starting `nyw-fare-config`, copy these two JSON files from the extracted `nyw-fare-config-project` onboarding kit into `<nyw-fare-config>/config/` (defaults configured in `application.properties`):

- `config/metra.json` (copied from `<nyw-fare-config-project>/poc/demo/metra/metra.json`) — supplies Metra zones, fare classes, and initial station-to-zone bindings to `MetraJsonZonalMetadataProvider`.
- `config/nyw-sheet-2026-09-25.json` (copied from `<nyw-fare-config-project>/student-kit/data/nyw-sheet-2026-09-25.json`) — supplies the NY Waterway reference fare sheet for validation.

### Local Port Allocation Table (Zero Conflicts)

| Port | Service | Owner / Stack | Purpose |
| :--- | :--- | :--- | :--- |
| **`9876`** | Spring Boot (`Tomcat`) | `nyw-fare-config` (App Repo) | Main web UI and BFF server (`server.port=9876`) |
| **`5433`** | PostgreSQL (Docker: `nyw-fare-config-db`) | `nyw-fare-config` (App Repo) | Local app DB (`nyw_fare_config`: users, sessions, drafts, alerts) |
| **`8080`** | Go API Server | `nyw-fare-config-project` (`poc`) | Caracal REST endpoints (`/functions/*`, `/health`) |
| **`5432`** | PostgreSQL (Docker) | `nyw-fare-config-project` (`poc`) | Caracal authoritative system-of-record DB |
| **`3306`** | MariaDB (Docker) | `nyw-fare-config-project` (`poc`) | Caracal compiled catalog / document store |
| **`6379`** | Redis (Docker) | `nyw-fare-config-project` (`poc`) | Caracal device-facing read cache |
| **`8081`** | Flipt (Docker) | `nyw-fare-config-project` (`poc`) | Caracal operational feature flags |
| **`8082`** | Keycloak (Docker) | `nyw-fare-config-project` (`poc`) | Caracal identity provider stand-in |
| **`8200`** | OpenBao (Docker) | `nyw-fare-config-project` (`poc`) | Caracal dev secrets manager |

---

## 3. Step 1 — Boot & Seed the Local Caracal Docker Platform (`nyw-fare-config-project`)

Execute all commands in this section from the **`student-kit` directory inside the extracted `nyw-fare-config-project` onboarding kit**.

### 3.1 Set Node Version & Install Dependencies

```bash
cd /path/to/nyw-fare-config-project/student-kit
nvm install
nvm use
node --version
npm ci
```

- **Expected output:** `node --version` prints `v20.19.4` (or `>= v20.19`), and `npm ci` installs Prisma CLI dependencies cleanly.

### 3.2 Start the 6-Container Stack & Push Schema

Ensure Docker Desktop / Docker Engine is running, then execute:

```bash
make up
```

- **What it does:** Builds and starts `postgres`, `mariadb`, `redis`, `flipt`, `keycloak`, and `server`, waits for `http://localhost:8080/health`, runs `prisma db push`, and applies `sql/rls.sql`.
- **Expected output** (first run takes 2–5 minutes; subsequent runs take ~20 seconds):

  ```text
  🚀  Your database is now in sync with your Prisma schema.
  ```

### 3.3 Verify Caracal Platform Health

```bash
curl -s http://localhost:8080/health
```

- **Expected output:**

  ```json
  {"status":"healthy","services":{"mariadb":"up","postgres":"up","redis":"up"}}
  ```

### 3.4 Seed NY Waterway (`NYW_SANDBOX`) and Metra (`METRA`) Tenants

```bash
make student
make demo TENANT=metra
```

- `make student` seeds `NYW` and the isolated `NYW_SANDBOX` copy used for editing and publishing.
- `make demo TENANT=metra` seeds the `METRA` zonal commuter rail tenant.
- **Verify seeded tenants:**

  ```bash
  curl -s http://localhost:8080/functions/tenant-list -H "X-Actor: system"
  ```

  Confirm `NYW`, `NYW_SANDBOX`, and `METRA` appear in the returned JSON list.

### 3.5 Manually Onboard Operators in Caracal (`POST /functions/operator-create`)

Because `nyw-fare-config` has no automated operator onboarding integration, register the seeded administrator email (`account@email.com`)—and any additional local user email that will publish changes to `NYW_SANDBOX`—directly via Caracal's `operator-create` endpoint:

```bash
curl -s -X POST http://localhost:8080/functions/operator-create \
  -H "Content-Type: application/json" \
  -H "X-Actor: system" \
  -d '{
    "tenantCode": "NYW_SANDBOX",
    "name": "Client Services Admin",
    "email": "account@email.com",
    "role": "ADMIN",
    "status": "ACTIVE"
  }'
```

- **Expected output:** HTTP `200`/`201` JSON response confirming the created operator record.
- Repeat this `curl` command for any additional local `CLIENT_SERVICES` or `OPERATOR` user emails (matching the exact email in `nyw-fare-config`'s `app_users` table). Without this registration, Caracal rejects mutations and catalog publications with `HTTP 403 Forbidden` (`{"error":"no operator for <email>"}`).

### 3.6 Full Platform Reset Command

Caracal's local POC volumes are disposable. To wipe all Caracal data and restore a clean baseline:

```bash
make down && make up && make student && make demo TENANT=metra
```

*(Re-run the `POST /functions/operator-create` `curl` command from Section 3.5 after any `make down` reset.)*

---

## 4. Step 2 — Clone, Configure & Boot `nyw-fare-config`

Execute all commands in this section from your workspace parent directory and the cloned **`nyw-fare-config`** repository root.

### 4.1 Clone the Official `nyw-fare-config` Repository

```bash
git clone [https://github.com/harpoonwithaz/nyw-fare-config.git](https://github.com/harpoonwithaz/nyw-fare-config.git)
cd nyw-fare-config
```

### 4.2 Copy Required Reference JSON Assets into `config/`

`MetraJsonZonalMetadataProvider` and the NYW sheet validation service read two JSON files from `<nyw-fare-config>/config/` by default:

```bash
mkdir -p config
cp /path/to/nyw-fare-config-project/poc/demo/metra/metra.json config/metra.json
cp /path/to/nyw-fare-config-project/student-kit/data/nyw-sheet-2026-09-25.json config/nyw-sheet-2026-09-25.json
```

- **Verification:** Confirm both `config/metra.json` and `config/nyw-sheet-2026-09-25.json` are regular non-empty files (`config/` is gitignored; do not commit these files).

### 4.3 Create `.env` in the `nyw-fare-config` Root

Copy `.env.example` to `.env` so `docker compose` and `run.sh` / `run.ps1` use the local Docker PostgreSQL database on port `5433` and Caracal API on port `8080`:

```bash
cp .env.example .env
```

Default `.env` values:

```env
CARACAL_API_BASE_URL=http://localhost:8080
CARACAL_METRA_CONFIG_PATH=config/metra.json
CARACAL_NYW_SHEET_PATH=config/nyw-sheet-2026-09-25.json

DB_PORT=5433
POSTGRES_DB=nyw_fare_config
POSTGRES_USER=postgres
POSTGRES_PASSWORD=postgres

DB_URL=jdbc:postgresql://localhost:5433/nyw_fare_config
DB_USERNAME=postgres
DB_PASSWORD=postgres
```

### 4.4 Start & Seed the Local PostgreSQL Container (`make nyw-fare-config-db`)

Run the `Makefile` target from the `nyw-fare-config` root:

```bash
make nyw-fare-config-db
```

- **What it does:** Executes `docker compose up -d --wait`, starting the `nyw-fare-config-db` (`postgres:16-alpine`) container on host port **`5433`** (leaving `5432` free for Caracal), creating the `nyw_fare_config` database, and running `docker/postgres/init/01-seed-users.sql` on first initialization to create `app_users` and seed the initial `CLIENT_SERVICES` account.
- **Expected output:** `Container nyw-fare-config-db  Healthy`
- **Verify the seeded administrator row:**

  ```bash
  docker compose exec db psql -U postgres -d nyw_fare_config -c "SELECT id, email, username, role, enabled FROM app_users;"
  ```

  **Expected output:**

  ```text
   id |       email       | username |      role       | enabled
  ----+-------------------+----------+-----------------+---------
    1 | account@email.com | account  | CLIENT_SERVICES | t
  ```

- **Seeded Login Credentials (`http://localhost:9876/login`):**
  - **Admin (`CLIENT_SERVICES`):** `account@email.com` or `account` / password: `Password#1234`
- **Container Lifecycle Commands:**
  - `make nyw-fare-config-db` — start container on `5433` (preserves stored users, drafts, and alerts).
  - `make nyw-fare-config-db-stop` — stop container cleanly without deleting data.
  - `make nyw-fare-config-db-reset` — wipe Docker volume and re-seed from `01-seed-users.sql`.
  - *(Note: Running `make down` in Caracal's `nyw-fare-config-project` only tears down Caracal's stack; `nyw-fare-config-db` on `5433` remains untouched.)*

### 4.5 Start the Spring Boot Application (`http://localhost:9876`)

- **macOS / Linux / Git Bash:**

  ```bash
  chmod +x run.sh mvnw
  ./run.sh
  ```

- **Windows PowerShell:**

  ```powershell
  .\run.ps1
  ```

- **What happens on startup:**
  - `run.sh` / `run.ps1` loads `.env` into process environment variables and executes `spring-boot:run` with the default Spring profile.
  - Spring Data JPA / Hibernate (`spring.jpa.hibernate.ddl-auto=update`) preserves the seeded `app_users` table and creates `fare_drafts`, `availability_rules`, `temporal_conditions`, `service_notices`, `tenant_holidays`, and `route_schedules`.
  - Spring Session JDBC (`spring.session.jdbc.initialize-schema=always`) creates `SPRING_SESSION` and `SPRING_SESSION_ATTRIBUTES`.
  - `MetraJsonZonalMetadataProvider` logs: `Loaded zonal metadata for tenant METRA from '.../config/metra.json'`.
  - Tomcat binds to **`http://localhost:9876`**.
- **Verify web server liveness** (note: no `/actuator/health` endpoint is exposed; verify `/login` returns HTTP `200`):

  ```bash
  curl -s -o /dev/null -w "%{http_code}\n" http://localhost:9876/login
  ```

  - **Expected output:** `200`

### 4.6 Provisioning Additional Staff Accounts (e.g., `OPERATOR`)

`UserService.java` and `SecurityConfig.java` do **not** auto-seed users in Java at startup—user seeding is handled by `docker/postgres/init/01-seed-users.sql` (`account@email.com` / `Password#1234`). To test standard `OPERATOR` permissions (or add extra staff accounts):

- **Via Web UI (Recommended):** Sign in at `http://localhost:9876/login` as `account@email.com` (`Password#1234`), click **Create account** (`/admin/users/new`), and create an `OPERATOR` account (e.g., `operator@nywaterway.com`).
- *(If that new user will publish changes to Caracal, also register their email via `POST /functions/operator-create` as shown in Section 3.5.)*

---

## 5. Step 3 — Run Automated Test Suites

Both automated test suites run offline using mocks/test slices and do not require Caracal Docker or live database credentials.

### 5.1 Java Unit & MockMvc Slice Tests

```bash
./mvnw test
```

- **Coverage:** Executes JUnit 5 service, DTO, HTTP client, and Spring MVC controller tests (`AlertControllerTests`, `AvailabilityControllerMockMvcTests`, `HttpCaracalApiClientTests`, `FareController*Tests`, `FareService*Tests`, `FareDraftServiceTests`, `PublishingApiControllerTest`, `TenantContextControllerTest`).
- **Expected output:** `BUILD SUCCESS` with `0` failures and `0` errors.

### 5.2 JavaScript Unit Tests

```bash
node --test src/test/js/*.test.mjs
```

- **Coverage:** Executes Node test suites for `draft-manager.test.mjs`, `fare-grid-validation.test.mjs`, and `rate-review.test.mjs`.
- **Expected output:** All tests pass with `fail 0`.

---

## 6. Step 4 — End-to-End Manual / Browser Verification Checklist

With Caracal running on `8080`, `nyw-fare-config-db` running on `5433`, and `nyw-fare-config` running on `9876`, execute the following end-to-end verification flow:

### 6.1 Authentication and Access Control

1. Navigate to `http://localhost:9876/login` and sign in as `account@email.com` (or `account`) with password `Password#1234`.
2. Confirm redirect to `/dashboard` showing **Create account**, **Manage users**, and **Change password** quick actions.
3. Open **Manage users** (`/admin/users`) and verify alphabetical listing without exposed password hashes.
4. Create an `OPERATOR` test user via **Create account** (`/admin/users/new`, e.g., `operator@nywaterway.com`), log out, sign in as that `OPERATOR` account, and confirm `/admin/users` returns `403 Forbidden` and only **Change password** appears on `/dashboard`. Sign back in as `account@email.com`.

### 6.2 O-D (`NYW_SANDBOX`) and Zonal (`METRA`) Fare Grids (`/fares`)

1. **O-D Hydration (`NYW_SANDBOX`):**
   - Select **New York Waterway Sandbox (`NYW_SANDBOX`)** in the top tenant switcher and navigate to `/fares`.
   - Select origin terminal `MIDTOWN` or `EDGEWTR` -> verify live prices populate, `SENIOR_ONEWAY` displays `NOT_SOLD`, and unserved routes display `N/A`.
   - Select `PAULSHK` or `SOAMBOY` -> verify the empty-routes warning banner renders cleanly with no HTTP `500`.
2. **Time-Gated Pricing Date Selector:**
   - Select terminal `HOBNJT` on a weekday Pricing Date (e.g., `2026-10-20`) -> confirm `WEEKEND_TICKET` shows `NOT_SOLD`.
   - Change **Pricing Date** to Saturday `2026-10-24` -> confirm `WEEKEND_TICKET` populates active fares. Clear the Pricing Date afterward.
3. **O-D Draft Staging:**
   - Edit an active `ADULT_ONEWAY` cell price, click **Save Rate Changes**, review the diff in `#rateReviewModal`, and click **Confirm & Save Drafts**. Reload `/fares` and confirm the staged draft badge persists.
4. **Zonal Grid (`METRA`):**
   - Switch tenant to **Metra (`METRA`)** and select product `ONEWAY` or `TENRIDE`.
   - Verify the Zone × Zone matrix renders with colored rate tier chips, **Manage Rate Tiers** opens `#rateTierModal`, and **Station Zone Mapping** opens the station-to-zone drawer.

### 6.3 Ticket Availability and Product Lifecycle Management (`/availability`)

1. Switch back to **`NYW_SANDBOX`** and open `/availability`.
2. Select terminal `EDGEWTR`, toggle availability on a product (or add a recurring/temporary `when-condition` window), and click **Save Availability Drafts**.

### 6.4 Service Alerts (`/fares/alerts`)

1. Under **`NYW_SANDBOX`**, open **Holidays** (`/fares/alerts/holidays`) and add "Christmas Day", December 25, every year.
2. Open `/fares/alerts` and click **New alert**. Confirm the station and ticket lists load from Caracal and there is one message box per language the tenant supports.
3. Enter an English message, tick **Sat** and **Sun** under **When it shows**, set service hours (e.g. 6:00 AM to 9:30 PM), tick **Show on holidays**, and select one route.
4. Under **When will this show?**, confirm the 14-day preview marks Saturday and Sunday, and use **Test a date and time** on a Saturday to see the message and when the ticket is valid.
5. Click **Save draft**, then **Make active** on the Drafts tab.
6. Edit the active alert and save. Confirm the live version is unchanged and **Review changes** (`/fares/alerts/{id}/details`) shows old and new versions side by side, plus the history.
7. Make the new version active and confirm the old version moves to the **Archived** tab. Click **Copy as draft** on it and confirm a new draft is created.
8. Open **Showing now** (`/fares/alerts/now`) and confirm it lists every active alert a rider would see at this moment, in New York time.
9. Sign in as the `OPERATOR` account created in Section 6.1 and confirm **Archive** and **Delete** are not offered (they require `CLIENT_SERVICES`). Sign back in as `account@email.com`.

### 6.5 Configuration Review, Validation & Catalog Publishing (`/publishing/review`)

1. Navigate to `/publishing/review` under **`NYW_SANDBOX`** and confirm pending fare and availability drafts appear in the summary cards.
2. Click **Run Validation** -> confirm the discrepancy report executes against `config/nyw-sheet-2026-09-25.json` without errors.
3. Click **Publish Configuration** (`POST /api/publishing/publish`) and confirm the browser dialog:
   - Verify banner: `Configuration published successfully. Publication ID: <uuid>`.
   - Verify pending counters reset to `0`, and `/fares` + `/availability` reflect the new Caracal baseline with staged badges cleared.
4. Open the **History** tab on `/publishing/review`:
   - Confirm the new `CATALOG` publication appears in **Publication History**.
   - Confirm `od-matrix-set`, `rate-assignment-update`, and `catalog-publish` entries appear in **Audit Log** attributed to `operator:account@email.com`.
5. **Guardrail Check:** Switch tenant to `METRA` or `NYW` on `/publishing/review` and confirm publishing controls are hidden behind the `NYW_SANDBOX`-only warning banner.

---

## 7. Known Limitations, Bugs & Architectural Boundaries

### 7.1 Platform-Wide Constraints & Architectural Boundaries

- **Manual Operator Onboarding (`POST /functions/operator-create`):** `nyw-fare-config` manages staff accounts locally in `app_users` (`UserService`) and does **not** automatically register new users in Caracal. Any user email that publishes changes must first be registered in Caracal via `POST /functions/operator-create` (Section 3.5); otherwise Caracal rejects mutations with `HTTP 403 Forbidden` (`{"error":"no operator for <email>"}`).
- **Catalog Publication Restricted to `NYW_SANDBOX` (`GridMode.OD` Only):** `FarePublicationService.prepareFareChanges(Tenant)` enforces both `tenant.isSandbox()` and `tenant.getGridMode() == GridMode.OD`. Production `NYW` is strictly read-only, and `METRA` (`GridMode.ZONAL`) supports grid inspection, rate-tier editing, station-zone mapping, and local draft staging, but **not** live Caracal publication (`IllegalArgumentException: Only OD fare publication is currently supported.`).
- **File-Backed Metra Dimensional Metadata (`config/metra.json`):** Because Caracal's POC API does not yet expose dimensional metadata read endpoints, `MetraJsonZonalMetadataProvider` loads Metra's `ORIGIN_ZONE` values, `FARE_CLASS` values, and initial station-to-zone bindings directly from local `config/metra.json`.
- **No Actuator Health Endpoint:** `application.properties` defines no `management.*` properties; check `GET http://localhost:9876/login` (`HTTP 200`) for liveness.
- **Offline Caracal / Public Cloud Behavior:** If Caracal (`localhost:8080`) is offline or unreachable, `nyw-fare-config` still boots normally on port `9876`. All local PostgreSQL features (auth, user admin, draft staging, alerts) function normally, while Caracal API requests fail fast after `3s` connect / `5s` read timeouts and render a non-crashing error banner.

### 7.2 Feature-Specific Known Issues, Bugs & Limitations

#### Authentication and Access Control

- #### Epic 1: Authentication, Roles and User Management

**Important before real use**

* **Starter accounts.** On every start, the application creates five starter accounts (`admin`, `ceo`, `eldon`, `operator`, `user`) if they are missing. All of them use the password `1234`. If one is deleted, it comes back at the next restart. These accounts and the password must be removed or changed before the tool is used with real data.

**Known issues**

* **Occasional session error.** During development we saw one database error (a duplicate key on the saved login session) when two requests tried to store the same new login session at the same moment. It did not repeat reliably. If an error page appears right after signing in, refresh the page or sign in again.
* **Operator accounts are separate from the Caracal platform.** Creating an account in this tool does not create a matching operator in Caracal. Changes sent to the platform carry the signed-in person's email, so that person must also exist as an operator on the Caracal side (see the operator onboarding steps in this document).

**Limitations**

* **Only two roles.** Operator (landing page and password change) and Client Services Admin (everything, plus creating, searching, changing and deleting users). There is no read-only Viewer role and no role limited to one client.
* **No self-service account recovery.** Accounts are created only by an admin. There is no public sign-up, no "forgot password" and no admin "reset password" button. If someone forgets their password, an admin deletes the account and creates it again.
* **Deleting is permanent.** The database has an `enabled` flag, and a disabled account is refused at login, but no screen can set it. Email addresses cannot be edited after an account is created.
* **Password rules apply only to new passwords.** When an account is created or a password is changed, it must be 8 to 72 characters with an uppercase letter, a lowercase letter and a symbol. The 72 limit comes from the scrambling method (BCrypt). The starter accounts are exempt. There is no password expiry, no password history, no lockout after repeated wrong attempts and no two-step sign-in.
* **Sessions.** People are signed out after 30 minutes without activity. The setting is `spring.session.timeout` in `application.properties`. Sessions are stored in the database, so a restart does not sign anyone out.
* **Who is sent to Caracal.** Requests that change data go out as `X-Actor: operator:` followed by the signed-in person's email. Read-only requests go out as `X-Actor: system`, because the live platform rejects operator identities on reads.
* **No account audit trail.** The tool does not record who created, changed or deleted a user account. Fare, availability and alert changes do record the person.
* **No Google login.** It was planned and removed because it is not required.

**Roadmap (suggested next steps)**

1. Remove the starter accounts and make the first admin choose a password at first start.
2. Add an admin "reset password" action and a "disable account" action, so people can be locked out without deleting their history.
3. Add the read-only Viewer role and roles limited to one client, once the client confirms what each should see.
4. Add a limit on repeated failed sign-ins and an audit log of account changes.
5. Create or update the matching operator in Caracal when an account is created or changed.
6. Offer single sign-on (for example, the client's own identity provider) if the client asks for it later.

#### O-D and Zonal Fare Grid Management

- **Staged Availability Rules Not Overlaid on Fare Grid:** `/fares` overlays uncommitted price drafts (`fare_drafts`) onto the Caracal API baseline, but does not query or overlay staged availability changes (`availability_rules`). Cells staged as `NOT_SOLD` in Availability Management continue showing their baseline API status on `/fares` until published.
- **Zonal Draft Precedence Across Pricing Dates:** Caracal's `price-simulate` evaluates `WhenCondition` schedule gates at the selected `pricingDate`, whereas `od-matrix-set` writes date-independent rules. Staged Zonal drafts in `fare_drafts` overlay by `(tenant, originZone, destZone, product)` regardless of the selected preview date, so switching to an off-window date still displays the staged draft price instead of `NOT_SOLD`.
- **Unwired Frontend `FARE_CLASS` Selector:** `FARE_CLASS` (`FULL` / `REDUCED`) is implemented in the backend service layer for Zonal `price-simulate` calls, but no selector dropdown is exposed in the UI (defaulting Zonal queries to `FARE_CLASS = FULL`).

#### Ticket Availability and Product Lifecycle Management

- **Temporal Conditions Cannot Define Price Discounts:** `TemporalCondition` only gates *when* a ticket product is sellable (`RECURRING_WEEKLY` days/hours or `TEMPORARY_PROMO` date ranges) and carries no price or percentage-discount fields; promotional fares must be priced separately on the Fare Grid (`/fares`) or in Caracal's `PriceRule` records.
- **Sequential Zonal Simulation Latency (`METRA`):** In `GridMode.ZONAL`, `AvailabilityService.populateZonalAvailability` sequentially probes `POST /functions/price-simulate` across `(originZone, destZone)` pairs for each active product on page load, which can take several seconds when many products and zones are configured.
- **Zonal Availability Operates at Station Level Without Zone-Pair Picker:** For Zonal tenants (`METRA`), `/availability` evaluates whether each product is sellable from the selected station's bound `ORIGIN_ZONE` across any valid destination zone, rather than offering a zone-to-zone destination selector like O-D mode.
- **Date-Only Preview vs. Time-of-Day Window Evaluation:** The `pricingDate` filter on `/availability` evaluates whether local `TemporalCondition` rules are active on the selected calendar date (`LocalDate`), so intra-day `startTime`/`endTime` bounds are displayed in the badge summary (`06:00-22:00`) rather than simulated at a specific hour of the day.
#### Service Alerts

- **Alerts Are Not Delivered to Ticket Machines:** Alerts are created, scheduled and reviewed in this application and stored in its own database (`service_notices`), because Caracal has no endpoint to store or publish them. Riders will not see them until Caracal provides one; active alerts could then be published with the catalog.
- **Single Time Zone:** All schedule checks (form preview, **Showing now**, rider check) use `America/New_York`, including for `METRA` (Chicago). Each terminal's time zone should be read from Caracal's site data.
- **Every Station Pair Is Listed:** The route picker lists every origin/destination pair from `site-list`, including pairs with no service. It could be filtered using the rate-table lookup the fare grid already performs.
- **Ended Alerts Stay Active:** An alert past its end date stops showing and is marked "Ended", but stays on the Active tab until someone archives it. A daily job could archive these automatically.
- **Limits Not Confirmed With the Client:** The 200-character message limit, 20-character button label limit and default service hours (`AlertLimits`) are estimates and have not been checked against a real TVM screen.
- **Tenant Switcher Text on the Holidays Page:** `/fares/alerts/holidays` works per tenant, but the top bar reads "Switchable in Fare / Alert Views". Fix: add `HolidayController` to the controllers listed in `tenant/controller/TenantSwitcherAdvice.java`.

#### Configuration Review, Validation & Catalog Publishing

- **Limited Publication Scope:** Configuration publishing currently supports origin-destination (OD) fare changes within NYW_SANDBOX. Zonal fare publishing and publication to additional tenant environments are not supported.

- **Availability Publication Boundaries:** Publication supports terminal-wide availability changes without temporal conditions or product phase-outs. Route-specific availability changes, time-based restrictions, and product phase-outs are not currently supported.

- **Missing Remote Rate Assignments:** Availability publication requires an existing compatible rate assignment on the Caracal platform. Drafts without a matching assignment are skipped and retained in the local database rather than published.

- **Misleading Pending Publication Status:** Availability drafts with missing remote rate assignments may still appear as "Pending Publication" on the configuration review page. If all pending drafts are incompatible, the application may report "No pending configuration changes to publish" despite saved drafts being present.

- **Time-Gated Fare Changes:** Publication of time-gated fares depends on the pricing date stored with the draft. Legacy drafts created before pricing-date persistence was introduced may require recreation. Editing existing drafts across different pricing dates requires further regression testing.

- **Draft Review Baseline:** Fare review uses the original price recorded when the draft was saved rather than continuously retrieving the latest remote baseline. Stale baseline checks are performed during publication preparation.

- **Reference Dataset Dependency:** Discrepancy validation depends on the supplied NY Waterway reference dataset. Changes to the official fare spreadsheet require the corresponding reference dataset to be updated.

- **Caracal Operator Registration:** The authenticated application user must be registered as an operator in the Caracal API environment through `POST /functions/operator-create`. Application-level administrator permissions alone do not authorize remote mutations. Missing operator registration results in a `403 Forbidden` response.

- **Partial Publication Failures:** Local database updates and remote Caracal mutations are not part of a single atomic transaction. If publication fails after some remote mutations have succeeded, those mutations are not automatically rolled back. Manual verification and reconciliation may be required before retrying.

- **Concurrency Protection:** Publication uses an application-level `AtomicBoolean` guard to prevent overlapping publication requests within a single running application instance. This does not provide distributed locking across multiple application instances.

- **Publication and Audit History:** History is dependent on records returned by the Caracal publication and audit-log APIs. Detailed historical configuration comparisons, advanced filtering, and configuration rollback are not currently supported.