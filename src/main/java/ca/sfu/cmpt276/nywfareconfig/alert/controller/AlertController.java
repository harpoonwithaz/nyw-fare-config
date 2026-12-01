package ca.sfu.cmpt276.nywfareconfig.alert.controller;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ca.sfu.cmpt276.nywfareconfig.alert.dto.AlertCatalog;
import ca.sfu.cmpt276.nywfareconfig.alert.dto.AlertForm;
import ca.sfu.cmpt276.nywfareconfig.alert.model.AlertStatus;
import ca.sfu.cmpt276.nywfareconfig.alert.model.ServiceAlert;
import ca.sfu.cmpt276.nywfareconfig.alert.model.TriggerType;
import ca.sfu.cmpt276.nywfareconfig.alert.service.AlertLimits;
import ca.sfu.cmpt276.nywfareconfig.alert.service.AlertReviewService;
import ca.sfu.cmpt276.nywfareconfig.alert.service.AlertSchedule;
import ca.sfu.cmpt276.nywfareconfig.alert.service.AlertService;
import ca.sfu.cmpt276.nywfareconfig.security.AppUserDetails;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.Tenant;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.TenantContext;

@Controller
public class AlertController {

    private static final String LIST = "redirect:/fares/alerts";

    private final TenantContext tenantContext;
    private final AlertService alertService;
    private final AlertReviewService reviewService;

    public AlertController(TenantContext tenantContext, AlertService alertService,
            AlertReviewService reviewService) {
        this.tenantContext = tenantContext;
        this.alertService = alertService;
        this.reviewService = reviewService;
    }

    // Service alerts for the selected tenant, with optional filters (Story 4.1)
    @GetMapping("/fares/alerts")
    public String list(@RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String route,
            Model model) {
        // No tenant picked yet: the page shows the "select a tenant" prompt, like the fare grid
        String tenantCode = tenantCode();
        if (tenantCode == null) {
            return "alerts/alerts";
        }

        List<ServiceAlert> shown = alertService.list(tenantCode, search, parseStatus(status), route);
        List<ServiceAlert> all = alertService.list(tenantCode, null, null, null);
        model.addAttribute("alerts", shown);
        // "When it shows" summary per alert, and active alerts whose end date has passed (Story 4.11)
        Map<Long, String> schedules = new HashMap<>();
        List<Long> ended = new ArrayList<>();
        LocalDate today = AlertSchedule.now().toLocalDate();
        for (ServiceAlert alert : shown) {
            schedules.put(alert.getId(), AlertSchedule.summary(AlertSchedule.of(alert)));
            if (alert.getEndDate() != null && alert.getEndDate().isBefore(today)) {
                ended.add(alert.getId());
            }
        }
        model.addAttribute("schedules", schedules);
        model.addAttribute("ended", ended);
        // Which alert replaced an archived one (Story 4.9)
        model.addAttribute("replacedBy", reviewService.replacedBy(all));
        // Route filter is by station (either end of a route), listing only stations some alert covers.
        // One option per station keeps it short even when an alert covers every route.
        model.addAttribute("usedStations", all.stream()
                .flatMap(alert -> alert.getRouteKeys().stream())
                .flatMap(key -> Arrays.stream(key.split(":")))
                .distinct()
                .sorted()
                .toList());
        List<String> languages = languages();
        model.addAttribute("languages", languages);
        model.addAttribute("languageNames", languages.stream()
                .collect(Collectors.toMap(language -> language, AlertLimits::displayName)));

        // Keep the filter values so the form shows what was searched
        model.addAttribute("search", search);
        model.addAttribute("status", status);
        model.addAttribute("route", route);
        return "alerts/alerts";
    }

    // Blank form for a new alert (Story 4.2)
    @GetMapping("/fares/alerts/new")
    public String newForm(Model model) {
        String tenantCode = tenantCode();
        if (tenantCode == null) {
            return LIST;
        }
        return showForm(model, tenantCode, null, new AlertForm(), List.of());
    }

    @GetMapping("/fares/alerts/{id}/edit")
    public String editForm(@PathVariable Long id, Model model, RedirectAttributes redirect) {
        String tenantCode = tenantCode();
        if (tenantCode == null) {
            return LIST;
        }
        Optional<ServiceAlert> found = alertService.get(tenantCode, id);
        if (found.isEmpty()) {
            redirect.addFlashAttribute("error", "That alert no longer exists.");
            return LIST;
        }
        ServiceAlert alert = found.get();
        if (alert.getStatus() == AlertStatus.ARCHIVED) {
            redirect.addFlashAttribute("error", "Archived alerts cannot be edited.");
            return LIST;
        }
        // An active alert that already has a pending draft: edit the draft, not the stale live values
        if (alert.getStatus() == AlertStatus.ACTIVE) {
            Optional<ServiceAlert> draft = alertService.findPendingReplacement(tenantCode, id);
            if (draft.isPresent()) {
                return "redirect:/fares/alerts/" + draft.get().getId() + "/edit";
            }
        }
        return showForm(model, tenantCode, alert, AlertForm.from(alert), List.of());
    }

