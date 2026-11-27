package ca.sfu.cmpt276.nywfareconfig.fare.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ca.sfu.cmpt276.nywfareconfig.fare.dto.FareChangeRequest;
import ca.sfu.cmpt276.nywfareconfig.fare.dto.FareRule;
import ca.sfu.cmpt276.nywfareconfig.fare.dto.FareStatus;
import ca.sfu.cmpt276.nywfareconfig.fare.model.*;
import ca.sfu.cmpt276.nywfareconfig.fare.repository.FareDraftRepository;
import ca.sfu.cmpt276.nywfareconfig.security.ActorService;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.Tenant;

// Manages the persistence lifecycle of FareDraft entities in PostgreSQL,
// including upserting modified cells, computing old-vs-new price deltas,
// reverting individual/all drafts, and transitioning PENDING rows to COMMITTED.
@Service
public class FareDraftService {

    private final FareDraftRepository fareDraftRepository;
    private final FareService fareService;
    private final ActorService actorService;

    private static final BigDecimal MAX_TIER_PRICE = new BigDecimal("9999.99");

    public FareDraftService(
            FareDraftRepository fareDraftRepository,
            FareService fareService,
            ActorService actorService) {
        this.fareDraftRepository = fareDraftRepository;
        this.fareService = fareService;
        this.actorService = actorService;
    }

    @Transactional(readOnly = true)
    public List<FareDraft> getPendingDrafts(String tenantCode) {
        if (tenantCode == null || tenantCode.isBlank()) {
            throw new IllegalArgumentException("tenantCode is required.");
        }
        return fareDraftRepository.findByTenantCodeAndDraftStatus(
                tenantCode.trim().toUpperCase(Locale.ROOT), DraftStatus.PENDING);
    }

    // Validates against baseline rules, resolves server-side originalPrice and actorEmail,
    // and batch-upserts (or self-cancels) FareDraft rows in PostgreSQL.
    @Transactional
    public int stageChanges(Tenant activeTenant, List<FareChangeRequest> requests) {
        return stageChanges(activeTenant, requests, null);
    }

