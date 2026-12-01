package ca.sfu.cmpt276.nywfareconfig.alert.service;

import ca.sfu.cmpt276.nywfareconfig.alert.model.TenantHoliday;
import ca.sfu.cmpt276.nywfareconfig.alert.repository.TenantHolidayRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

// A tenant's holiday list, set once and used by every alert with "Show on holidays" ticked (Story 4.7)
@Service
public class HolidayService {

    public static final int NAME_MAX_LENGTH = 60;

    private final TenantHolidayRepository holidays;

    public HolidayService(TenantHolidayRepository holidays) {
        this.holidays = holidays;
    }

    public List<TenantHoliday> list(String tenantCode) {
        return tenantCode == null ? List.of() : holidays.findByTenantCodeOrderByDateAsc(tenantCode);
    }

    // Loaded once per check so a 14-day preview doesn't query the database 14 times
    public Predicate<LocalDate> calendar(String tenantCode) {
        List<TenantHoliday> all = list(tenantCode);
        return day -> all.stream().anyMatch(holiday -> holiday.matches(day));
    }

    @Transactional
    public List<String> add(String tenantCode, String rawDate, boolean recurring, String rawName, String actor) {
        List<String> errors = new ArrayList<>();
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty()) {
            errors.add("Give the holiday a name.");
        } else if (name.length() > NAME_MAX_LENGTH) {
            errors.add("Holiday name must be " + NAME_MAX_LENGTH + " characters or fewer.");
        }
        LocalDate date = parseDate(rawDate);
        if (date == null) {
            errors.add("Enter a valid date.");
        } else if (list(tenantCode).stream().anyMatch(existing -> existing.matches(date) || matchesSame(existing, date, recurring))) {
            errors.add("That date is already on the holiday list.");
        }
        if (errors.isEmpty()) {
            holidays.save(new TenantHoliday(tenantCode, date, recurring, name, actor));
        }
        return errors;
    }

    @Transactional
    public boolean delete(String tenantCode, Long id) {
        return holidays.findByIdAndTenantCode(id, tenantCode).map(holiday -> {
            holidays.delete(holiday);
            return true;
        }).orElse(false);
    }

    private static LocalDate parseDate(String raw) {
        try {
            return raw == null || raw.isBlank() ? null : LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    // A new recurring Dec 25 clashes with a saved one-time Dec 25 of any year
    private static boolean matchesSame(TenantHoliday existing, LocalDate date, boolean recurring) {
        return recurring && existing.getDate().getMonth() == date.getMonth()
                && existing.getDate().getDayOfMonth() == date.getDayOfMonth();
    }
}