    // Create (id absent) or update (id present); always saves a DRAFT
    @PostMapping({ "/fares/alerts", "/fares/alerts/{id}" })
    public String save(@PathVariable(required = false) Long id,
            @ModelAttribute("form") AlertForm form,
            @RequestParam(name = "tenantCode", required = false) String formTenant,
            @AuthenticationPrincipal AppUserDetails user,
            Model model, RedirectAttributes redirect) {
        String tenantCode = tenantCode();
        if (tenantCode == null) {
            return LIST;
        }
        // The form was opened for another client (switched in another tab): don't save it under this one
        if (!tenantCode.equals(formTenant)) {
            redirect.addFlashAttribute("error",
                    "The client changed after this form was opened, so nothing was saved. Open the alert again and redo the change.");
            return LIST;
        }
        List<String> errors = alertService.save(tenantCode, id, form, user.getEmail(), languages());
        if (!errors.isEmpty()) {
            ServiceAlert alert = id == null ? null : alertService.get(tenantCode, id).orElse(null);
            return showForm(model, tenantCode, alert, form, errors);
        }
        redirect.addFlashAttribute("success", "Alert saved as a draft. Click Make active when it is ready to go live.");
        return LIST;
    }

    // Draft -> Active. Alerts are stored locally, so this skips the Epic 5 publish flow.
    // A draft copy of a live alert replaces it, and the old one is archived.
    @PostMapping("/fares/alerts/{id}/activate")
    public String activate(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user,
            RedirectAttributes redirect) {
        String tenantCode = tenantCode();
        if (tenantCode == null) {
            return LIST;
        }
        List<String> errors = alertService.publish(tenantCode, List.of(id), user.getEmail());
        if (errors.isEmpty()) {
            redirect.addFlashAttribute("success", "Alert is now active.");
        } else {
            redirect.addFlashAttribute("error", String.join(" ", errors));
        }
        return LIST;
    }

    // Drafts only; restricted to CLIENT_SERVICES in SecurityConfig
    @PostMapping("/fares/alerts/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes redirect) {
        String tenantCode = tenantCode();
        if (tenantCode != null && alertService.delete(tenantCode, id)) {
            redirect.addFlashAttribute("success", "Draft deleted.");
        } else {
            redirect.addFlashAttribute("error", "Only draft alerts can be deleted.");
        }
        return LIST;
    }

    // Active alerts only; restricted to CLIENT_SERVICES in SecurityConfig
    @PostMapping("/fares/alerts/{id}/archive")
    public String archive(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user,
            RedirectAttributes redirect) {
        String tenantCode = tenantCode();
        if (tenantCode != null && alertService.archive(tenantCode, id, user.getEmail())) {
            redirect.addFlashAttribute("success", "Alert archived. Riders will no longer see it, and any unpublished edits to it were discarded.");
        } else {
            redirect.addFlashAttribute("error", "Only active alerts can be archived.");
        }
        return LIST;
    }

    // One alert: its schedule, its full history, and, for a draft that edits a live alert, what will change
    // when it goes live (Stories 4.9 and 4.10)
    @GetMapping("/fares/alerts/{id}/details")
    public String details(@PathVariable Long id, Model model, RedirectAttributes redirect) {
        String tenantCode = tenantCode();
        if (tenantCode == null) {
            return LIST;
        }
        Optional<ServiceAlert> found = alertService.get(tenantCode, id);
        if (found.isEmpty()) {
            redirect.addFlashAttribute("error", "That alert no longer exists.");
            return LIST;
        }
        ServiceAlert alert = found.get();
        model.addAttribute("alert", alert);
        model.addAttribute("schedule", AlertSchedule.summary(AlertSchedule.of(alert)));
        model.addAttribute("history", reviewService.history(tenantCode, alert));
        model.addAttribute("languageNames", languages().stream()
                .collect(Collectors.toMap(language -> language, AlertLimits::displayName)));
        reviewService.liveAlertFor(tenantCode, alert).ifPresent(live -> {
            model.addAttribute("live", live);
            model.addAttribute("changes", reviewService.compare(live, alert, languages()));
        });
        model.addAttribute("replacedById", reviewService.replacedBy(alertService.list(tenantCode, null, null, null))
                .get(alert.getId()));
        return "alerts/details";
    }

