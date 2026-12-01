package ca.sfu.cmpt276.nywfareconfig.alert.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ca.sfu.cmpt276.nywfareconfig.alert.service.HolidayService;
import ca.sfu.cmpt276.nywfareconfig.security.AppUserDetails;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.TenantContext;

// The tenant's holiday list, used by alerts with "Show on holidays" ticked (Story 4.7)
@Controller
public class HolidayController {

    private static final String PAGE = "redirect:/fares/alerts/holidays";

    private final TenantContext tenantContext;
    private final HolidayService holidayService;

    public HolidayController(TenantContext tenantContext, HolidayService holidayService) {
        this.tenantContext = tenantContext;
        this.holidayService = holidayService;
    }

    @GetMapping("/fares/alerts/holidays")
    public String list(Model model) {
        String tenantCode = tenantCode();
        if (tenantCode == null) {
            return "redirect:/fares/alerts";
        }
        model.addAttribute("holidays", holidayService.list(tenantCode));
        model.addAttribute("nameMax", HolidayService.NAME_MAX_LENGTH);
        return "alerts/holidays";
    }

    @PostMapping("/fares/alerts/holidays")
    public String add(@RequestParam(required = false) String date,
            @RequestParam(defaultValue = "false") boolean recurring,
            @RequestParam(required = false) String name,
            @AuthenticationPrincipal AppUserDetails user, RedirectAttributes redirect) {
        String tenantCode = tenantCode();
        if (tenantCode == null) {
            return "redirect:/fares/alerts";
        }
        List<String> errors = holidayService.add(tenantCode, date, recurring, name, user.getEmail());
        if (errors.isEmpty()) {
            redirect.addFlashAttribute("success", "Holiday added.");
        } else {
            redirect.addFlashAttribute("error", String.join(" ", errors));
        }
        return PAGE;
    }

    @PostMapping("/fares/alerts/holidays/{id}/remove")
    public String remove(@PathVariable Long id, RedirectAttributes redirect) {
        String tenantCode = tenantCode();
        if (tenantCode != null && holidayService.delete(tenantCode, id)) {
            redirect.addFlashAttribute("success", "Holiday removed.");
        } else {
            redirect.addFlashAttribute("error", "That holiday is no longer on the list.");
        }
        return PAGE;
    }

    private String tenantCode() {
        return tenantContext.getSelectedTenant() == null ? null : tenantContext.getSelectedTenant().getCode();
    }
}
