# NY Waterway Fare Configuration Tool: Project Hand-off

**Prepared for:** Caracal Technologies
**Prepared by:** Athan L, Harendeep S, Lakshya J, Oliver T, Tejas D (CMPT 276, Simon Fraser University)
**Release:** Iteration 3 (v3.0), December 2026
**Repository:** https://github.com/harpoonwithaz/nyw-fare-config (branch `main`)
**Hosted instance:** https://nyw-fare-config.onrender.com/

This document explains how to run the application on your own machine against your local Caracal platform.
Each epic's features, known bugs, architectural limitations and future backlog are in its requirements file
under `docs/requirements/` (see [Where to find more](#9-where-to-find-more)).

---

## 1. What you are setting up

The application needs three things running on your machine:

| Part | What it is | Port |
|---|---|---|
| Caracal platform | The Docker stack from the Caracal student package (API server, Postgres, MariaDB, Redis and so on) | 8080 (API) |
| Application database | A separate PostgreSQL database for this application's own data: user accounts, sessions, fare drafts, availability rules, service alerts and holidays | 5433 (suggested) |
| This application | The Spring Boot web app | 9876 |

The application reads tenants, stations, products and prices from the Caracal API and writes fare changes back to it.
Everything it stores itself is in the application database. Tables are created automatically on first start.

---

## 2. Prerequisites

- **Docker Desktop**, running.
- **Java 25** (JDK). Maven is not needed: the repository includes the Maven wrapper (`./mvnw`).
- **Node.js 20.19 or newer**, needed by the Caracal package's `make up` (Prisma).
- **Git**.
- The **Caracal student package** (the "NY Waterway fare configuration: student project" folder you provided).

Free ports: 8080, 5432, 3306, 6379, 8081, 8082 and 8200 for the Caracal stack, 5433 for the application
database, and 9876 for the application.

---

## 3. Step 1: Start the Caracal platform

From the root of the Caracal student package:

```bash
nvm use
```
```bash
npm ci
```
```bash
make up
```
```bash
make student
```

`make up` builds and starts the stack. `make student` loads NY Waterway and the `NYW_SANDBOX` copy that the
application edits. Check the API is up:

```bash
curl http://localhost:8080/health
```

---

## 4. Step 2: Start the application database

Run a separate PostgreSQL container on port 5433, so it does not clash with the Caracal stack's Postgres on 5432.
Choose your own password:

```bash
docker run -d --name nyw-fare-db -e POSTGRES_DB=nywfare -e POSTGRES_USER=nyw -e POSTGRES_PASSWORD=choose-a-password -p 5433:5432 postgres:17
```

Any PostgreSQL database works. The hosted instance uses a managed PostgreSQL database on Render.

---

## 5. Step 3: Get the code and configure it

```bash
git clone https://github.com/harpoonwithaz/nyw-fare-config.git
```
```bash
cd nyw-fare-config
```
```bash
cp .env.example .env
```

Edit `.env`:

```properties
CARACAL_API_BASE_URL=http://localhost:8080
DB_URL=jdbc:postgresql://localhost:5433/nywfare
DB_USERNAME=nyw
DB_PASSWORD=choose-a-password
```

`.env` is ignored by Git, so your credentials stay on your machine.

### Reference files from the Caracal package

Two features read JSON files from the Caracal student package. Create a `config/` folder in the repository root
(it is ignored by Git) and copy them in:

| File the app expects | Copy from | Used by | If it is missing |
|---|---|---|---|
| `config/metra.json` | The Metra catalog export in the package's demo catalogs | Metra zones, fare classes and station-to-zone bindings on the zonal fare grid (Epic 2) | The app starts, but the Metra grid has no zones |
| `config/nyw-sheet-2026-09-25.json` | NY Waterway's spreadsheet as JSON, in the package's `student-kit/` folder | "Validate" on the review page, which compares Caracal prices with the reference sheet (Epic 5) | Validation shows "NYW reference sheet not found" |

To keep the files somewhere else, set `CARACAL_METRA_CONFIG_PATH` and `CARACAL_NYW_SHEET_PATH` in `.env`.

---

## 6. Step 4: Run the application

macOS and Linux:

```bash
./run.sh
```

Windows (PowerShell):

```powershell
.\run.ps1
```

Both scripts load `.env` and start the app with `./mvnw spring-boot:run`. The first start downloads dependencies and
takes a few minutes. When the log shows `Started NywFareConfigApplication`, open http://localhost:9876/login.

To build a jar or a container instead, see the `Dockerfile` (this is how the hosted instance is deployed).

---

## 7. Step 5: Create the first administrator

There is no sign-up page: accounts are created by a Client Services administrator. The first one has to be added
to the database once, after the app has started at least once (so the `app_users` table exists).

1. Generate a BCrypt hash of the password you want (this uses Docker, so it works on any OS):

   ```bash
   docker run --rm httpd:2.4-alpine htpasswd -bnBC 10 "" 'your-admin-password' | tr -d ':\n' | sed 's/^\$2y/$2a/'
   ```

2. Open a SQL prompt on the application database:

   ```bash
   docker exec -it nyw-fare-db psql -U nyw -d nywfare
   ```

3. Insert the account, pasting the hash from step 1:

   ```sql
   INSERT INTO app_users (email, username, password_hash, role, enabled)
   VALUES ('admin@example.com', 'admin', '<paste the hash here>', 'CLIENT_SERVICES', true);
   ```

Log in with `admin` (or the email) and that password. From then on, create other accounts in the app under
**Manage users**. There are two roles: `CLIENT_SERVICES` (administrator) and `OPERATOR`.

---

## 8. Step 6: Check that it works

1. Log in and pick **New York Waterway** (`NYW_SANDBOX`) in the tenant selector at the top. The tenant list comes
   from Caracal, so an empty list means the app cannot reach the API (see Troubleshooting).
2. Open each area from the sidebar:

| Area | Page | Epic |
|---|---|---|
| Fare grid | `/fares` | Epic 2 |
| Availability rules | `/availability` | Epic 3 |
| Service alerts | `/fares/alerts` | Epic 4 |
| Review and publish | `/publishing/review` | Epic 5 |
| Manage users | `/admin/users` | Epic 1 |

### Running the tests

```bash
./mvnw clean test -Dtest="!NywFareConfigApplicationTests"
```
```bash
node --test src/test/js/*.test.mjs
```

The Java tests use an in-memory H2 database and mock the Caracal API, so they need neither Docker nor `.env`. These
are the same commands the GitHub Actions workflow runs on every pull request.

### Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `Driver org.postgresql.Driver claims to not accept jdbcUrl, ${DB_URL}` | `.env` was not loaded. Start the app with `./run.sh` or `.\run.ps1` from the repository root, not with `./mvnw` directly. |
| Startup fails, or every Caracal call fails, mentioning `caracal.api.base-url` | `CARACAL_API_BASE_URL` is missing from `.env`, or is not a full URL such as `http://localhost:8080`. |
| Tenant selector is empty, or pages show "could not be loaded from Caracal" | The Caracal stack is not running or not on port 8080. Check `curl http://localhost:8080/health`, then reload the page. |
| `Connection refused` to port 5433 | The application database container is not running: `docker start nyw-fare-db`. |
| Port 9876 already in use | Another copy of the app is running. Stop it, or change `server.port` in `src/main/resources/application.properties`. |
| "Invalid email/username or password" for the first admin | Check the hash was pasted whole and starts with `$2a$10$`, and that the role is exactly `CLIENT_SERVICES`. |

To stop everything: `Ctrl + C` in the app's terminal, `docker stop nyw-fare-db`, and `make down` in the Caracal
package (this also wipes the Caracal data, so run `make up` and `make student` again next time).

---

## 9. Where to find more

| Topic | File |
|---|---|
| Project overview, team process, API limitations found and architectural decisions | `docs/requirements/00-overview-and-process.md` |
| Epic 1: Authentication and accounts | `docs/requirements/01-epic1-auth.md` |
| Epic 2: Fare grid | `docs/requirements/02-epic2-rate-grid.md` |
| Epic 3: Ticket availability | `docs/requirements/03-epic3-availability.md` |
| Epic 4: Service alerts | `docs/requirements/04-epic4-alerts.md` |
| Epic 5: Review and publishing | `docs/requirements/05-epic5-publishing.md` |
| Future enhancements and known limitations across the project | `docs/requirements/06-future-roadmap.md` |

Each epic file lists its user stories with acceptance criteria and test steps, and ends with a
**Known Bugs, Architectural Limitations & Future Backlog** section.
