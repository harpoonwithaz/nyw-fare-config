package ca.sfu.cmpt276.nywfareconfig.alert.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import ca.sfu.cmpt276.nywfareconfig.alert.dto.AlertForm;
import ca.sfu.cmpt276.nywfareconfig.alert.model.ServiceAlert;
import ca.sfu.cmpt276.nywfareconfig.alert.model.TriggerType;
import ca.sfu.cmpt276.nywfareconfig.alert.service.AlertSchedule.Check;
import ca.sfu.cmpt276.nywfareconfig.alert.service.AlertSchedule.DayStatus;
import ca.sfu.cmpt276.nywfareconfig.alert.service.AlertSchedule.Rules;

// Story 4.4 test scenarios, plus holidays (4.7), preview (4.8) and end dates (4.11)
class AlertScheduleTest {

    private static final Predicate<LocalDate> NO_HOLIDAYS = day -> false;

    // Week of Nov 30, 2026: Monday Nov 30 ... Sunday Dec 6
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 30);
    private static final LocalDate TUESDAY = MONDAY.plusDays(1);
    private static final LocalDate WEDNESDAY = MONDAY.plusDays(2);
    private static final LocalDate FRIDAY = MONDAY.plusDays(4);
    private static final LocalDate SATURDAY = MONDAY.plusDays(5);
    private static final LocalDate SUNDAY = MONDAY.plusDays(6);

    private static Rules closedOn(Set<DayOfWeek> days) {
        return new Rules(days, null, null, false, null, null, false);
    }

    private static Rules weekendsWithHours() {
        return new Rules(EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), LocalTime.of(6, 0), LocalTime.of(21, 30),
                false, null, null, false);
    }

    @Test
    void datesAreTheWeekdaysTheTestsAssume() {
        assertEquals(DayOfWeek.MONDAY, MONDAY.getDayOfWeek());
        assertEquals(DayOfWeek.SUNDAY, SUNDAY.getDayOfWeek());
    }

    @Test
    void tuesdayOnMonWedFriRouteNamesWednesday() {
        Rules monWedFri = closedOn(EnumSet.of(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SATURDAY,
                DayOfWeek.SUNDAY));
        Check check = AlertSchedule.check(monWedFri, TUESDAY.atTime(10, 0), NO_HOLIDAYS);
        assertTrue(check.shows());
        assertEquals("Not scheduled on Tuesday", check.reason());
        assertEquals("Valid Wednesday", check.validNote());
        assertFalse(AlertSchedule.check(monWedFri, WEDNESDAY.atTime(10, 0), NO_HOLIDAYS).shows());
    }

    @Test
    void saturdayAndSundayNameMonday() {
        Rules rules = weekendsWithHours();
        assertEquals("Valid Monday", AlertSchedule.check(rules, SATURDAY.atTime(12, 0), NO_HOLIDAYS).validNote());
        // 11:59 PM Sunday New York time is still Sunday, even though UTC has already moved to Monday
        Check lateSunday = AlertSchedule.check(rules, SUNDAY.atTime(23, 59), NO_HOLIDAYS);
        assertTrue(lateSunday.shows());
        assertEquals("Valid Monday", lateSunday.validNote());
    }

    @Test
    void fridayNightNamesNextServiceDayAndTime() {
        Check check = AlertSchedule.check(weekendsWithHours(), FRIDAY.atTime(22, 0), NO_HOLIDAYS);
        assertTrue(check.shows());
        assertEquals("After service hours", check.reason());
        assertEquals("Next service Monday 6:00 AM", check.validNote());
    }

    @Test
    void mondayMorningBeforeServiceNamesFirstDeparture() {
        Check check = AlertSchedule.check(weekendsWithHours(), MONDAY.atTime(5, 0), NO_HOLIDAYS);
        assertTrue(check.shows());
        assertEquals("Next service 6:00 AM", check.validNote());
    }

    @Test
    void wednesdayAfternoonInServiceShowsNoAlert() {
        assertFalse(AlertSchedule.check(weekendsWithHours(), WEDNESDAY.atTime(13, 0), NO_HOLIDAYS).shows());
    }

    @Test
    void recurringChristmasHolidayShows() {
        Rules rules = new Rules(Set.of(), null, null, true, null, null, false);
        Predicate<LocalDate> christmas = day -> day.getMonthValue() == 12 && day.getDayOfMonth() == 25;
        Check check = AlertSchedule.check(rules, LocalDate.of(2027, 12, 25).atTime(9, 0), christmas);
        assertTrue(check.shows());
        assertEquals("Holiday", check.reason());
        assertFalse(AlertSchedule.check(rules, LocalDate.of(2027, 12, 24).atTime(9, 0), christmas).shows());
    }

    @Test
    void beforePromoStartNamesStartDate() {
        Rules promo = new Rules(Set.of(), null, null, false, LocalDate.of(2026, 12, 1), null, false);
        Check check = AlertSchedule.check(promo, LocalDateTime.of(2026, 10, 30, 12, 0), NO_HOLIDAYS);
        assertTrue(check.shows());
        assertEquals("Valid from December 1", check.validNote());
        assertFalse(AlertSchedule.check(promo, LocalDateTime.of(2026, 12, 1, 0, 0), NO_HOLIDAYS).shows());
    }

    @Test
    void oldOutsideHoursAlertWithNoHoursShowsPlainWarning() {
        ServiceAlert legacy = new ServiceAlert("NYW");
        legacy.setTriggerType(TriggerType.OUTSIDE_SERVICE_HOURS);
        Check check = AlertSchedule.check(AlertSchedule.of(legacy), WEDNESDAY.atTime(13, 0), NO_HOLIDAYS);
        assertTrue(check.shows());
        assertNull(check.validNote());
    }

    @Test
    void oldWeekendsAlertBecomesClosedSaturdayAndSunday() {
        ServiceAlert legacy = new ServiceAlert("NYW");
        legacy.setTriggerType(TriggerType.WEEKENDS);
        assertEquals(EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), AlertSchedule.of(legacy).closedDays());
    }

    @Test
    void alertStopsAfterEndDate() {
        Rules rules = new Rules(EnumSet.of(DayOfWeek.SATURDAY), null, null, false, null, FRIDAY, false);
        Check check = AlertSchedule.check(rules, SATURDAY.atTime(10, 0), NO_HOLIDAYS);
        assertFalse(check.shows());
        assertTrue(check.reason().startsWith("Ended"));
    }

    @Test
    void previewCoversFourteenDays() {
        List<AlertSchedule.PreviewDay> days = AlertSchedule.preview(weekendsWithHours(), MONDAY, NO_HOLIDAYS);
        assertEquals(14, days.size());
        assertEquals(DayStatus.PART_DAY, days.get(0).status());
        assertEquals(DayStatus.ALL_DAY, days.get(5).status());
        assertEquals("Sat 12/5", days.get(5).label());
    }

    @Test
    void summaryListsEveryRule() {
        assertEquals("Closed Sat, Sun · Outside 6:00 AM–9:30 PM", AlertSchedule.summary(weekendsWithHours()));
    }

    @Test
    void emptyScheduleIsRejected() {
        AlertForm form = new AlertForm();
        form.setClosedDays(new ArrayList<>());
        List<String> errors = new ArrayList<>();
        AlertSchedule.parse(form, errors);
        assertEquals(List.of("Choose at least one rule for when this alert shows."), errors);
    }

    @Test
    void badSchedulesAreRejected() {
        AlertForm form = new AlertForm();
        form.setClosedDays(new ArrayList<>(EnumSet.allOf(DayOfWeek.class)));
        form.setServiceStart("09:00");
        form.setStartDate("2026-12-10");
        form.setEndDate("2026-12-01");
        List<String> errors = new ArrayList<>();
        AlertSchedule.parse(form, errors);
        assertTrue(errors.contains("A route can't be closed every day. Untick at least one day."));
        assertTrue(errors.contains("Enter both service hours, or leave both blank."));
        assertTrue(errors.contains("End date must be on or after the start date."));

        AlertForm backwards = new AlertForm();
        backwards.setServiceStart("21:00");
        backwards.setServiceEnd("06:00");
        List<String> more = new ArrayList<>();
        AlertSchedule.parse(backwards, more);
        assertEquals(List.of("Service hours must end after they start."), more);
    }

    @Test
    void promoOnlyRulesSuggestBuyNow() {
        Rules promo = new Rules(Set.of(), null, null, false, LocalDate.of(2026, 12, 1), null, false);
        assertEquals(TriggerType.BEFORE_START_DATE, promo.trigger());
        assertEquals(TriggerType.OUTSIDE_SERVICE_HOURS, weekendsWithHours().trigger());
    }
}