    @Transactional
    public int stageChanges(Tenant activeTenant, List<FareChangeRequest> requests, String pricingDate) {
        if (activeTenant == null || activeTenant.getCode() == null || activeTenant.getCode().isBlank()) {
            throw new IllegalArgumentException("An active tenant must be selected before staging fare changes.");
        }
        if (requests == null || requests.isEmpty()) {
            throw new IllegalArgumentException("At least one fare change is required.");
        }

        String tenantCode = activeTenant.getCode().trim().toUpperCase(Locale.ROOT);
        GridMode gridMode = activeTenant.getGridMode();
        String actorEmail = actorService.currentActorHeader();
        boolean hasPricingDate = pricingDate != null && !pricingDate.isBlank();

        // Deduplicates incoming request list by (origin, dest, product)
        Map<String, FareChangeRequest> deduplicatedRequests = new LinkedHashMap<>();
        for (FareChangeRequest req : requests) {
            String key = coordinateKey(req.getOriginIdentifier(), req.getDestIdentifier(), req.getProductCode());
            deduplicatedRequests.put(key, req);
        }

        // Loads all PENDING FareDrafts for tenant into HashMap
        List<FareDraft> existingPending = fareDraftRepository.findByTenantCodeAndDraftStatus(
                tenantCode, DraftStatus.PENDING);
        Map<String, FareDraft> existingByCoord = new HashMap<>();
        for (FareDraft draft : existingPending) {
            String key = coordinateKey(
                    draft.getOriginIdentifier(),
                    draft.getDestIdentifier(),
                    draft.getProductCode());
            existingByCoord.put(key, draft);
        }

        Map<String, String> resolvedAtByOrigin = new HashMap<>();
        String resolvedZonalAt = (hasPricingDate && gridMode == GridMode.ZONAL)
                ? fareService.resolveZonalPricingTimestamp(tenantCode, pricingDate)
                : null;
        List<FareDraft> toSave = new ArrayList<>();
        List<FareDraft> toDelete = new ArrayList<>();

        for (FareChangeRequest req : deduplicatedRequests.values()) {
            Optional<FareRule> baselineRuleOpt;
            if (!hasPricingDate) {
                baselineRuleOpt = fareService.getBaselineFareRule(
                        activeTenant,
                        req.getOriginIdentifier(),
                        req.getDestIdentifier(),
                        req.getProductCode());
            } else {
                String resolvedAt = pricingDate;
                if (gridMode == GridMode.OD && req.getOriginIdentifier() != null) {
                    String originKey = req.getOriginIdentifier().trim().toUpperCase(Locale.ROOT);
                    resolvedAt = resolvedAtByOrigin.computeIfAbsent(originKey, origin -> {
                        String formatted = fareService.resolvePricingTimestamp(tenantCode, origin, pricingDate);
                        return formatted != null ? formatted : pricingDate;
                    });
                } else if (gridMode == GridMode.ZONAL && resolvedZonalAt != null) {
                    resolvedAt = resolvedZonalAt;
                }
                baselineRuleOpt = fareService.getBaselineFareRule(
                        activeTenant,
                        req.getOriginIdentifier(),
                        req.getDestIdentifier(),
                        req.getProductCode(),
                        resolvedAt);
            }

            FareRule baselineRule = baselineRuleOpt
                    .orElseThrow(() -> new IllegalArgumentException(String.format(
                            "Invalid fare coordinate: %s -> %s (%s)",
                            req.getOriginIdentifier(), req.getDestIdentifier(), req.getProductCode())));

            if (baselineRule.getStatus() == FareStatus.NA) {
                throw new IllegalArgumentException(String.format(
                        "Route %s -> %s (%s) is N/A and cannot be priced.",
                        baselineRule.getOriginIdentifier(),
                        baselineRule.getDestIdentifier(),
                        baselineRule.getProductCode()));
            }

            if (gridMode == GridMode.OD && baselineRule.getStatus() == FareStatus.NOT_SOLD) {
                throw new IllegalArgumentException(String.format(
                        "Product %s at %s is NOT_SOLD and cannot be edited in O-D mode.",
                        baselineRule.getProductCode(), baselineRule.getOriginIdentifier()));
            }

            String coordKey = coordinateKey(
                    baselineRule.getOriginIdentifier(),
                    baselineRule.getDestIdentifier(),
                    baselineRule.getProductCode());
            FareDraft existingDraft = existingByCoord.get(coordKey);

            // Preserve originalPrice if a PENDING draft already exists; otherwise use baseline
            BigDecimal originalPrice = (existingDraft != null)
                    ? existingDraft.getOriginalPrice()
                    : baselineRule.getPrice();

            BigDecimal normalizedNewPrice = (req.getTargetStatus() == FareStatus.NOT_SOLD || req.getNewPrice() == null)
                    ? null
                    : req.getNewPrice().setScale(2, RoundingMode.HALF_UP);

            String resolvedTierCode = (req.getTierCode() != null && !req.getTierCode().isBlank())
                    ? req.getTierCode().trim()
                    : baselineRule.getTierCode();

            // Self-canceling edit guard: if edited back to baseline price and status, delete existing draft
            if (isSamePrice(normalizedNewPrice, originalPrice)
                    && req.getTargetStatus() == baselineRule.getStatus()) {
                if (existingDraft != null) {
                    toDelete.add(existingDraft);
                }
                continue;
            }

            if (existingDraft != null) {
                existingDraft.setActorEmail(actorEmail);
                existingDraft.setGridMode(gridMode);
                existingDraft.setTierCode(resolvedTierCode);
                existingDraft.setTargetStatus(req.getTargetStatus());
                existingDraft.setDraftPrice(normalizedNewPrice);
                existingDraft.setActionType(req.getActionType());
                existingDraft.setDraftStatus(DraftStatus.PENDING);
                toSave.add(existingDraft);
            } else {
                FareDraft newDraft = new FareDraft(
                        tenantCode,
                        actorEmail,
                        gridMode,
                        baselineRule.getOriginIdentifier(),
                        baselineRule.getDestIdentifier(),
                        baselineRule.getProductCode(),
                        resolvedTierCode,
                        originalPrice,
                        normalizedNewPrice,
                        req.getTargetStatus(),
                        req.getActionType(),
                        DraftStatus.PENDING);
                toSave.add(newDraft);
            }
        }

        if (!toDelete.isEmpty()) {
            fareDraftRepository.deleteAllInBatch(toDelete);
        }
        if (!toSave.isEmpty()) {
            fareDraftRepository.saveAll(toSave);
        }

        return toSave.size();
    }

