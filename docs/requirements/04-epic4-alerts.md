## Epic 4: Pre-Purchase Service Alerts

When a rider picks a ticket that can't be used right now, the ticket machine (TVM) should show a short heads-up before they pay. The rider can still buy the ticket. The warning just makes sure they know when it will work.

Our client described three cases in our meetings so far:

- **Weekday-only routes:** On a Saturday, a rider picks Edgewater → Midtown and sees "This route doesn't run on weekends. Your ticket is valid Monday."
- **Rush-hour-only routes:** Some routes only run during weekday morning and evening rush hours, so riders outside those hours see a notice.
- **Advance-purchase promos:** A rider buys a December promo ticket on Oct 30 and sees "You can buy this now, but you can't use it until December 1."

These are **not** outage or maintenance messages. Every warning is shown in English and Spanish, like the client's current TVM screens. Epic 3 (Availability) decides when a ticket is sold, and Epic 4 decides what the rider is told.

<span class="it2-added">Alerts are a proof of concept. We store them in our own PostgreSQL database (`service_notices` table) and do not send them to Caracal, so they are kept separate from Epic 5 (Review and Publish), which only covers changes to the Caracal catalog. Routes use the platform site codes (for example `PIER11:HOB14ST`).</span>

**Note:** The character limits below (200 for messages, 20 for button labels) are still our best guess. We'll confirm them with the client.

::: {.it2-added}
### Changes Since Iteration 1

