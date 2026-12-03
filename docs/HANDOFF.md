# NY Waterway Fare Configuration Tool: Project Hand-off

**Prepared for:** Caracal Technologies
**Prepared by:** Athan L, Harendeep S, Lakshya J, Oliver T, Tejas D (CMPT 276, Simon Fraser University)
**Release:** Iteration 3 (v3.0), December 2026
**Repository:** https://github.com/harpoonwithaz/nyw-fare-config (branch `main`)
**Hosted instance:** https://nyw-fare-config.onrender.com/

---

## 1. Overview, Setup and Deployment

_To be completed: how to run the application, environment variables, deployment and architecture._

---

## 2. Epic 1: Authentication and Accounts

_To be completed by Harendeep S._

---

## 3. Epic 2: Fare Grid

_To be completed by Oliver T._

---

## 4. Epic 3: Ticket Availability

_To be completed by Athan L._

---

## 5. Epic 4: Service Alerts

**Owner:** Tejas D

### 5.1 What it does

Service alerts are the warnings a rider sees at the ticket machine before buying a ticket for a route that is not
running at that time, for example a weekday-only route on a Saturday. The sale is never blocked, because the rider
may be buying for later. The warning tells the rider when the ticket can be used ("Valid Monday", "Next service
6:00 AM", "Valid from December 14").

Caracal has no place to store these warnings, so they are stored in this application's PostgreSQL database.

### 5.2 Features

| Feature | Page | Notes |
|---|---|---|
| Alert list | `/fares/alerts` | Drafts, Active and Archived tabs; search by text and filter by station. Shows each alert's routes, ticket, schedule summary and languages. |
| Create and edit | `/fares/alerts/new`, `/fares/alerts/{id}/edit` | One message box per language the tenant supports, read from Caracal. Optional Continue and Cancel button labels per language, with suggested wording. |
| Schedule rules | Alert form, "When it shows" | Days the route does not run, service hours, tenant holidays, start date and end date. The alert shows when any rule matches. |
| Schedule preview | Alert form, "When will this show?" | The next 14 days, plus a box to test any date and time before saving. |
| Lifecycle | Alert list | Draft, Active, Archived. Saving creates a draft; riders only see an alert after it is made active. |
| Safe editing of live alerts | `/fares/alerts/{id}/details` | Editing an active alert creates a replacement draft. The details page compares the live and new versions field by field before the change goes live; making it active archives the old version. |
| History | `/fares/alerts/{id}/details` | Every version of an alert, with who created, edited, activated and archived it, and when. |
| Reuse | Archived tab | "Copy as draft" turns any alert, such as a seasonal one, into a new draft. |
| Showing now | `/fares/alerts/now` | Every alert a rider would see at this moment, by route, with the reason and when the ticket is valid. |
| Holidays | `/fares/alerts/holidays` | One-time and yearly holidays per tenant, used by alerts with "Show on holidays" ticked. |

**Roles:** operators can create, edit and activate alerts. Only Client Services (administrators) can archive or
delete them.

### 5.3 How it works

- **Live data from Caracal.** The form reads the tenant's languages (`tenant-get`), stations (`site-list`) and
  tickets (`product-list`). These calls are sent with `X-Actor: system`. Alerts are checked against this data when
  saved, so unknown stations or tickets are rejected. A ticket that has since been retired is kept when an existing
  alert is edited. If Caracal is unreachable, the form shows a message instead of failing, and the list, details,
  history, holidays and "Showing now" pages keep working because they only use the local database.
- **One schedule check.** All schedule logic is in `alert/service/AlertSchedule.java`. The form preview, "Showing
  now" and the rider check all call the same code, so they cannot disagree.
- **Time zone.** Every check uses `America/New_York`, not the server's clock.
- **Older alerts.** Alerts saved in Iteration 2 with the old "Weekends" or "Outside service hours" setting and no
  rules are read as Saturday and Sunday closed, or as "always show", so existing data keeps working.

### 5.4 Data

| Table | Contents |
|---|---|
| `service_notices` | One row per alert version: status, schedule rules, ticket, who and when for each lifecycle step, and the alert it replaces |
| `service_notice_routes` | Routes the alert applies to |
| `service_notice_texts` | Message and button labels per language |
| `service_notice_closed_days` | Days the route does not run |
| `tenant_holidays` | Holiday list per tenant |
| `route_schedules`, `route_schedule_inactive_days` | Route schedules from Iteration 2 |

The schema is created and updated by Spring Data JPA. New columns are nullable so they can be added to existing
rows.

### 5.5 Key files

| Path (under `src/main/java/ca/sfu/cmpt276/nywfareconfig/alert/`) | Purpose |
|---|---|
| `controller/AlertController.java` | Alert pages, preview and "Showing now" |
| `controller/HolidayController.java` | Holiday page |
| `service/AlertService.java` | Saving, validation, lifecycle |
| `service/AlertSchedule.java` | Schedule rules, checks, preview and summaries |
| `service/AlertReviewService.java` | Copy as draft, history, change comparison, "Showing now" |
| `service/HolidayService.java` | Holidays |
| `model/ServiceAlert.java`, `model/TenantHoliday.java` | Database entities |

Templates are in `src/main/resources/templates/alerts/`.

### 5.6 Testing

72 automated tests cover this area:

| Test class | Covers |
|---|---|
| `AlertScheduleTest` | Schedule rules: Friday night after service, Sunday 11:59 PM New York time, Christmas, start and end dates, older alerts, preview, validation |
| `AlertScheduleControllerTests` | Holidays, preview, copy as draft, details and history, "Showing now" |
| `AlertControllerTests` | Alert pages, form validation, lifecycle and role checks |
| `AlertServiceCatalogTest` | Checks against Caracal stations, tickets and languages |

Each user story in `docs/requirements/04-epic4-alerts.md` also lists manual test steps.

### 5.7 Known limitations

| Limitation | Effect | Suggested resolution |
|---|---|---|
| Alerts are not delivered to ticket machines | Alerts are managed in this application, but Caracal has no endpoint to receive them, so riders do not see them yet. | Publish active alerts with the catalog once Caracal provides an endpoint. |
| One time zone for every tenant | Schedules use New York time, including for Metra (Chicago). | Read each terminal's time zone from Caracal's site data. |
| Every station pair is listed | The route list includes pairs with no service. | Filter to served routes using the rate-table lookup the fare grid already does. |
| Ended alerts stay Active | An alert past its end date stops showing and is marked "Ended", but stays Active until archived. | Archive ended alerts automatically with a daily job. |
| Limits are estimates | The 200 character message limit, 20 character button limit and default service hours have not been confirmed against a real TVM screen. | Confirm with NY Waterway and adjust `AlertLimits`. |
| Tenant switcher text on the holiday page | The top bar reads "Switchable in Fare / Alert Views" on this page, although the page works per tenant. | Add `HolidayController` to the controllers listed in `tenant/controller/TenantSwitcherAdvice.java`. |

### 5.8 Recommended next steps

1. Deliver active alerts to ticket machines when Caracal provides an endpoint.
2. Use each terminal's own time zone.
3. List only routes Caracal serves.
4. Archive ended alerts automatically.

---

## 6. Epic 5: Review and Publishing

_To be completed by Lakshya J._

---

## 7. Known Issues and Recommended Next Steps (Project-wide)

_To be completed._