    /*
     * Expands a global zonal rate tier price update into cell-level GLOBAL_TIER drafts
     * and delegates validation, baseline preservation, and persistence to stageChanges.
     */
    @Transactional
    public int stageGlobalTierPriceUpdate(
            Tenant activeTenant,
            String productCode,
            String tierCode,
            BigDecimal newPrice,
            String pricingDate) {
        if (activeTenant == null || activeTenant.getCode() == null || activeTenant.getCode().isBlank()) {
            throw new IllegalArgumentException("An active tenant must be selected before updating rate tiers.");
        }
        if (activeTenant.getGridMode() != GridMode.ZONAL) {
            throw new IllegalArgumentException("Global rate tier updates are only supported in Zonal mode.");
        }
        if (productCode == null || productCode.isBlank()) {
            throw new IllegalArgumentException("A ticket product must be selected before updating rate tiers.");
        }
        if (tierCode == null || tierCode.isBlank()) {
            throw new IllegalArgumentException("Tier code is required.");
        }
        if (newPrice == null) {
            throw new IllegalArgumentException("New tier price is required.");
        }
        if (newPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Tier price must be greater than $0.00.");
        }
        if (newPrice.compareTo(MAX_TIER_PRICE) > 0) {
            throw new IllegalArgumentException("Tier price cannot exceed $9999.99.");
        }
        if (newPrice.scale() > 2) {
            throw new IllegalArgumentException("Tier price must have at most 2 decimal places.");
        }

        String normalizedTenant = activeTenant.getCode().trim().toUpperCase(Locale.ROOT);
        String normalizedProduct = productCode.trim().toUpperCase(Locale.ROOT);
        String normalizedTierCode = tierCode.trim().toUpperCase(Locale.ROOT);
        BigDecimal normalizedPrice = newPrice.setScale(2, RoundingMode.HALF_UP);

        List<FareRule> effectiveRules = fareService.getZonalFareRules(
                normalizedTenant, normalizedProduct, pricingDate, FareService.DEFAULT_FARE_CLASS);

        List<FareChangeRequest> requests = new ArrayList<>();
        for (FareRule rule : effectiveRules) {
            if (rule == null || rule.getStatus() != FareStatus.ACTIVE || rule.getTierCode() == null) {
                continue;
            }
            if (!normalizedTierCode.equalsIgnoreCase(rule.getTierCode().trim())) {
                continue;
            }
            requests.add(new FareChangeRequest(
                    normalizedTenant,
                    GridMode.ZONAL,
                    rule.getOriginIdentifier(),
                    rule.getDestIdentifier(),
                    normalizedProduct,
                    normalizedPrice,
                    FareStatus.ACTIVE,
                    FareAction.GLOBAL_TIER,
                    normalizedTierCode));
        }

        if (requests.isEmpty()) {
            throw new IllegalArgumentException("No active zone pairs found for tier " + normalizedTierCode + ".");
        }

        return stageChanges(activeTenant, requests, pricingDate);
    }

    @Transactional(readOnly = true)
    public long countPendingDrafts(String tenantCode) {
        if (tenantCode == null || tenantCode.isBlank()) {
            return 0L;
        }
        return fareDraftRepository.countByTenantCodeAndDraftStatus(
                tenantCode.trim().toUpperCase(Locale.ROOT), DraftStatus.PENDING);
    }

    private boolean isSamePrice(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return a.compareTo(b) == 0;
    }

    private String coordinateKey(String origin, String dest, String product) {
        return origin.trim().toUpperCase(Locale.ROOT)
                + "::" + dest.trim().toUpperCase(Locale.ROOT)
                + "::" + product.trim().toUpperCase(Locale.ROOT);
    }
}