package ca.sfu.cmpt276.nywfareconfig.alert.service;

import ca.sfu.cmpt276.nywfareconfig.alert.dto.ChangeRow;
import ca.sfu.cmpt276.nywfareconfig.alert.dto.HistoryEvent;
import ca.sfu.cmpt276.nywfareconfig.alert.dto.ShowingRow;
import ca.sfu.cmpt276.nywfareconfig.alert.model.AlertStatus;
import ca.sfu.cmpt276.nywfareconfig.alert.model.AlertText;
import ca.sfu.cmpt276.nywfareconfig.alert.model.ServiceAlert;
import ca.sfu.cmpt276.nywfareconfig.alert.repository.ServiceAlertRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

// Looking back at alerts and ahead at when they show: copy as draft (4.9), history and change review (4.10),
// "showing now" (4.11) and the form preview (4.8)
@Service
public class AlertReviewService {

    private final ServiceAlertRepository alerts;
    private final HolidayService holidays;

    public AlertReviewService(ServiceAlertRepository alerts, HolidayService holidays) {
        this.alerts = alerts;
        this.holidays = holidays;
    }

    // Reuse any alert (usually an archived one) as a new, separate draft (Story 4.9). Returns the new id.
    @Transactional
    public Optional<Long> copyAsDraft(String tenantCode, Long id, String actor) {
        Optional<ServiceAlert> found = id == null ? Optional.empty() : alerts.findByIdAndTenantCode(id, tenantCode);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        ServiceAlert source = found.get();
        ServiceAlert copy = new ServiceAlert(tenantCode);
        copy.setRouteKeys(source.getRouteKeys());
        AlertSchedule.apply(copy, AlertSchedule.of(source));
        copy.setProductCode(source.getProductCode());
        copy.setPrimaryMessage(source.getPrimaryMessage());
        Map<String, AlertText> texts = new LinkedHashMap<>();
        source.getTexts().forEach((language, text) -> texts.put(language,
                new AlertText(text.getMessage(), text.getConfirmLabel(), text.getDismissLabel())));
        copy.setTexts(texts);
        copy.setStatus(AlertStatus.DRAFT);
        copy.setCreatedBy(actor);
        copy.setUpdatedBy(actor);
        return Optional.of(alerts.save(copy).getId());
    }

    // Archived or replaced alert id -> id of the alert that replaced it, for the list page
    public Map<Long, Long> replacedBy(List<ServiceAlert> all) {
        Map<Long, Long> map = new HashMap<>();
        for (ServiceAlert alert : all) {
            if (alert.getReplacesAlertId() != null) {
                map.put(alert.getReplacesAlertId(), alert.getId());
            }
        }
        return map;
    }

    // Every version of this alert (the ones it replaced and the ones that replaced it), oldest event first
    public List<HistoryEvent> history(String tenantCode, ServiceAlert alert) {
        List<ServiceAlert> versions = versions(tenantCode, alert);
        List<HistoryEvent> events = new ArrayList<>();
        for (ServiceAlert version : versions) {
            String created = version.getReplacesAlertId() == null
                    ? "Created" : "Created as an edit of #" + version.getReplacesAlertId();
            events.add(new HistoryEvent(version.getCreatedAt(), created, version.getCreatedBy(), version.getId()));
            if (version.getUpdatedAt() != null && !version.getUpdatedAt().equals(version.getCreatedAt())
                    && version.getStatus() == AlertStatus.DRAFT) {
                events.add(new HistoryEvent(version.getUpdatedAt(), "Last edited", version.getUpdatedBy(),
                        version.getId()));
            }
            if (version.getPublishedAt() != null) {
                events.add(new HistoryEvent(version.getPublishedAt(), "Made active", version.getPublishedBy(),
                        version.getId()));
            }
            if (version.getArchivedAt() != null) {
                events.add(new HistoryEvent(version.getArchivedAt(), "Archived", version.getArchivedBy(),
                        version.getId()));
            }
        }
        events.sort(Comparator.comparing(HistoryEvent::at, Comparator.nullsFirst(Comparator.naturalOrder())));
        return events;
    }

    // The live alert a draft will replace, if it is still live
    public Optional<ServiceAlert> liveAlertFor(String tenantCode, ServiceAlert draft) {
        if (draft.getStatus() != AlertStatus.DRAFT || draft.getReplacesAlertId() == null) {
            return Optional.empty();
        }
        return alerts.findByIdAndTenantCode(draft.getReplacesAlertId(), tenantCode)
                .filter(live -> live.getStatus() == AlertStatus.ACTIVE);
    }

