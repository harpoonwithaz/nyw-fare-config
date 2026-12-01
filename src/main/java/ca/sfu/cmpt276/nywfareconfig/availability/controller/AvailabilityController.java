package ca.sfu.cmpt276.nywfareconfig.availability.controller;

import ca.sfu.cmpt276.nywfareconfig.availability.dto.AvailabilityDraftDTO;
import ca.sfu.cmpt276.nywfareconfig.availability.model.AvailabilityRule;
import ca.sfu.cmpt276.nywfareconfig.availability.service.AvailabilityService;
import ca.sfu.cmpt276.nywfareconfig.availability.service.AvailabilityService.AvailabilityPageData;
import ca.sfu.cmpt276.nywfareconfig.caracal.exception.CaracalApiException;
import ca.sfu.cmpt276.nywfareconfig.fare.model.GridMode;
import ca.sfu.cmpt276.nywfareconfig.security.AppUserDetails;
import ca.sfu.cmpt276.nywfareconfig.security.model.Role;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.Tenant;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.TenantContext;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Controller
@RequestMapping("/availability")
public class AvailabilityController {

    private static final Logger log = LoggerFactory.getLogger(AvailabilityController.class);

    private final AvailabilityService availabilityService;
    private final TenantContext tenantContext;

    public AvailabilityController(AvailabilityService availabilityService, TenantContext tenantContext) {
        this.availabilityService = availabilityService;
        this.tenantContext = tenantContext;
    }

    @GetMapping
    public String showAvailabilityPage(@RequestParam(value = "site", required = false) String siteParam,
                                       @RequestParam(value = "dest", required = false) String destParam,
                                       @RequestParam(value = "pricingDate", required = false) String pricingDateParam,
                                       @AuthenticationPrincipal AppUserDetails currentUser,
                                       HttpSession session,
                                       Model model) {
        boolean isClientServices = currentUser != null && currentUser.getRole() == Role.CLIENT_SERVICES;
        model.addAttribute("isClientServices", isClientServices);

        Tenant activeTenant = tenantContext.getSelectedTenant();
        if (activeTenant == null) {
            return "availability/availability";
        }

        LocalDate resolvedDate = resolveSelectedDate(pricingDateParam);

        String candidateSite = (siteParam != null && !siteParam.isBlank())
                ? siteParam
                : (activeTenant.getGridMode() == GridMode.OD ? tenantContext.getSecondaryFilter() : null);

        String destSessionKey = "availabilityDest_" + activeTenant.getCode().toUpperCase(Locale.ROOT);
        String candidateDest = (destParam != null && !destParam.isBlank())
                ? destParam
                : (String) session.getAttribute(destSessionKey);

        AvailabilityPageData pageData;
        try {
            pageData = availabilityService.loadAvailabilityPage(
                    activeTenant, candidateSite, candidateDest, resolvedDate);
        } catch (CaracalApiException ex) {
            log.warn("Unable to load availability from Caracal API: {}", ex.getMessage(), ex);
            model.addAttribute("caracalAvailabilityErrorMessage", ex.getMessage());
            return "availability/availability";
        }

        if (pageData.terminals().isEmpty()) {
            model.addAttribute("caracalAvailabilityErrorMessage",
                    "No terminal sites or stations are configured in Caracal for tenant " + activeTenant.getCode() + ".");
            return "availability/availability";
        }

        if (activeTenant.getGridMode() == GridMode.OD) {
            tenantContext.setSecondaryFilter(pageData.resolvedSite());
            session.setAttribute(destSessionKey, pageData.resolvedDest());
        } else {
            session.setAttribute(destSessionKey, AvailabilityRule.ALL_ROUTES);
        }

        model.addAttribute("terminals", pageData.terminals());
        model.addAttribute("connectedDestinations", pageData.connectedDestinations());
        model.addAttribute("siteCode", pageData.resolvedSite());
        model.addAttribute("destCode", pageData.resolvedDest());
        model.addAttribute("routeCode", pageData.routeCode());
        model.addAttribute("selectedDate", resolvedDate.toString());
        model.addAttribute("availabilityView", pageData.availabilityView());

        return "availability/availability";
    }

    private LocalDate resolveSelectedDate(String pricingDateParam) {
        if (pricingDateParam != null) {
            if (pricingDateParam.isBlank()) {
                tenantContext.setSelectedDate(null);
                return LocalDate.now();
            }
            try {
                LocalDate parsed = LocalDate.parse(pricingDateParam.trim());
                tenantContext.setSelectedDate(parsed.toString());
                return parsed;
            } catch (DateTimeParseException ignored) {
                tenantContext.setSelectedDate(null);
                return LocalDate.now();
            }
        }

        String contextDate = tenantContext.getSelectedDate();
        if (contextDate != null && !contextDate.isBlank()) {
            try {
                return LocalDate.parse(contextDate.trim());
            } catch (DateTimeParseException ignored) {
                tenantContext.setSelectedDate(null);
            }
        }
        return LocalDate.now();
    }

    @PostMapping("/api/stage")
    @ResponseBody
    public ResponseEntity<?> stageAvailabilityDrafts(@Valid @RequestBody List<AvailabilityDraftDTO> drafts) {
        if (tenantContext.getSelectedTenant() == null) {
            return ResponseEntity.badRequest().body(Map.of(
                "status", "ERROR",
                "message", "No active tenant selected."
            ));
        }

        String tenantCode = tenantContext.getSelectedTenant().getCode();
        availabilityService.stageAvailabilityDrafts(tenantCode, drafts);
        return ResponseEntity.ok(Map.of(
            "status", "SUCCESS",
            "message", drafts.size() + " availability rule(s) saved to staged drafts."
        ));
    }

    @PostMapping("/api/discard")
    @ResponseBody
    public ResponseEntity<?> discardSavedDrafts(@RequestParam("site") String siteCode,
                                                @RequestParam(value = "route", defaultValue = "ALL") String routeCode) {
        if (tenantContext.getSelectedTenant() == null) {
            return ResponseEntity.badRequest().body(Map.of(
                "status", "ERROR",
                "message", "No active tenant selected."
            ));
        }

        availabilityService.discardSavedDrafts(tenantContext.getSelectedTenant().getCode(), siteCode, routeCode);
        return ResponseEntity.ok(Map.of(
            "status", "SUCCESS",
            "message", "Staged drafts discarded for " + siteCode + "."
        ));
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    @ResponseBody
    public ResponseEntity<?> handleMethodValidation(HandlerMethodValidationException ex) {
        String message = ex.getAllErrors().stream()
                .findFirst()
                .map(MessageSourceResolvable::getDefaultMessage)
                .orElse("Invalid availability rule payload.");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                "status", "ERROR",
                "message", message
        ));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseBody
    public ResponseEntity<?> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(FieldError::getDefaultMessage)
                .orElse("Invalid availability rule payload.");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                "status", "ERROR",
                "message", message
        ));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseBody
    public ResponseEntity<?> handleIllegalArgument(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                "status", "ERROR",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseBody
    public ResponseEntity<?> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "status", "ERROR",
                "message", ex.getMessage()
        ));
    }
}