- **Removed Story 4.6 (Live TVM Preview).** The client asked us to drop the TVM preview. The preview code was removed in PR #100.
- **Alert lifecycle added.** Every save creates a **Draft**. Alerts can be **Draft**, **Active**, or **Archived**. Editing a live alert creates a draft copy instead of changing the live one. Since alerts are not published through Epic 5, a **Make active** button on draft rows turns a draft on, and a draft copy replaces (and archives) the alert it was copied from (PR #109).
- **Story 4.3 changed** from "administrators delete warnings" to "administrators delete drafts and archive active alerts". Archived alerts can't be edited.
- **Story 4.2 changed:** one alert can cover several routes, there is no status dropdown, and errors show as a list at the top of the form.
- **Story 4.4 moved to Iteration 3** and rewritten after the Nov 16 client meeting (see below).
- **Story 4.5 partly done.** Button labels are saved with a 20 character limit. Suggested and default labels are moved to Iteration 3.
- **Ownership:** Harendeep built the backend (`ServiceAlert`, `RouteSchedule`, `AlertService`, validation). Tejas built the pages, controller, and controller tests.

### Client Feedback (Nov 16 Meeting)

We demoed the full alert flow (create, validate, make active, safe edit, archive) to the client. Their feedback for Iteration 3:

- **Better time rules.** A single "Weekends" trigger is too limited. Operators should pick the **days of the week**, the **hours in a day** a route runs (service hours), and **holidays**, both one-time (Nov 26, 2026) and recurring (Dec 25 every year).
- **Warn, never block.** Riders must still be able to buy a ticket for a day or time it can't be used (saving it for later), but an alert must always show first. Example: a route that only runs Monday, Wednesday, and Friday shows "Not scheduled today. Your ticket is valid Monday." on a Tuesday.
- **Archived alerts and changes.** The client wants to see archived alerts and clearer information about what changed when a live alert is replaced.
- **Database visibility.** The client asked what happens in the database when alerts are created, made active, and archived. The table under "How Alerts Are Stored" answers this.
:::

::: {.it3-added}
### Changes Since Iteration 2

- **Story 4.4 done.** The single "Weekends / Outside service hours / Before the start date" trigger is replaced by a **When it shows** section: day-of-week boxes with Weekends and Weekdays shortcuts, a service-hours range, a "Show on holidays" box, a start date, and an end date. The alert shows when any rule matches and names when the ticket is valid ("Valid Monday", "Next service 6:00 AM", "Valid from December 1").
- **Story 4.5 finished.** Suggested continue labels follow the rules (a start date on its own suggests "Buy now", anything else "Buy for [Day]"), and blank labels fall back to the default for each language.
- **New stories from the Nov 16 feedback, all done:** 4.7 holiday list, 4.8 "When will this show?" preview, 4.9 archived tab and copy as draft, 4.10 change review and history, 4.11 end date and "Showing now" page.
- **Story 4.12 (live routes, tickets and languages) done.** The form loads sites and tickets live from Caracal (`site-list`, `product-list`), and shows one message box per language in the tenant's `supportedLocales` (`tenant-get`), so Metra gets English, Spanish, Polish and Chinese.
- **Old alerts keep working.** Alerts saved with the old "Weekends" trigger open with Saturday and Sunday ticked. Old "Outside service hours" alerts with no hours still show their plain warning.
- **Client feedback, Nov 23:** select all routes (per origin and overall) was added to the route picker, and long route lists in the table now fold after three.
:::

---

### Story 4.1: View Warning Messages

- **GitHub Issue Title:** `[Alerts] View Warning Messages` (#55)

- **Iteration:** <span class="it2-modified">`2` (Moved from Iteration 1)</span>

- **Story Points:** `2`

- **Status:** <span class="it2-added">Done (PR #100)</span>

- **Story Description:** As an operator, I want to see every saved warning for my tenant in one list, so that I know what riders are being told before I change anything.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* The user is logged in.
  - *Trigger:* The user clicks **Service Alerts** in the sidebar, which opens `/fares/alerts`.

- **Actions / Postconditions:**
  - *Action:* If no tenant is selected, the page asks the user to pick one in the top navbar, the same way the fare grid does. Once a tenant is selected, the app loads that tenant's warnings.
  - *Postcondition:* A table shows each warning's message, routes, ticket, trigger, Spanish status, and alert status.

#### Acceptance Criteria

1. Only logged-in users can open the page.
2. <span class="it2-modified">With no tenant selected, the page shows "No Tenant Selected: Choose an active tenant above to begin configuration." and no table.</span>
3. Only warnings for the active tenant (`tenantCode`) are listed.
4. Each row shows the message, every route it covers (for example, `PIER11 → HOB14ST`), the ticket (**All tickets** if blank), the trigger (Weekends, Outside service hours, or Before the start date with the date), and the status. <span class="it3-modified">(Iteration 3: the trigger column became **When it shows**, a one-line summary such as "Closed Sat, Sun · Outside 6:00 AM–9:30 PM · Holidays".)</span>
5. Warnings with no Spanish message show a **Missing** badge.
6. <span class="it2-added">Status shows as a coloured badge (Draft, Active, Archived). A draft that replaces a live alert shows "Replaces #N".</span>
7. <span class="it2-added">The list can be filtered by message text, status, and route. Filters use the URL, so a filtered view can be bookmarked.</span> <span class="it3-modified">(Iteration 3: status is picked with All / Drafts / Active / Archived tabs, and the route filter lists each station once, matching either end of a route.)</span>
8. If there are no warnings, the page says "No alerts yet".

#### Test Scenarios

- **Manual (Success):** Log in, pick NY Waterway in the navbar, open Service Alerts, and check that saved warnings show with their routes, ticket, trigger, and status. <span class="it2-added">Filter by **Draft** and check that only drafts show.</span>
- **Manual (Failure / Edge Case):** Log out and go to `/fares/alerts`. Check that you are sent to the login page. Log in without picking a tenant and check that the "No Tenant Selected" message shows instead of the table.
- **Automated:** <span class="it2-modified">`AlertControllerTests` (`@SpringBootTest` with `MockMvc`, since the selected tenant lives in the session): `loggedOutUserIsSentToLogin`, `noTenantShowsSelectTenantPrompt`, and `selectedTenantListsItsAlerts`.</span>

---

### Story 4.2: Create a Bilingual Warning

- **GitHub Issue Title:** `[Alerts] Create a Bilingual Warning` (#56)

- **Iteration:** <span class="it2-modified">`2` (Moved from Iteration 1)</span>

- **Story Points:** `3`

- **Status:** <span class="it2-added">Done (PR #105)</span>

- **Story Description:** As an operator, I want to write a warning for one or more routes in English and Spanish and choose when it shows, so that riders know when their ticket will work before they pay.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* The user is logged in, a tenant is selected, and the user is on the alerts page.
  - *Trigger:* The user clicks **New alert**, which opens `/fares/alerts/new`.

- **Actions / Postconditions:**
  - *Action:* <span class="it2-modified">The user ticks one or more routes (grouped by origin terminal), optionally enters a ticket code (blank means all tickets), picks when the warning shows (**Weekends**, **Outside service hours**, or **Before the start date**, with a date), and writes the English and Spanish messages.</span>
  - *Postcondition:* <span class="it2-modified">On **Save draft**, the warning is stored as a **Draft** for the active tenant and the user goes back to the list with "Alert saved as a draft." If something is wrong, the form comes back with the user's input kept and a list of errors at the top.</span>

#### Acceptance Criteria

1. At least one route, a trigger, and the English message are required. The ticket code is optional.
2. If "Before the start date" is picked, a start date is required.
3. Messages are 200 characters or fewer. A live counter under each box shows how many are used (for example, "145 / 200"), and the box stops accepting text at 200.
4. The Spanish message is optional, but the list flags warnings without one.
5. <span class="it2-added">Every save creates a Draft. There is no status dropdown.</span>
6. Nothing is saved when validation fails.

#### Test Scenarios

- **Manual (Success):** Tick `PIER11 to HOB14ST`, leave the ticket blank, pick **Weekends**, and enter "This route does not run on weekends." and "Esta ruta no opera los fines de semana." Save and check that the alert shows in the list as a Draft with "Alert saved as a draft."
- **Manual (Failure / Edge Case):** Leave the English message blank and save. Check that "English message is required." shows and nothing is saved. Pick **Before the start date** with no date and check that "Start date is required." shows. Save with no route ticked and check that "Select at least one route." shows.
- **Automated:** <span class="it2-modified">`AlertControllerTests`: `newFormRenders`, `validAlertIsSavedAsDraft`, `missingEnglishMessageShowsError`, and `messageOver200CharactersIsRejected`.</span>

---

### Story 4.3: Edit, Delete, or Archive a Warning

- **GitHub Issue Title:** `[Alerts] Edit or Delete a Warning` (#57)

- **Iteration:** `2`

- **Story Points:** `2`

- **Status:** <span class="it2-added">Done (PR #105 and PR #109)</span>

- **Story Description:** As an operator, I want to edit a warning, so that I can fix wording without starting over. <span class="it2-modified">As a Caracal administrator, I want to delete drafts and archive live warnings, so that the list stays clean and riders stop seeing old warnings.</span>

- **Actors / Personas:** Authenticated Operator (`OPERATOR`) can edit <span class="it2-added">and make a draft active</span>. Caracal Administrator (`CLIENT_SERVICES`) can edit, delete, <span class="it2-added">and archive</span>.

- **Preconditions & Triggers:**
  - *Precondition:* At least one warning exists for the selected tenant.
  - *Trigger:* The user clicks **Edit**, **Delete**, <span class="it2-added">**Archive**, or **Make active**</span> on a warning.

- **Actions / Postconditions:**
  - *Action:* **Edit** opens the Story 4.2 form with the current values filled in. **Delete**, <span class="it2-added">**Archive**, and **Make active**</span> ask for confirmation.
  - *Postcondition:* <span class="it2-modified">Saving an edit updates the draft. Editing a live alert creates a draft copy that replaces it later, and the live alert stays as it is. Deleting removes a draft from the database. Archiving moves a live alert to Archived. Making a draft active turns it on, and if it is a copy, the alert it replaces is archived in the same step.</span>

#### Acceptance Criteria

1. Every logged-in user sees **Edit** on Draft and Active warnings. <span class="it2-added">Archived warnings can't be edited.</span>
2. <span class="it2-modified">Only `CLIENT_SERVICES` users see **Delete** (on drafts) and **Archive** (on active alerts).</span>
3. <span class="it2-modified">Both endpoints (`/fares/alerts/*/delete` and `/fares/alerts/*/archive`) are restricted to `CLIENT_SERVICES` in `SecurityConfig`, so hiding the buttons isn't the only protection. An `OPERATOR` who sends the request directly gets 403.</span>
4. Delete and Archive ask "Are you sure?" first.
5. Edits follow the same rules as Story 4.2.
6. <span class="it2-added">If a live alert already has a pending draft, **Edit** opens that draft instead of the old live values.</span>
7. <span class="it2-added">Opening a warning that doesn't exist, or an archived one, goes back to the list with an error message.</span>
8. <span class="it2-added">**Make active** only works on drafts. Trying it on an active alert shows an error and changes nothing.</span>

#### Test Scenarios

- **Manual (Success):** As `operator`, change a draft's message and save. Check that the list shows the new text. As `admin`, delete a draft and confirm. Check that it's gone. <span class="it2-added">Edit an active alert, save, then click **Make active** on the copy. Check that the copy is Active and the old alert is Archived.</span>
- **Manual (Failure / Edge Case):** As `operator`, check that there are no Delete or Archive buttons, and that sending the delete request directly returns 403. Open `/fares/alerts/9999/edit` and check that you're sent back to the list with "That alert no longer exists."
- **Automated:** <span class="it2-modified">`AlertControllerTests`: `operatorCannotDelete` (403, the alert still exists), `clientServicesCanDeleteDraft`, `clientServicesCanArchiveActiveAlert`, `makeActiveTurnsDraftActive`, `activatingReplacementDraftArchivesOldAlert`, and `activatingActiveAlertShowsError`.</span>

---

### Story 4.4: Configurable Alert Schedule (Days, Hours, Holidays)

- **GitHub Issue Title:** `[Alerts] Show When the Ticket Becomes Valid` (#58)

- **Iteration:** <span class="it2-modified">`3` (Moved from Iteration 2)</span>

- **Story Points:** <span class="it2-modified">`5` (was 3, scope grew after client feedback)</span>

- **Status:** <span class="it3-added">Done (Iteration 3). The client has not yet confirmed the AM/PM service hours from the sheet, so operators type the hours per alert instead of us hard-coding them.</span>

- **Story Description:** <span class="it2-modified">As an operator, I want to choose exactly when a warning shows (days of the week, service hours, and holidays), so that riders who buy a ticket they can't use right now are always told when it will work, without the sale being blocked.</span>

- **Actors / Personas:** Riders see the result. Authenticated Operator (`OPERATOR`) and Caracal Administrator (`CLIENT_SERVICES`) set up the schedule.

- **Preconditions & Triggers:**
  - *Precondition:* The user is creating or editing a warning (Story 4.2 form).
  - *Trigger:* A rider picks a ticket on a day or at a time that matches the warning's schedule.

- **Actions / Postconditions:**
  - *Action:* <span class="it2-modified">The "Weekends" trigger is replaced by a **When to show** section: day-of-week checkboxes (with Weekends and Weekdays presets), a service-hours range, a "show on holidays" option, and the existing start date.</span>
  - *Postcondition:* The warning shows whenever any rule matches. The rider can still buy. The message names the next time the ticket is valid, for example "Valid Monday", "Next ferry 6:00 AM", or "Valid from December 1".

#### Acceptance Criteria

1. <span class="it2-modified">**Days:** The operator ticks the days a route does not run. A route that runs Monday, Wednesday, and Friday shows the warning on Tuesday, Thursday, Saturday, and Sunday.</span> <span class="it3-added">Weekends, Weekdays and Clear shortcuts set the boxes. A new alert starts with Saturday and Sunday ticked.</span>
2. **Service hours:** Outside the route's service hours, the warning names the next departure time. <span class="it3-added">Before the first departure it says "Next service 6:00 AM"; after the last one it names the next running day too ("Next service Monday 6:00 AM").</span>
3. <span class="it2-added">**Holidays:** The warning shows on holidays from the tenant's holiday list (one-time and recurring dates).</span> <span class="it3-added">(Story 4.7)</span>
4. **Before the start date:** Before the start date, the warning names that date ("Valid from December 1").
5. <span class="it2-added">The warning never blocks the purchase. The rider can always continue and buy the ticket for later.</span>
6. When the ticket is usable right now, no warning shows.
7. All checks use the terminal's time zone (`America/New_York`), not the server's.
8. If a route has no service hours saved yet, the plain warning still shows, just without a time.
9. <span class="it3-added">The schedule is checked when saving: at least one rule is required ("Choose at least one rule for when this alert shows."), a route can't be closed every day, both service hours or neither must be filled, hours must end after they start, and the end date can't be before the start date.</span>

#### Test Scenarios

- **Manual (Success):** Set a route to run Monday, Wednesday, and Friday. Check on a Tuesday that the warning says "Not scheduled today. Your ticket is valid Wednesday." Check the December promo ticket on Oct 30 and check that it says "Valid from December 1". <span class="it3-added">Use the **Test a date and time** box on the form (Story 4.8) to check these without waiting for the day.</span>
- **Manual (Failure / Edge Case):** Check a route with no service hours saved and check that the plain warning shows without a time. Check Sunday at 11:59 PM New York time and check that the warning still shows, even though it's already Monday on the server's UTC clock. <span class="it2-added">Save a schedule with no days, hours, holidays, or start date and check that "Choose at least one rule for when this alert shows." appears.</span>
- **Automated:** <span class="it3-modified">`AlertScheduleTest` (JUnit, no Spring): `fridayNightNamesNextServiceDayAndTime`, `saturdayAndSundayNameMonday` (includes Sunday 11:59 PM), `mondayMorningBeforeServiceNamesFirstDeparture`, `wednesdayAfternoonInServiceShowsNoAlert`, `tuesdayOnMonWedFriRouteNamesWednesday`, `recurringChristmasHolidayShows`, `beforePromoStartNamesStartDate`, `oldOutsideHoursAlertWithNoHoursShowsPlainWarning`, `oldWeekendsAlertBecomesClosedSaturdayAndSunday`, `emptyScheduleIsRejected`, `badSchedulesAreRejected`. `AlertScheduleControllerTests`: `scheduleFieldsAreSaved`, `scheduleWithNoRulesIsRejected`, `formShowsDayBoxesAndPreview`.</span>

---

### Story 4.5: Clear Button Labels on the Warning Popup

- **GitHub Issue Title:** `[Alerts] Clear Button Labels on the Warning Popup` (#59)

- **Iteration:** <span class="it2-modified">`2`, finished in `3`</span>

- **Story Points:** `2`

- **Status:** <span class="it3-added">Done (Iteration 3). Labels are per tenant language, with suggestions and defaults.</span>

- **Story Description:** As an operator, I want to replace the generic "Confirm" and "Dismiss" buttons with clearer labels, so that riders know what each button does.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* The user is creating or editing a warning.
  - *Trigger:* The user types in the button label fields.

- **Actions / Postconditions:**
  - *Action:* The user sets a continue label and a cancel label, each in English and Spanish.
  - *Postcondition:* The labels are saved with the warning.

#### Acceptance Criteria

1. Each warning has a continue label and a cancel label, in English and Spanish. <span class="it2-added">(Done)</span>
2. Labels are 20 characters or fewer so they fit on the TVM button. <span class="it2-added">(Done)</span>
3. The form suggests a continue label based on the warning type: "Buy for [Day]" for day and service-hour warnings, and "Buy now" for promo warnings. <span class="it3-added">(Done. Clicking the suggestion fills every language that has one and selects the [Day] part to type over. Saving with a bracket still in a label shows "Replace the placeholder in brackets, like [Day], in the button label before saving.")</span>
4. Blank labels fall back to "Continue" / "Continuar" and "Cancel" / "Cancelar". <span class="it3-added">(Done, also French and Chinese; other languages fall back to English. The default shows in grey in each empty box.)</span>

#### Test Scenarios

- **Manual (Success):** Create an alert with "Buy for Monday" and "Comprar para el lunes" as the continue labels. Edit it and check that the labels are still filled in.
- **Manual (Failure / Edge Case):** Enter a label longer than 20 characters and check that the box stops at 20. Sending a longer label directly shows "Label must be 20 characters or fewer."
- **Automated:** Label length is checked in `AlertService.save()`. <span class="it3-added">`AlertControllerTests`: `blankLabelsFallBackToDefaults`, `typedLabelsAreKept`, `suggestedLabelMatchesTrigger`, `formOffersSuggestionForEachTrigger`. `AlertScheduleTest`: `promoOnlyRulesSuggestBuyNow`.</span>

---

<span class="it2-removed">~~Story 4.6: Live TVM Preview (Removed per client feedback. The client asked us to drop the TVM kiosk canvas, so issue #60 (3 points) is closed and the preview code was removed in PR #100.)~~</span>

---

::: {.it3-added}
### Story 4.7: Tenant Holiday Calendar

- **GitHub Issue Title:** `[Alerts] Tenant Holiday Calendar`

- **Iteration:** `3` (new, from the Nov 16 client feedback)

- **Story Points:** `2`

- **Status:** Done

- **Story Description:** As an operator, I want to enter each holiday once for my client, so that every alert with "Show on holidays" ticked picks it up without being edited.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* A tenant is selected in the navbar.
  - *Trigger:* The user clicks **Holidays** on the Service Alerts page (`/fares/alerts/holidays`).

- **Actions / Postconditions:**
  - *Action:* The user enters a date and a name, and ticks **Every year** for recurring holidays like Christmas.
  - *Postcondition:* The holiday is saved in `tenant_holidays` with who added it. Alerts with "Show on holidays" show on that date (every year if recurring).

#### Acceptance Criteria

1. Each tenant has its own list. Holidays added under NY Waterway don't affect Metra.
2. A one-time holiday (Nov 26, 2026) matches that date only. A recurring one (Dec 25) matches the same day every year.
3. A name (60 characters or fewer) and a valid date are required.
4. The same date can't be added twice, including a recurring holiday on the same day as a one-time one.
5. Removing a holiday asks for confirmation, and alerts stop showing on that date right away.

#### Test Scenarios

- **Manual (Success):** Add "Christmas Day", Dec 25, Every year. Make an alert with only "Show on holidays" ticked, then type Dec 25, 2027 into the form's test box and check that it says "Alert shows: Holiday".
- **Manual (Failure / Edge Case):** Add Dec 25 again and check for "That date is already on the holiday list." Submit with a blank name and check for "Give the holiday a name."
- **Automated:** `AlertScheduleControllerTests`: `holidaysCanBeAddedAndRemoved`, `duplicateOrBlankHolidayIsRejected`. `AlertScheduleTest`: `recurringChristmasHolidayShows`.

---

### Story 4.8: "When Will This Show?" Preview

- **GitHub Issue Title:** `[Alerts] When Will This Show Preview`

- **Iteration:** `3` (new, from the Nov 16 client feedback)

- **Story Points:** `2`

- **Status:** Done

- **Story Description:** As an operator, I want to see the days an alert will show before I make it active, and test a specific date and time, so that I can catch a wrong schedule before riders see it.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* The user is creating or editing an alert.
  - *Trigger:* The user changes any field in **When it shows**, or types a date and time into the test box.

- **Actions / Postconditions:**
  - *Action:* The form sends its current, unsaved schedule to `POST /fares/alerts/preview`, which runs the same check riders get.
  - *Postcondition:* The **When will this show?** card shows the next 14 days in New York time: red for all day, yellow for outside service hours only, grey for no alert. The test box says whether the alert shows at that moment, why, and when the ticket is valid.

#### Acceptance Criteria

1. The preview updates as soon as a schedule field changes, without saving.
2. It uses the same code as the real check (`AlertSchedule.check`), so the preview and riders can't disagree.
3. Schedule problems (for example hours that end before they start) show under the preview straight away.
4. Holidays from Story 4.7 are included.

#### Test Scenarios

- **Manual (Success):** Tick Saturday and Sunday. Check that the two weekend days in the grid are red. Type next Saturday 10:00 AM into the test box and check for "Alert shows: Not scheduled on Saturday. Valid Monday."
- **Manual (Failure / Edge Case):** Untick every day and clear the hours. Check that "Choose at least one rule for when this alert shows." appears under the preview.
- **Automated:** `AlertScheduleControllerTests`: `previewReturnsFourteenDaysAndTestResult`, `previewReportsScheduleErrors`. `AlertScheduleTest`: `previewCoversFourteenDays`.

---

### Story 4.9: Archived Alerts and Copy as Draft

- **GitHub Issue Title:** `[Alerts] Archived Alerts and Copy as Draft`

- **Iteration:** `3` (new, from the Nov 16 client feedback)

- **Story Points:** `2`

- **Status:** Done

- **Story Description:** As an operator, I want to see archived alerts with who archived them and what replaced them, and reuse one as a new draft, so that a seasonal warning doesn't have to be typed again.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* The tenant has at least one archived alert.
  - *Trigger:* The user opens the **Archived** tab and clicks **Copy as draft**.

- **Actions / Postconditions:**
  - *Action:* The archived row shows who archived it, the date, and "Replaced by #N" if an edit replaced it. **Copy as draft** copies the wording, routes, ticket and schedule into a new draft.
  - *Postcondition:* A new, separate draft opens in the edit form. The archived alert is not changed.

#### Acceptance Criteria

1. The list has All, Drafts, Active and Archived tabs. The tab keeps the search and station filter.
2. Archived rows show "By <email>", the archive date, and "Replaced by #N" when another alert replaced it.
3. **Copy as draft** makes a new draft that does not replace anything, so making it active doesn't archive anything else.
4. Archived alerts still can't be edited directly.

#### Test Scenarios

- **Manual (Success):** Archive an alert, open the Archived tab, click **Copy as draft**, change the date and save. Check that the archived alert is still there unchanged.
- **Manual (Failure / Edge Case):** Post to `/fares/alerts/9999/copy` and check for "That alert no longer exists."
- **Automated:** `AlertScheduleControllerTests`: `archivedTabShowsWhoArchivedAndWhatReplacedIt`, `copyAsDraftMakesANewSeparateDraft`.

---

### Story 4.10: Change Review and History

- **GitHub Issue Title:** `[Alerts] Change Review and History`

- **Iteration:** `3` (new, from the Nov 16 client feedback)

- **Story Points:** `2`

- **Status:** Done

- **Story Description:** As an administrator, I want to see the old and new version side by side before an edit of a live alert goes live, and a history of every version, so that I know exactly what riders will see change and who changed it.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* A live alert has been edited, so a draft with `replaces_alert_id` exists.
  - *Trigger:* The user clicks **Review changes** on the draft (or **Details** on any alert).

- **Actions / Postconditions:**
  - *Action:* The details page (`/fares/alerts/{id}/details`) shows a table of every field (message, buttons per language, when it shows, ticket, routes added and removed), with changed rows highlighted, and a **Make active and archive #N** button.
  - *Postcondition:* The history card lists every version of the alert: created, last edited, made active and archived, each with who and when (New York time), linked to that version.

#### Acceptance Criteria

1. A draft that replaces a live alert can't be made active straight from the list; the list shows **Review changes** instead, so the comparison is always seen first.
2. Changed fields are highlighted. Route changes list what was added and removed (first five, then "and N more").
3. The history follows the whole chain, both older versions and newer ones that replaced this alert.
4. Opening the details of an alert that doesn't exist goes back to the list with an error.

#### Test Scenarios

- **Manual (Success):** Make an alert active, edit its message, then click **Review changes**. Check that the message row is highlighted with the old and new text, and the history shows "Created", "Made active" and "Created as an edit of #N".
- **Manual (Failure / Edge Case):** Open `/fares/alerts/9999/details` and check that you're sent back to the list.
- **Automated:** `AlertScheduleControllerTests`: `replacementDraftShowsChangesAndHistory`, `detailsForMissingAlertRedirects`.

---

### Story 4.11: End Date and "Showing Now" View

- **GitHub Issue Title:** `[Alerts] End Date and Showing Now View`

- **Iteration:** `3` (new, from the Nov 16 client feedback)

- **Story Points:** `2`

- **Status:** Done

- **Story Description:** As an operator, I want alerts to stop on their own after an end date, and one page that lists which alerts riders see right now on each route, so that old warnings don't linger and I can answer "what is the rider seeing?" in one look.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* A tenant is selected.
  - *Trigger:* The user sets an **End date** on the form, or clicks **Showing now** on the Service Alerts page.

- **Actions / Postconditions:**
  - *Action:* `/fares/alerts/now` checks every active alert against the current New York time.
  - *Postcondition:* A table lists each route with an alert showing now, the alert, why it shows, and when the ticket is valid. Active alerts past their end date show an **Ended** badge in the list and no longer show to riders.

#### Acceptance Criteria

1. After its end date an alert stops showing, without anyone archiving it.
2. Drafts and archived alerts never appear on "Showing now".
3. If nothing is showing, the page says riders can buy without a warning.
4. The page states the time and time zone it checked.

#### Test Scenarios

- **Manual (Success):** Make an alert active that is closed on today's day. Open **Showing now** and check that its routes are listed with today's reason.
- **Manual (Failure / Edge Case):** Make an alert active with an end date in the past and check that it has an **Ended** badge and is not on "Showing now".
- **Automated:** `AlertScheduleControllerTests`: `showingNowListsActiveAlertsThatMatchNow`, `endedAlertIsMarkedInList`. `AlertScheduleTest`: `alertStopsAfterEndDate`.

---

### Story 4.12: Live Routes, Tickets and Languages from Caracal

- **GitHub Issue Title:** `[Alerts] Real Routes and Languages`

- **Iteration:** `3`

- **Story Points:** `3`

- **Status:** Done (PR #128)

- **Story Description:** As an operator, I want the alert form to use my client's real stations, tickets and languages from Caracal, so that alerts match what riders actually pick at the machine.

- **Actors / Personas:** Authenticated Operator (`OPERATOR`), Caracal Administrator (`CLIENT_SERVICES`)

- **Preconditions & Triggers:**
  - *Precondition:* A tenant is selected and the Caracal API is reachable.
  - *Trigger:* The user opens the alert form.

- **Actions / Postconditions:**
  - *Action:* The form calls Caracal `site-list`, `product-list` and `tenant-get` (as `X-Actor: system`) through `FareService`.
  - *Postcondition:* Routes are grouped by origin with select-all per origin and overall (up to 500 routes). The ticket dropdown lists the tenant's tickets. One message box shows per language in the tenant's `supportedLocales`.

#### Acceptance Criteria

1. Unknown site codes or tickets are rejected on save. A retired ticket already saved on the alert stays selectable.
2. If Caracal is down, the form still opens and says routes could not be loaded; saving says the catalog isn't available.
3. The tenant's main language must have a message. Wording in a language the tenant no longer lists is kept, not wiped.
4. A form opened under one client can't be saved under another (if the client is switched in another tab).

#### Test Scenarios

- **Manual (Success):** Switch to Metra and open **New alert**. Check for English, Spanish, Polish and Chinese boxes and Metra's stations.
- **Manual (Failure / Edge Case):** Stop the Caracal API and open the form. Check for the "Routes could not be loaded from Caracal" warning.
- **Automated:** `AlertControllerTests`: `formListsCaracalRoutesAndTickets`, `formOffersSelectAllForEveryOriginAndOverall`, `caracalDownShowsRouteWarning`, `ticketListFailureStillShowsWarning`, `retiredTicketStaysSelectableAndSavesOnEdit`, `spanishFieldsShowForSpanishTenant`, `englishOnlyTenantHidesSpanishButKeepsSavedText`, `saveIsRefusedWhenClientChangedSinceFormOpened`. `AlertServiceCatalogTest` (12 tests).
:::

---

::: {.it2-added}
### How Alerts Are Stored

Every alert is one row in `service_notices`, and its routes are rows in `service_notice_routes`. Archived is a value in the `status` column, so archived alerts keep their full text and history.

| Action in the app | What changes in the database |
|---|---|
| Save draft | New row with `status = DRAFT`, `created_by`, `created_at`, plus one route row per ticked route |
| Edit a draft | Same row updated (text, routes, `updated_by`, `updated_at`) |
| Edit an active alert | New `DRAFT` row with `replaces_alert_id` pointing at the active one. The active row is not touched. |
| Make active | Row set to `ACTIVE` with `published_by` and `published_at`. If it replaces an alert, the old row is set to `ARCHIVED` (`archived_by`, `archived_at`) in the same transaction. |
| Archive | Row set to `ARCHIVED` with `archived_by` and `archived_at`. The row is kept. |
| Delete (drafts only) | Row and its route rows are removed |
| <span class="it3-added">Save the schedule (4.4, 4.11)</span> | <span class="it3-added">`service_start`, `service_end`, `show_on_holidays`, `start_date`, `end_date` on the row, plus one `service_notice_closed_days` row per ticked day. `trigger_type` is still filled for old reports.</span> |
| <span class="it3-added">Wording per language (4.12)</span> | <span class="it3-added">One `service_notice_texts` row per language (`language`, `message`, `confirm_label`, `dismiss_label`). `message_en` keeps the main language's message for search.</span> |
| <span class="it3-added">Add a holiday (4.7)</span> | <span class="it3-added">New `tenant_holidays` row (`tenant_code`, `holiday_date`, `recurring`, `name`, `created_by`)</span> |
| <span class="it3-added">Copy as draft (4.9)</span> | <span class="it3-added">New `DRAFT` row with the same text, routes and schedule, and no `replaces_alert_id`</span> |
:::

---

### Iteration 2 Progress (Story Points)

| Story | Points | Planned for | Status |
|---|---|---|---|
| 4.1 View Warning Messages | 2 | Iteration 1 | <span class="it2-modified">Done in Iteration 2</span> |
| 4.2 Create a Bilingual Warning | 3 | Iteration 1 | <span class="it2-modified">Done in Iteration 2</span> |
| 4.3 Edit, Delete, or Archive a Warning | 2 | Iteration 2 | <span class="it2-added">Done</span> |
| 4.4 Configurable Alert Schedule | <span class="it2-modified">5</span> | Iteration 2 | <span class="it2-modified">Moved to Iteration 3</span> |
| 4.5 Clear Button Labels | 2 | Iteration 2 | <span class="it2-modified">Partly done, rest in Iteration 3</span> |
| <span class="it2-removed">~~4.6 Live TVM Preview~~</span> | <span class="it2-removed">~~3~~</span> | Iteration 2 | <span class="it2-removed">Removed at client request</span> |

<span class="it2-added">Iteration 1 planned 5 points (4.1 and 4.2) and finished 0, because the TVM preview took that iteration's time before the client dropped it. Iteration 2 finished all 7 points of 4.1, 4.2, and 4.3, plus part of 4.5. Story 4.4 (5 points) and the rest of 4.5 move to Iteration 3, along with the new stories from client feedback listed in Future Iterations.</span>

---

::: {.it3-added}
### Iteration 3 Progress and Velocity (Story Points)

| Story | Points | Status |
|---|---|---|
| 4.4 Configurable Alert Schedule | 5 | Done |
| 4.5 Clear Button Labels (rest) | 1 | Done |
| 4.7 Tenant Holiday Calendar | 2 | Done |
| 4.8 "When Will This Show?" Preview | 2 | Done |
| 4.9 Archived Alerts and Copy as Draft | 2 | Done |
| 4.10 Change Review and History | 2 | Done |
| 4.11 End Date and "Showing Now" View | 2 | Done |
| 4.12 Live Routes, Tickets and Languages | 3 | Done |
| **Total** | **19** | **19 of 19 done** |

**Velocity across the project:** Iteration 1 finished 0 of 5 planned points, Iteration 2 finished 7 points (plus part of 4.5), and Iteration 3 finished 19 points. The Iteration 1 points were lost to the TVM preview the client later dropped. Iteration 2 set up the data model and the draft/active/archived lifecycle, which made Iteration 3 faster: every new story reuses the same `ServiceAlert` row and the same schedule check (`AlertSchedule`), so the preview, "Showing now" and the rider check can't disagree. Most of Iteration 3's time went into Story 4.4 and into moving the form from hard-coded English/Spanish and sample routes to live Caracal data (4.12), including fixing the 403 errors from live Caracal by sending read calls as `X-Actor: system`.

**What we would do next:** read each terminal's time zone from Caracal's site list instead of using New York for every tenant (Metra is in Chicago), list only routes Caracal actually serves once the route lookup from Epic 2 is merged, send active alerts to the TVM through a Caracal endpoint if Caracal adds one, and confirm the real service hours and message length limits with the client.
:::

#### UI Mockups <span class="it2-modified">(Updated for Iteration 2)</span>

**Alerts list (Stories 4.1 and 4.3)**

```text
+------------------------------------------------------------------------------------+
| Fare Config      |  Tenant: [NY Waterway v]                                        |
|------------------|-----------------------------------------------------------------|
| Fare Grid        |  Service Alerts                                    [+ New alert]|
| Availability     |  [Search message text   ] [All statuses v] [All routes v] [Filter]
| > Service Alerts |                                                                 |
| Review & Publish |  Message           Routes             Ticket   Trigger  ES  Status
|                  |  ---------------------------------------------------------------|
|                  |  No weekend serv.. PIER11 → HOB14ST   All      Weekends ok  Active
|                  |                                                  [Edit] [Archive*]
|                  |  Promo valid fr..  EDGEWTR → MIDTOWN  PROMO_D  Before   Missing Draft
|                  |                         Dec 1, 2026 [Edit] [Make active] [Delete*]
|                  |                                                                 |
|                  |  * Only Client Services sees Delete and Archive                 |
+------------------------------------------------------------------------------------+
```

**Alert form (Stories 4.2 and 4.5)**

```text
+-------------------------------------------------+  +------------------------------+
| New alert                                       |  | When it shows                |
| Saving stores a draft.                          |  | Trigger    [Weekends       v]|
|                                                 |  | Start date [mm/dd/yyyy     ] |
| English message *                               |  | Ticket code [blank = all   ] |
| [This route does not run on weekends.       ]   |  +------------------------------+
|                                     36 / 200    |  | Routes *                     |
| Spanish message                                 |  | PIER11                       |
| [Esta ruta no opera los fines de semana.    ]   |  |  [x] PIER11 to HOB14ST       |
|                                     39 / 200    |  | HOB14ST                      |
| Continue (EN) [Buy for Monday] (ES) [Comprar..] |  |  [ ] HOB14ST to PIER11       |
| Cancel   (EN) [Cancel        ] (ES) [Cancelar] |  +------------------------------+
|                                                 |
| [Save draft] [Cancel]                           |
+-------------------------------------------------+
```

::: {.it2-added}
**"When it shows" section as built (Stories 4.4, 4.8, 4.11)** <span class="it3-modified">(Iteration 3)</span>

```text
+--------------------------------------------------+
| When it shows                                    |
| Route does not run on:                           |
|  [ ] Mon [x] Tue [ ] Wed [x] Thu [ ] Fri          |
|  [x] Sat [x] Sun     Weekends  Weekdays  Clear    |
| Service hours: [06:00 AM] to [09:30 PM]          |
| [x] Show on holidays   (Holiday list)            |
| Start date [mm/dd/yyyy]  End date [mm/dd/yyyy]   |
+--------------------------------------------------+
| When will this show?                             |
| [Sun 11/29][Mon 11/30][Tue 12/1] ... 14 days     |
|  red = all day  yellow = outside hours  grey = no|
| Test a date and time [12/05/2026 10:00 AM]       |
| Alert shows: Not scheduled on Saturday.          |
| Valid Monday.                                    |
+--------------------------------------------------+
```
:::

---

::: {.it3-added}
## Known Bugs, Architectural Limitations & Future Backlog

### Known Bugs

| Bug | Effect | Suggested fix |
|---|---|---|
| Every station pair is listed as a route | The route list on the alert form includes station pairs that have no service, so an operator can attach an alert to a route that does not exist. | Show only served routes, using the rate-table lookup the fare grid already does. |
| Tenant switcher text on the holiday page | The top bar reads "Switchable in Fare / Alert Views" on `/fares/alerts/holidays`, although the page works per tenant. | Add `HolidayController` to the controllers listed in `tenant/controller/TenantSwitcherAdvice.java`. |

### Architectural Limitations

| Limitation | Effect | Suggested resolution |
|---|---|---|
| Alerts are not delivered to ticket machines | Alerts are managed and stored in this application's PostgreSQL database, but Caracal has no endpoint to receive them, so riders do not see them yet. | Publish active alerts with the catalog once Caracal provides an endpoint. |
| One time zone for every tenant | Every schedule check uses `America/New_York`, including for Metra (Chicago). | Read each terminal's time zone from Caracal's site data. |
| Ended alerts stay Active | An alert past its end date stops showing and is marked "Ended", but its status stays Active until someone archives it. | Archive ended alerts automatically with a daily scheduled job. |
| Limits are estimates | The 200 character message limit, the 20 character button limit and the default service hours have not been confirmed against a real TVM screen. Some Spanish labels, such as "Comprar para miércoles", go over 20 characters. | Confirm with NY Waterway and adjust `AlertLimits`. |

### Future Backlog

1. Deliver active alerts to ticket machines when Caracal provides an endpoint.
2. Use each terminal's own time zone.
3. List only routes Caracal serves.
4. Archive ended alerts automatically.
5. Confirm message and button limits, and real service hours, with NY Waterway.
:::