    // Live alert vs the draft that replaces it, one row per field, so the change is clear before it goes live
    public List<ChangeRow> compare(ServiceAlert live, ServiceAlert draft, List<String> languages) {
        List<ChangeRow> rows = new ArrayList<>();
        Set<String> langs = new LinkedHashSet<>(languages);
        langs.addAll(live.getTexts().keySet());
        langs.addAll(draft.getTexts().keySet());
        for (String lang : langs) {
            String name = AlertLimits.displayName(lang);
            AlertText before = live.getTexts().getOrDefault(lang, new AlertText());
            AlertText after = draft.getTexts().getOrDefault(lang, new AlertText());
            rows.add(new ChangeRow("Message (" + name + ")", before.getMessage(), after.getMessage()));
            rows.add(new ChangeRow("Continue button (" + name + ")", before.getConfirmLabel(), after.getConfirmLabel()));
            rows.add(new ChangeRow("Cancel button (" + name + ")", before.getDismissLabel(), after.getDismissLabel()));
        }
        rows.add(new ChangeRow("When it shows", AlertSchedule.summary(AlertSchedule.of(live)),
                AlertSchedule.summary(AlertSchedule.of(draft))));
        rows.add(new ChangeRow("Ticket", ticket(live), ticket(draft)));

        Set<String> removed = new TreeSet<>(live.getRouteKeys());
        removed.removeAll(draft.getRouteKeys());
        Set<String> added = new TreeSet<>(draft.getRouteKeys());
        added.removeAll(live.getRouteKeys());
        rows.add(new ChangeRow("Routes", live.getRouteKeys().size() + routes(", removed: ", removed),
                draft.getRouteKeys().size() + routes(", added: ", added)));
        return rows;
    }

    // Active alerts riders would see right now, one row per route (Story 4.11)
    public List<ShowingRow> showingNow(String tenantCode, LocalDateTime at) {
        Predicate<LocalDate> calendar = holidays.calendar(tenantCode);
        List<ShowingRow> rows = new ArrayList<>();
        for (ServiceAlert alert : alerts.findByTenantCode(tenantCode, Sort.by("id"))) {
            if (alert.getStatus() != AlertStatus.ACTIVE) {
                continue;
            }
            AlertSchedule.Check check = AlertSchedule.check(AlertSchedule.of(alert), at, calendar);
            if (check.shows()) {
                alert.getRouteKeys().forEach(route -> rows.add(new ShowingRow(route, alert, check)));
            }
        }
        rows.sort(Comparator.comparing(ShowingRow::routeKey));
        return rows;
    }

    // Day grid plus an optional test time for the form (Story 4.8); the form posts its current, unsaved fields
    public Map<String, Object> preview(String tenantCode, AlertSchedule.Rules rules, LocalDateTime testAt) {
        Predicate<LocalDate> calendar = holidays.calendar(tenantCode);
        Map<String, Object> result = new LinkedHashMap<>();
        LocalDate today = AlertSchedule.now().toLocalDate();
        result.put("days", AlertSchedule.preview(rules, today, calendar).stream()
                .map(day -> Map.of("label", day.label(), "status", day.status().name()))
                .toList());
        if (testAt != null) {
            AlertSchedule.Check check = AlertSchedule.check(rules, testAt, calendar);
            Map<String, Object> test = new LinkedHashMap<>();
            test.put("shows", check.shows());
            test.put("reason", check.reason());
            test.put("note", check.validNote() == null ? "" : check.validNote());
            result.put("test", test);
        }
        return result;
    }

    private List<ServiceAlert> versions(String tenantCode, ServiceAlert alert) {
        List<ServiceAlert> versions = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        // Walk back to the first version
        ServiceAlert first = alert;
        while (first.getReplacesAlertId() != null && seen.add(first.getId())) {
            Optional<ServiceAlert> older = alerts.findByIdAndTenantCode(first.getReplacesAlertId(), tenantCode);
            if (older.isEmpty()) {
                break;
            }
            first = older.get();
        }
        // Then forward through every alert that replaced it
        seen.clear();
        List<ServiceAlert> queue = new ArrayList<>(List.of(first));
        while (!queue.isEmpty()) {
            ServiceAlert next = queue.remove(0);
            if (seen.add(next.getId())) {
                versions.add(next);
                queue.addAll(alerts.findByReplacesAlertIdAndTenantCode(next.getId(), tenantCode));
            }
        }
        return versions;
    }

    private static String ticket(ServiceAlert alert) {
        return alert.getProductCode() == null ? "All tickets" : alert.getProductCode();
    }

    // ponytail: lists up to 5 changed routes; the full lists are on the alert itself
    private static String routes(String prefix, Set<String> keys) {
        if (keys.isEmpty()) {
            return "";
        }
        List<String> shown = keys.stream().limit(5).map(key -> key.replace(":", " → ")).toList();
        return prefix + String.join(", ", shown) + (keys.size() > 5 ? " and " + (keys.size() - 5) + " more" : "");
    }
}
