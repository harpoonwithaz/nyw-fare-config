package ca.sfu.cmpt276.nywfareconfig.alert.service;

import ca.sfu.cmpt276.nywfareconfig.alert.dto.AlertForm;
import ca.sfu.cmpt276.nywfareconfig.alert.model.ServiceAlert;
import ca.sfu.cmpt276.nywfareconfig.alert.model.TriggerType;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

// When an alert shows (Stories 4.4, 4.7, 4.8, 4.11). The alert shows when any rule matches; it never blocks
// the sale, it only tells the rider when the ticket can be used.
public final class AlertSchedule {

    // All checks use the terminal's time zone, not the server's (Story 4.4, criterion 7).
    // ponytail: one zone for every tenant; read it from Caracal's site timezone if a tenant outside New York needs it
    public static final ZoneId ZONE = ZoneId.of("America/New_York");
    public static final int PREVIEW_DAYS = 14;

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH);
    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    public enum DayStatus {
        ALL_DAY, PART_DAY, NONE
    }

    // plainAlways: alerts saved with the old "Outside service hours" trigger and no hours, which always show
    public record Rules(Set<DayOfWeek> closedDays, LocalTime serviceStart, LocalTime serviceEnd, boolean holidays,
            LocalDate startDate, LocalDate endDate, boolean plainAlways) {

        public boolean isEmpty() {
            return closedDays.isEmpty() && serviceStart == null && !holidays && startDate == null && !plainAlways;
        }

        // Kept in the old trigger_type column and used to pick the suggested continue label (Story 4.5)
        public TriggerType trigger() {
            if (serviceStart != null) {
                return TriggerType.OUTSIDE_SERVICE_HOURS;
            }
            if (startDate != null && closedDays.isEmpty() && !holidays) {
                return TriggerType.BEFORE_START_DATE;
            }
            return TriggerType.WEEKENDS;
        }
    }

    // shows: the rider sees the alert; reason: which rule matched; validNote: when the ticket works, if known
    public record Check(boolean shows, String reason, String validNote) {
    }

    public record PreviewDay(LocalDate date, String label, DayStatus status) {
    }

    private AlertSchedule() {
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(ZONE);
    }

    public static Rules of(ServiceAlert alert) {
        Set<DayOfWeek> days = new TreeSet<>(alert.getClosedDays());
        boolean hasRules = !days.isEmpty() || alert.getServiceStart() != null || alert.isShowOnHolidays()
                || alert.getStartDate() != null;
        boolean plainAlways = false;
        // Alerts saved before Story 4.4 only have a trigger
        if (!hasRules && alert.getTriggerType() == TriggerType.WEEKENDS) {
            days.addAll(EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY));
        } else if (!hasRules && alert.getTriggerType() == TriggerType.OUTSIDE_SERVICE_HOURS) {
            plainAlways = true;
        }
        return new Rules(days, alert.getServiceStart(), alert.getServiceEnd(), alert.isShowOnHolidays(),
                alert.getStartDate(), alert.getEndDate(), plainAlways);
    }

    public static void apply(ServiceAlert target, Rules rules) {
        target.setTriggerType(rules.trigger());
        target.setClosedDays(rules.closedDays());
        target.setServiceHours(rules.serviceStart(), rules.serviceEnd());
        target.setShowOnHolidays(rules.holidays());
        target.setStartDate(rules.startDate());
        target.setEndDate(rules.endDate());
    }

    // Reads and checks the "When to show" fields of the form; problems go into errors
    public static Rules parse(AlertForm form, List<String> errors) {
        Set<DayOfWeek> days = new TreeSet<>();
        if (form.getClosedDays() != null) {
            form.getClosedDays().stream().filter(day -> day != null).forEach(days::add);
        }
        if (days.size() == DayOfWeek.values().length) {
            errors.add("A route can't be closed every day. Untick at least one day.");
        }

        LocalTime start = parseTime(form.getServiceStart(), errors);
        LocalTime end = parseTime(form.getServiceEnd(), errors);
        if ((start == null) != (end == null)) {
            errors.add("Enter both service hours, or leave both blank.");
            start = null;
            end = null;
        } else if (start != null && !start.isBefore(end)) {
            errors.add("Service hours must end after they start.");
        }

        LocalDate startDate = parseDate(form.getStartDate(), "start", errors);
        LocalDate endDate = parseDate(form.getEndDate(), "end", errors);
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            errors.add("End date must be on or after the start date.");
        }

        Rules rules = new Rules(days, start, end, form.isShowOnHolidays(), startDate, endDate, false);
        if (rules.isEmpty()) {
            errors.add("Choose at least one rule for when this alert shows.");
        }
        return rules;
    }

    public static Check check(Rules rules, LocalDateTime at, Predicate<LocalDate> isHoliday) {
        LocalDate day = at.toLocalDate();
        LocalTime time = at.toLocalTime();
        if (rules.endDate() != null && day.isAfter(rules.endDate())) {
            return new Check(false, "Ended " + rules.endDate().format(FULL_DATE), null);
        }
        if (rules.startDate() != null && day.isBefore(rules.startDate())) {
            return new Check(true, "Before the start date", "Valid from " + rules.startDate().format(DATE));
        }
        if (rules.holidays() && isHoliday.test(day)) {
            return new Check(true, "Holiday", validOn(rules, day, isHoliday));
        }
        if (rules.closedDays().contains(day.getDayOfWeek())) {
            return new Check(true, "Not scheduled on " + dayName(day), validOn(rules, day, isHoliday));
        }
        if (rules.serviceStart() != null) {
            if (time.isBefore(rules.serviceStart())) {
                return new Check(true, "Before service hours", "Next service " + rules.serviceStart().format(TIME));
            }
            if (!time.isBefore(rules.serviceEnd())) {
                LocalDate next = nextOpenDay(rules, day, isHoliday);
                String when = next == null ? "" : label(day, next) + " ";
                return new Check(true, "After service hours", "Next service " + when + rules.serviceStart().format(TIME));
            }
        }
        if (rules.plainAlways()) {
            return new Check(true, "Outside service hours", null);
        }
        return new Check(false, "Ticket can be used now", null);
    }

    public static DayStatus dayStatus(Rules rules, LocalDate day, Predicate<LocalDate> isHoliday) {
        if (rules.endDate() != null && day.isAfter(rules.endDate())) {
            return DayStatus.NONE;
        }
        if ((rules.startDate() != null && day.isBefore(rules.startDate()))
                || (rules.holidays() && isHoliday.test(day))
                || rules.closedDays().contains(day.getDayOfWeek())
                || rules.plainAlways()) {
            return DayStatus.ALL_DAY;
        }
        return rules.serviceStart() != null ? DayStatus.PART_DAY : DayStatus.NONE;
    }

    // The next 14 days from today, for the preview on the form (Story 4.8)
    public static List<PreviewDay> preview(Rules rules, LocalDate from, Predicate<LocalDate> isHoliday) {
        List<PreviewDay> days = new ArrayList<>();
        for (int i = 0; i < PREVIEW_DAYS; i++) {
            LocalDate day = from.plusDays(i);
            String label = day.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " "
                    + day.getMonthValue() + "/" + day.getDayOfMonth();
            days.add(new PreviewDay(day, label, dayStatus(rules, day, isHoliday)));
        }
        return days;
    }

    // One line for the alert list, e.g. "Closed Sat, Sun · Outside 6:00 AM–9:30 PM · Holidays"
    public static String summary(Rules rules) {
        List<String> parts = new ArrayList<>();
        if (!rules.closedDays().isEmpty()) {
            parts.add("Closed " + String.join(", ", rules.closedDays().stream()
                    .map(day -> day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)).toList()));
        }
        if (rules.serviceStart() != null) {
            parts.add("Outside " + rules.serviceStart().format(TIME) + "–" + rules.serviceEnd().format(TIME));
        }
        if (rules.plainAlways()) {
            parts.add("Outside service hours");
        }
        if (rules.holidays()) {
            parts.add("Holidays");
        }
        if (rules.startDate() != null) {
            parts.add("Before " + rules.startDate().format(FULL_DATE));
        }
        if (rules.endDate() != null) {
            parts.add("Ends " + rules.endDate().format(FULL_DATE));
        }
        return String.join(" · ", parts);
    }

    // "Valid Wednesday" / "Valid from December 1" for the first day after this one when the route runs
    private static String validOn(Rules rules, LocalDate day, Predicate<LocalDate> isHoliday) {
        LocalDate next = nextOpenDay(rules, day, isHoliday);
        return next == null ? null : "Valid " + label(day, next);
    }

    private static LocalDate nextOpenDay(Rules rules, LocalDate day, Predicate<LocalDate> isHoliday) {
        for (int i = 1; i <= 366; i++) {
            LocalDate next = day.plusDays(i);
            boolean closed = rules.closedDays().contains(next.getDayOfWeek())
                    || (rules.holidays() && isHoliday.test(next))
                    || (rules.startDate() != null && next.isBefore(rules.startDate()));
            if (!closed) {
                return next;
            }
        }
        return null;
    }

    // Within a week the day name reads best ("Wednesday"); further out, the date ("from December 1")
    private static String label(LocalDate today, LocalDate next) {
        return next.isBefore(today.plusDays(7)) ? dayName(next) : "from " + next.format(DATE);
    }

    private static String dayName(LocalDate day) {
        return day.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }

    private static LocalTime parseTime(String raw, List<String> errors) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalTime.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            errors.add("Enter service hours as a time, like 06:00.");
            return null;
        }
    }

    private static LocalDate parseDate(String raw, String which, List<String> errors) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            errors.add("Enter a valid " + which + " date.");
            return null;
        }
    }
}
