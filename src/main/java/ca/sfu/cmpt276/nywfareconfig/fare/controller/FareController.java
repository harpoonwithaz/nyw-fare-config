package ca.sfu.cmpt276.nywfareconfig.fare.controller;

import java.util.Locale;
import java.util.Map;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import ca.sfu.cmpt276.nywfareconfig.caracal.exception.CaracalApiException;
import java.math.BigDecimal;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ca.sfu.cmpt276.nywfareconfig.fare.dto.*;
import ca.sfu.cmpt276.nywfareconfig.fare.service.FareDraftService;
import ca.sfu.cmpt276.nywfareconfig.fare.service.FareService;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.Tenant;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.TenantContext;
import ca.sfu.cmpt276.nywfareconfig.fare.model.GridMode;
import jakarta.validation.Valid;

@Controller
@RequestMapping("/fares")
public class FareController {

    private final TenantContext tenantContext;
    private final FareService fareService;
    private final FareDraftService fareDraftService;
    private static final Logger log = LoggerFactory.getLogger(FareController.class);

    public FareController(TenantContext tenantContext, FareService fareService, FareDraftService fareDraftService) {
        this.tenantContext = tenantContext;
        this.fareService = fareService;
        this.fareDraftService = fareDraftService;
    }

    @GetMapping
    public String getFares(
            @RequestParam(required = false) String secondaryFilter,
            @RequestParam(required = false) String pricingDate,
            Model model) {

        Tenant currentTenant = tenantContext.getSelectedTenant();
        if (currentTenant != null) {
            model.addAttribute("gridMode", currentTenant.getGridMode());
            try {
                model.addAttribute("secondaryFilters",
                        fareService.getSecondaryFilterOptions(currentTenant.getCode(), currentTenant.getGridMode()));
            } catch (CaracalApiException ex) {
                log.warn("Unable to load secondary filters from Caracal API: {}", ex.getMessage(), ex);
                model.addAttribute("caracalSecondaryFilterErrorMessage", ex.getMessage());
                return "fare/fare";
            }

            if (secondaryFilter != null) {
                String normalizedFilter = secondaryFilter.trim().toUpperCase(Locale.ROOT);
                tenantContext.setSecondaryFilter(normalizedFilter.isBlank() ? null : normalizedFilter);
            }

            if (pricingDate != null) {
                if (pricingDate.isBlank()) {
                    tenantContext.setSelectedDate(null);
                } else {
                    try {
                        tenantContext.setSelectedDate(FareService.normalizePricingDate(pricingDate));
                    } catch (IllegalArgumentException ex) {
                        log.warn("Invalid pricingDate query parameter '{}': {}", pricingDate, ex.getMessage());
                        model.addAttribute("caracalGridErrorMessage", ex.getMessage());
                        return "fare/fare";
                    }
                }
            }

            String activeFilter = tenantContext.getSecondaryFilter();
            String activePricingDate = tenantContext.getSelectedDate();
            if (activeFilter != null && !activeFilter.isBlank()) {
                try {
                    model.addAttribute("gridView",
                            fareService.buildGrid(currentTenant, activeFilter, activePricingDate));
                } catch (CaracalApiException ex) {
                    log.warn("Unable to build grid from Caracal API: {}", ex.getMessage(), ex);
                    model.addAttribute("caracalGridErrorMessage", ex.getMessage());
                    return "fare/fare";
                } catch (IllegalArgumentException ex) {
                    log.warn("Invalid pricing date '{}' in session: {}", activePricingDate, ex.getMessage());
                    tenantContext.setSelectedDate(null);
                    model.addAttribute("caracalGridErrorMessage", ex.getMessage());
                    return "fare/fare";
                }
            }

            if (currentTenant.getGridMode() == GridMode.ZONAL
                    && activeFilter != null && !activeFilter.isBlank()) {
                try {
                    List<StationZoneMappingView> mappings =
                            fareService.getStationZoneMappings(currentTenant.getCode());
                    model.addAttribute("stationZoneMappings", mappings);
                    model.addAttribute("stationZoneGroups",
                            fareService.groupStationZoneMappings(currentTenant.getCode(), mappings));
                } catch (CaracalApiException ex) {
                    log.warn("Unable to load station zone mappings from Caracal API: {}", ex.getMessage(), ex);
                    model.addAttribute("stationZoneMappingErrorMessage", ex.getMessage());
                }
            }
        }

        return "fare/fare";
    }

    /**
     * Stages a batch of validated rate changes into the PostgreSQL fare_drafts table.
     */
    @PostMapping("/drafts")
    @ResponseBody
    public ResponseEntity<?> stageFareDrafts(
            @Valid @RequestBody FareDraftBatchRequest batchRequest) {

        Tenant activeTenant = tenantContext.getSelectedTenant();
        if (activeTenant == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "No active tenant selected in session."));
        }

        try {
            String activePricingDate = tenantContext.getSelectedDate();
            int savedCount = (activePricingDate == null || activePricingDate.isBlank())
                    ? fareDraftService.stageChanges(activeTenant, batchRequest.getChanges())
                    : fareDraftService.stageChanges(activeTenant, batchRequest.getChanges(), activePricingDate);
            long totalPendingCount = fareDraftService.countPendingDrafts(activeTenant.getCode());

            return ResponseEntity.ok(Map.of(
                    "savedCount", savedCount,
                    "totalPendingCount", totalPendingCount));
        } catch (CaracalApiException ex) {
            log.warn("Unable to validate baseline fare against Caracal API: {}", ex.getMessage(), ex);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", ex.getMessage()));
        }
    }

    /*
     * Stages a global price update for all active zone cells in a rate tier
     * and redirects back to the fare grid with flash feedback.
     */
    @PostMapping("/tiers/update")
    public String updateRateTier(
            @RequestParam String tierCode,
            @RequestParam BigDecimal newPrice,
            RedirectAttributes redirectAttributes) {

        Tenant activeTenant = tenantContext.getSelectedTenant();
        String activeProduct = tenantContext.getSecondaryFilter();
        String activePricingDate = tenantContext.getSelectedDate();

        try {
            int savedCount = fareDraftService.stageGlobalTierPriceUpdate(
                    activeTenant, activeProduct, tierCode, newPrice, activePricingDate);
            String tierLabel = RateTierSummary.formatDisplayName(tierCode.trim().toUpperCase(Locale.ROOT));
            String message = savedCount == 0
                    ? "Reverted " + tierLabel + " to its baseline rate and cleared pending drafts."
                    : "Staged " + savedCount + " zone cell update" + (savedCount == 1 ? "" : "s")
                            + " for " + tierLabel + ".";
            redirectAttributes.addFlashAttribute("tierUpdateSuccess", message);
        } catch (IllegalArgumentException | CaracalApiException ex) {
            log.warn("Unable to stage global tier price update for {}: {}", tierCode, ex.getMessage(), ex);
            redirectAttributes.addFlashAttribute("caracalGridErrorMessage", ex.getMessage());
        }

        return "redirect:/fares";
    }

    /**
     * Returns HTTP 400 with the first Bean Validation error message when a payload is invalid.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseBody
    public ResponseEntity<?> handleValidationExceptions(
            MethodArgumentNotValidException ex) {

        String message = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(FieldError::getDefaultMessage)
                .orElse("Invalid fare change payload.");

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", message));
    }

    /**
     * Returns HTTP 400 when FareDraftService rejects an invalid or locked route coordinate.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseBody
    public ResponseEntity<?> handleIllegalArgumentException(
            IllegalArgumentException ex) {

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", ex.getMessage()));
    }
}