package ca.sfu.cmpt276.nywfareconfig.fare.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ca.sfu.cmpt276.nywfareconfig.fare.dto.FareChangeRequest;
import ca.sfu.cmpt276.nywfareconfig.fare.dto.FareRule;
import ca.sfu.cmpt276.nywfareconfig.fare.dto.FareStatus;
import ca.sfu.cmpt276.nywfareconfig.fare.model.*;
import ca.sfu.cmpt276.nywfareconfig.fare.repository.FareDraftRepository;
import ca.sfu.cmpt276.nywfareconfig.security.ActorService;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.Tenant;
import ca.sfu.cmpt276.nywfareconfig.publishing.service.ConfigurationChangeTracker;

// Manages the persistence lifecycle of FareDraft entities in PostgreSQL,
// including upserting modified cells, computing old-vs-new price deltas,
// reverting individual/all drafts, and transitioning PENDING rows to COMMITTED.
@Service
public class FareDraftService {

    private final FareDraftRepository fareDraftRepository;
    private final FareService fareService;
    private final ActorService actorService;
    private final ConfigurationChangeTracker changeTracker;

    public FareDraftService(
            FareDraftRepository fareDraftRepository,
            FareService fareService,
            ActorService actorService,
            ConfigurationChangeTracker changeTracker) {
        this.fareDraftRepository = fareDraftRepository;
        this.fareService = fareService;
        this.actorService = actorService;
        this.changeTracker = changeTracker;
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
            if (req == null
                    || req.getOriginIdentifier() == null || req.getOriginIdentifier().isBlank()
                    || req.getDestIdentifier() == null || req.getDestIdentifier().isBlank()
                    || req.getProductCode() == null || req.getProductCode().isBlank()) {
                throw new IllegalArgumentException(String.format(
                        "Invalid fare coordinate: %s -> %s (%s)",
                        req != null ? req.getOriginIdentifier() : null,
                        req != null ? req.getDestIdentifier() : null,
                        req != null ? req.getProductCode() : null));
            }
            String key = FareService.coordinateKey(
                    req.getOriginIdentifier(), req.getDestIdentifier(), req.getProductCode());
            deduplicatedRequests.put(key, req);
        }

        // Loads all PENDING FareDrafts for tenant into HashMap
        List<FareDraft> existingPending = fareDraftRepository.findByTenantCodeAndDraftStatus(
                tenantCode, DraftStatus.PENDING);
        Map<String, FareDraft> existingByCoord = new HashMap<>();
        Map<String, Set<String>> existingTierCodesByProduct = new HashMap<>();
        for (FareDraft draft : existingPending) {
            String key = FareService.coordinateKey(
                    draft.getOriginIdentifier(),
                    draft.getDestIdentifier(),
                    draft.getProductCode());
            existingByCoord.put(key, draft);
            if (draft.getProductCode() != null && draft.getTierCode() != null && !draft.getTierCode().isBlank()) {
                existingTierCodesByProduct
                        .computeIfAbsent(draft.getProductCode().trim().toUpperCase(Locale.ROOT), k -> new HashSet<>())
                        .add(draft.getTierCode().trim().toUpperCase(Locale.ROOT));
            }
        }

        // Batch-hydrates Zonal baseline rules once per distinct product in the payload
        Map<String, FareRule> zonalBaselinesByCoord = new HashMap<>();
        if (gridMode == GridMode.ZONAL) {
            Map<String, Set<FareService.ZonePair>> zonePairsByProduct = new LinkedHashMap<>();
            Set<String> productsCreatingTiers = new HashSet<>();
            for (FareChangeRequest req : deduplicatedRequests.values()) {
                String normalizedProduct = req.getProductCode().trim().toUpperCase(Locale.ROOT);
                zonePairsByProduct
                        .computeIfAbsent(normalizedProduct, k -> new LinkedHashSet<>())
                        .add(new FareService.ZonePair(req.getOriginIdentifier(), req.getDestIdentifier()));
                if (req.getActionType() == FareAction.TIER_CREATE) {
                    productsCreatingTiers.add(normalizedProduct);
                }
            }

            String effectivePricingDate = hasPricingDate ? pricingDate : null;
            for (Map.Entry<String, Set<FareService.ZonePair>> entry : zonePairsByProduct.entrySet()) {
                String product = entry.getKey();
                if (productsCreatingTiers.contains(product)) {
                    List<FareRule> fullBaselineRules = fareService.getBaselineZonalFareRules(
                            tenantCode,
                            product,
                            effectivePricingDate,
                            FareService.DEFAULT_FARE_CLASS);
                    Set<String> knownTiers = existingTierCodesByProduct.computeIfAbsent(product, k -> new HashSet<>());
                    for (FareRule rule : fullBaselineRules) {
                        zonalBaselinesByCoord.put(
                                FareService.coordinateKey(
                                        rule.getOriginIdentifier(),
                                        rule.getDestIdentifier(),
                                        rule.getProductCode()),
                                rule);
                        if (rule.getTierCode() != null && !rule.getTierCode().isBlank()) {
                            knownTiers.add(rule.getTierCode().trim().toUpperCase(Locale.ROOT));
                        }
                    }
                } else {
                    Map<String, FareRule> batchRules = fareService.getBaselineZonalFareRulesForCoordinates(
                            activeTenant,
                            product,
                            entry.getValue(),
                            effectivePricingDate);
                    zonalBaselinesByCoord.putAll(batchRules);
                }
            }
        }