    // Reuse an old alert as a new draft (Story 4.9)
    @PostMapping("/fares/alerts/{id}/copy")
    public String copy(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user,
            RedirectAttributes redirect) {
        String tenantCode = tenantCode();
        if (tenantCode == null) {
            return LIST;
        }
        Optional<Long> copyId = reviewService.copyAsDraft(tenantCode, id, user.getEmail());
        if (copyId.isEmpty()) {
            redirect.addFlashAttribute("error", "That alert no longer exists.");
            return LIST;
        }
        redirect.addFlashAttribute("success", "Copied alert #" + id + " into a new draft. Check it, then save.");
        return "redirect:/fares/alerts/" + copyId.get() + "/edit";
    }

    // Which active alerts riders see right now, by route (Story 4.11)
    @GetMapping("/fares/alerts/now")
    public String showingNow(Model model) {
        String tenantCode = tenantCode();
        if (tenantCode == null) {
            return LIST;
        }
        LocalDateTime now = AlertSchedule.now();
        model.addAttribute("now", now);
        model.addAttribute("zone", AlertSchedule.ZONE.getId());
        model.addAttribute("rows", reviewService.showingNow(tenantCode, now));
        return "alerts/now";
    }

    // Live preview for the form (Story 4.8): the next 14 days, plus an optional test date and time.
    // Uses the fields as typed, before saving.
    @PostMapping("/fares/alerts/preview")
    @ResponseBody
    public Map<String, Object> preview(@ModelAttribute("form") AlertForm form,
            @RequestParam(name = "testAt", required = false) String testAt) {
        List<String> errors = new ArrayList<>();
        AlertSchedule.Rules rules = AlertSchedule.parse(form, errors);
        LocalDateTime at = null;
        if (testAt != null && !testAt.isBlank()) {
            try {
                at = LocalDateTime.parse(testAt.trim());
            } catch (DateTimeParseException ex) {
                errors.add("Enter a valid test date and time.");
            }
        }
        Map<String, Object> result = new LinkedHashMap<>(reviewService.preview(tenantCode(), rules, at));
        result.put("errors", errors);
        return result;
    }

    private String showForm(Model model, String tenantCode, ServiceAlert alert, AlertForm form,
            List<String> errors) {
        // Sites and tickets come live from Caracal through FareService
        AlertCatalog catalog = alertService.formCatalog(tenantCode);
        model.addAttribute("tenantCode", tenantCode);
        model.addAttribute("alert", alert);
        model.addAttribute("form", form);
        model.addAttribute("errors", errors);
        model.addAttribute("routeOptions", catalog.routes());
        model.addAttribute("productOptions", catalog.products());
        model.addAttribute("catalogMissing", !catalog.loaded());
        model.addAttribute("noRoutes", catalog.loaded() && catalog.routes().isEmpty());
        // One field group per tenant language; saved wording in other languages rides along as hidden fields
        List<String> languages = languages();
        form.ensureLanguages(languages);
        Map<String, String> names = new LinkedHashMap<>();
        Map<String, String> confirmDefaults = new LinkedHashMap<>();
        Map<String, String> dismissDefaults = new LinkedHashMap<>();
        for (String language : form.getTexts().keySet()) {
            names.put(language, AlertLimits.displayName(language));
            confirmDefaults.put(language, AlertLimits.defaultConfirm(language));
            dismissDefaults.put(language, AlertLimits.defaultDismiss(language));
        }
        Map<String, Map<String, String>> suggestions = new LinkedHashMap<>();
        for (TriggerType trigger : TriggerType.values()) {
            suggestions.put(trigger.name(), trigger.getSuggestedConfirm());
        }
        model.addAttribute("languages", languages);
        model.addAttribute("hiddenLanguages", form.getTexts().keySet().stream()
                .filter(language -> !languages.contains(language)).toList());
        model.addAttribute("languageNames", names);
        model.addAttribute("defaultConfirm", confirmDefaults);
        model.addAttribute("defaultDismiss", dismissDefaults);
        model.addAttribute("suggestions", suggestions);
        model.addAttribute("weekDays", DayOfWeek.values());
        model.addAttribute("zone", AlertSchedule.ZONE.getId());
        model.addAttribute("messageMax", AlertLimits.MESSAGE_MAX_LENGTH);
        model.addAttribute("labelMax", AlertLimits.LABEL_MAX_LENGTH);
        model.addAttribute("maxRoutes", AlertLimits.MAX_ROUTES);
        return "alerts/form";
    }

    // Alert languages follow the selected tenant's locales from Caracal's tenant-get, main language first
    private List<String> languages() {
        Tenant tenant = tenantContext.getSelectedTenant();
        return tenant == null
                ? AlertLimits.languagesFor(null, null)
                : AlertLimits.languagesFor(tenant.getDefaultLocale(), tenant.getSupportedLocales());
    }

    private String tenantCode() {
        return tenantContext.getSelectedTenant() == null ? null : tenantContext.getSelectedTenant().getCode();
    }

    // Unknown values from the URL just mean "all statuses"
    private static AlertStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return AlertStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