        Map<String, String> resolvedAtByOrigin = new HashMap<>();
        List<FareDraft> toSave = new ArrayList<>();
        List<FareDraft> toDelete = new ArrayList<>();

        for (FareChangeRequest req : deduplicatedRequests.values()) {
            Optional<FareRule> baselineRuleOpt;
            if (gridMode == GridMode.ZONAL) {
                String lookupKey = FareService.coordinateKey(
                        req.getOriginIdentifier(),
                        req.getDestIdentifier(),
                        req.getProductCode());
                baselineRuleOpt = Optional.ofNullable(zonalBaselinesByCoord.get(lookupKey));
            } else if (!hasPricingDate) {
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

            String coordKey = FareService.coordinateKey(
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
                    ? req.getTierCode().trim().toUpperCase(Locale.ROOT)
                    : baselineRule.getTierCode();

            if (req.getActionType() == FareAction.TIER_CREATE) {
                validateTierCreateRequest(
                        gridMode,
                        req,
                        baselineRule,
                        resolvedTierCode,
                        normalizedNewPrice,
                        existingTierCodesByProduct);
            }

            // Self-canceling edit guard: if edited back to baseline price and status, delete existing draft
            if (req.getActionType() != FareAction.TIER_CREATE
                    && isSamePrice(normalizedNewPrice, originalPrice)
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
                if (hasPricingDate && existingDraft.getPricingDate() == null) {
                    existingDraft.setPricingDate(pricingDate);
                }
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
                newDraft.setPricingDate(hasPricingDate ? pricingDate : null);
                toSave.add(newDraft);
            }
        }

        if (!toDelete.isEmpty()) {
            fareDraftRepository.deleteAllInBatch(toDelete);
        }
        if (!toSave.isEmpty()) {
            fareDraftRepository.saveAll(toSave);
        }
        if (!toDelete.isEmpty() || !toSave.isEmpty()) {
            changeTracker.markChanged(tenantCode);
        }

        return toSave.size();
    }

    @Transactional(readOnly = true)
    public long countPendingDrafts(String tenantCode) {
        if (tenantCode == null || tenantCode.isBlank()) {
            return 0L;
        }
        return fareDraftRepository.countByTenantCodeAndDraftStatus(
                tenantCode.trim().toUpperCase(Locale.ROOT), DraftStatus.PENDING);
    }

    @Transactional
    public void commitPublishedDrafts(List<FareDraft> publishedDrafts) {

        List<FareDraft> draftsToCommit = new ArrayList<>();

        for (FareDraft publishedDraft : publishedDrafts) {

            FareDraft currentDraft = fareDraftRepository
                    .findById(publishedDraft.getId())
                    .orElseThrow(() -> new IllegalStateException(
                            "Published draft no longer exists: "
                            + publishedDraft.getId()));

            if (!java.util.Objects.equals(publishedDraft.getTenantCode(), currentDraft.getTenantCode())
                    || currentDraft.getDraftStatus() != DraftStatus.PENDING) {

                throw new IllegalStateException(
                        "Invalid draft for finalization: "
                        + currentDraft.getId());
            }

            // Do not commit a draft that was edited during publication.
            if (!java.util.Objects.equals(
                    currentDraft.getUpdatedAt(),
                    publishedDraft.getUpdatedAt())) {

                throw new IllegalStateException(
                        "Draft changed during publication: "
                        + currentDraft.getId());
            }

            currentDraft.setDraftStatus(DraftStatus.COMMITTED);

            draftsToCommit.add(currentDraft);
        }

        if (!draftsToCommit.isEmpty()) {

            fareDraftRepository.saveAll(draftsToCommit);

            draftsToCommit.stream()
                    .map(FareDraft::getTenantCode)
                    .distinct()
                    .forEach(changeTracker::markChanged);
        }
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

    private void validateTierCreateRequest(
            GridMode gridMode,
            FareChangeRequest req,
            FareRule baselineRule,
            String resolvedTierCode,
            BigDecimal normalizedNewPrice,
            Map<String, Set<String>> existingTierCodesByProduct) {
        if (gridMode != GridMode.ZONAL) {
            throw new IllegalArgumentException("Rate tier creation is only supported in Zonal mode.");
        }
        if (resolvedTierCode == null || !resolvedTierCode.matches("^TIER_[A-Z0-9_]+$")) {
            throw new IllegalArgumentException(
                    "A valid tier code (e.g., TIER_D) is required when creating a rate tier.");
        }
        String product = baselineRule.getProductCode().trim().toUpperCase(Locale.ROOT);
        if (existingTierCodesByProduct.getOrDefault(product, Set.of()).contains(resolvedTierCode)) {
            throw new IllegalArgumentException(
                    "Tier code " + resolvedTierCode + " already exists for product " + product + ".");
        }
        if (req.getTargetStatus() != FareStatus.ACTIVE
                || normalizedNewPrice == null
                || normalizedNewPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "New rate tiers must have an ACTIVE status and a price greater than $0.00.");
        }
        if (baselineRule.getStatus() != FareStatus.ACTIVE) {
            throw new IllegalArgumentException(String.format(
                    "Zone pair %s -> %s (%s) is %s and cannot be assigned to a new rate tier.",
                    baselineRule.getOriginIdentifier(),
                    baselineRule.getDestIdentifier(),
                    baselineRule.getProductCode(),
                    baselineRule.getStatus()));
        }
    }
}