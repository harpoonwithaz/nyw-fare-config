package ca.sfu.cmpt276.nywfareconfig.fare.service;

import java.util.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import ca.sfu.cmpt276.nywfareconfig.caracal.CaracalApiClient;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalCatalogDtos;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalCatalogDtos.RateTableGetRequest;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalSimulationDtos;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalSimulationDtos.PriceSimulateRequest;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalZonalDtos;
import ca.sfu.cmpt276.nywfareconfig.fare.dto.*;
import ca.sfu.cmpt276.nywfareconfig.fare.model.DraftStatus;
import ca.sfu.cmpt276.nywfareconfig.fare.model.FareCell;
import ca.sfu.cmpt276.nywfareconfig.fare.model.FareDraft;
import ca.sfu.cmpt276.nywfareconfig.fare.model.GridMode;
import ca.sfu.cmpt276.nywfareconfig.fare.repository.FareDraftRepository;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.Tenant;

@Service
public class FareService {

    private static final Logger log = LoggerFactory.getLogger(FareService.class);

    public static final String DEFAULT_FARE_CLASS = "FULL";
    private static final String DEFAULT_CHANNEL = "UNATTENDED";

    // Price simulate can return 4xx.
    // Lowercased constants to match against lowercased Caracal error messages:
    private static final String NO_PRICE_RULE = "no pricerule matched the resolved dimension context";
    private static final String NOT_SOLD = "not sold";
    private static final String CONDITION = "no rate assignment's condition matches the requested moment or channel";

    private final FareDraftRepository fareDraftRepository;
    private final CaracalApiClient caracalApiClient;

    public FareService(FareDraftRepository fareDraftRepository, CaracalApiClient caracalApiClient) {
        this.fareDraftRepository = fareDraftRepository;
        this.caracalApiClient = caracalApiClient;
    }

    /**
     * Validates and normalizes an incoming UI pricingDate string (YYYY-MM-DD or ISO-8601 offset datetime)
     * into a YYYY-MM-DD date string compatible with HTML date inputs without making any external API calls.
     * Returns null for null/blank input.
     */
    public static String normalizePricingDate(String at) {
        if (at == null || at.isBlank()) {
            return null;
        }
        String trimmed = at.trim();
        try {
            return OffsetDateTime.parse(trimmed).toLocalDate().toString();
        } catch (DateTimeParseException ignored) {
            // Fall through and validate as YYYY-MM-DD
        }

        return parseLocalDate(trimmed, at).toString();
    }

    /**
     * Resolves a pricing date or offset timestamp into an ISO-8601 offset timestamp
     * using the origin terminal's timezone (fetching site metadata only when needed).
     */
    public String resolvePricingTimestamp(String tenantCode, String originSiteCode, String at) {
        if (isBlank(at)) {
            return null;
        }
        String trimmed = at.trim();
        String offsetTimestamp = tryFormatOffsetDateTime(trimmed);
        if (offsetTimestamp != null) {
            return offsetTimestamp;
        }

        // Validate date format before making any network call to Caracal
        LocalDate date = parseLocalDate(trimmed, at);
        ZoneId siteZone = findSiteZoneId(
                caracalApiClient.fetchSites(normalizeCode(tenantCode)),
                normalizeCode(originSiteCode));
        return formatLocalDateAtZone(date, siteZone);
    }

    /**
     * Resolves a pricing date or offset timestamp into an ISO-8601 offset timestamp
     * using the tenant's timezone (first non-null site timezone, e.g., America/Chicago for Metra).
     */
    public String resolveZonalPricingTimestamp(String tenantCode, String at) {
        if (isBlank(at)) {
            return null;
        }
        String trimmed = at.trim();
        String offsetTimestamp = tryFormatOffsetDateTime(trimmed);
        if (offsetTimestamp != null) {
            return offsetTimestamp;
        }

        // Validate date format before making any network call to Caracal
        LocalDate date = parseLocalDate(trimmed, at);
        ZoneId tenantZone = findTenantZoneId(caracalApiClient.fetchSites(normalizeCode(tenantCode)));
        return formatLocalDateAtZone(date, tenantZone);
    }

    /**
     * RAW BASELINE LOOKUP.
     * Never queries FareDraftRepository; returns hasPendingDraft = false.
     */
    public Optional<FareRule> getBaselineFareRule(Tenant tenant, String origin, String dest, String product) {
        return getBaselineFareRule(tenant, origin, dest, product, null, DEFAULT_FARE_CLASS);
    }

    public Optional<FareRule> getBaselineFareRule(
            Tenant tenant, String origin, String dest, String product, String at) {
        return getBaselineFareRule(tenant, origin, dest, product, at, DEFAULT_FARE_CLASS);
    }

    public Optional<FareRule> getBaselineFareRule(
            Tenant tenant, String origin, String dest, String product, String at, String fareClass) {
        if (tenant == null || isBlank(tenant.getCode())
                || isBlank(origin) || isBlank(dest) || isBlank(product)) {
            return Optional.empty();
        }

        String normalizedTenant = normalizeCode(tenant.getCode());
        String normalizedOrigin = normalizeCode(origin);
        String normalizedDest = normalizeCode(dest);
        String normalizedProduct = normalizeCode(product);

        if (tenant.getGridMode() == GridMode.OD) {
            String formattedAt = resolvePricingTimestamp(normalizedTenant, normalizedOrigin, at);
            return simulateOdFareRuleWithFormattedAt(
                    normalizedTenant, normalizedOrigin, normalizedDest, normalizedProduct, formattedAt);
        }

        String normalizedFareClass = normalizeFareClass(fareClass);
        String formattedAt = resolveZonalPricingTimestamp(normalizedTenant, at);
        return simulateZonalFareRuleWithFormattedAt(
                normalizedTenant,
                normalizedOrigin,
                normalizedDest,
                normalizedProduct,
                normalizedFareClass,
                formattedAt);
    }

    /**
     * EFFECTIVE LOOKUP.
     * Returns baseline rule overlaid with any PENDING FareDraft from PostgreSQL.
     */
    public Optional<FareRule> getFareRule(Tenant tenant, String origin, String dest, String product) {
        return getFareRule(tenant, origin, dest, product, null, DEFAULT_FARE_CLASS);
    }

    public Optional<FareRule> getFareRule(
            Tenant tenant, String origin, String dest, String product, String at) {
        return getFareRule(tenant, origin, dest, product, at, DEFAULT_FARE_CLASS);
    }

    public Optional<FareRule> getFareRule(
            Tenant tenant, String origin, String dest, String product, String at, String fareClass) {
        Optional<FareRule> ruleOpt = getBaselineFareRule(tenant, origin, dest, product, at, fareClass);
        if (ruleOpt.isEmpty()) {
            return Optional.empty();
        }

        FareRule rule = ruleOpt.get();
        fareDraftRepository
                .findByTenantCodeAndOriginIdentifierAndDestIdentifierAndProductCodeAndDraftStatus(
                        normalizeCode(tenant.getCode()),
                        rule.getOriginIdentifier(),
                        rule.getDestIdentifier(),
                        rule.getProductCode(),
                        DraftStatus.PENDING)
                .ifPresent(draft -> applyDraftOverlay(rule, draft));

        return Optional.of(rule);
    }

    /**
     * Returns secondary filter options depending on the tenant mode:
     * - O-D Mode: Origin Terminal codes
     * - Zonal Mode: Ticket Product codes
     */
    public List<CatalogOption> getSecondaryFilterOptions(String tenantCode, GridMode gridMode) {
        if (isBlank(tenantCode) || gridMode == null) {
            return List.of();
        }

        String normalizedTenant = normalizeCode(tenantCode);
        switch (gridMode) {
            case GridMode.OD:
                return getSitesCatalog(normalizedTenant);
            case GridMode.ZONAL:
                return getProductsCatalog(normalizedTenant);
            default:
                return List.of();
        }
    }

    /**
     * Builds the structured 2D FareGrid view-model based on the active mode.
     */
    public FareGrid buildGrid(Tenant tenant, String filterValue) {
        return buildGrid(tenant, filterValue, null, DEFAULT_FARE_CLASS);
    }

    public FareGrid buildGrid(Tenant tenant, String filterValue, String at) {
        return buildGrid(tenant, filterValue, at, DEFAULT_FARE_CLASS);
    }

    public FareGrid buildGrid(Tenant tenant, String filterValue, String at, String fareClass) {
        if (tenant == null || isBlank(tenant.getCode()) || isBlank(filterValue)) {
            return null;
        }
        // Fail fast on malformed pricingDate before making any Caracal API calls
        normalizePricingDate(at);

        String normalizedFilter = normalizeCode(filterValue);
        if (tenant.getGridMode() == GridMode.ZONAL) {
            return buildZonalGrid(
                    tenant,
                    normalizedFilter,
                    at,
                    normalizeFareClass(fareClass),
                    new RequestHydrationContext());
        }
        return buildOdGrid(tenant, normalizedFilter, at);
    }

    /**
     * Hydrates the complete Zonal page view (matrix grid, rate tier summaries, and
     * station-to-zone mappings) using a single request-scoped hydration context.
     */
    public ZonalPageView loadZonalPageView(Tenant tenant, String activeProduct, String pricingDate) {
        return loadZonalPageView(tenant, activeProduct, pricingDate, DEFAULT_FARE_CLASS);
    }

    public ZonalPageView loadZonalPageView(
            Tenant tenant,
            String activeProduct,
            String pricingDate,
            String fareClass) {
        if (tenant == null || isBlank(tenant.getCode())) {
            return new ZonalPageView(null, List.of(), Map.of(), null);
        }

        String normalizedTenant = normalizeCode(tenant.getCode());
        RequestHydrationContext context = new RequestHydrationContext();

        FareGrid gridView = null;
        if (!isBlank(activeProduct)) {
            normalizePricingDate(pricingDate);
            gridView = buildZonalGrid(
                    tenant,
                    normalizeCode(activeProduct),
                    pricingDate,
                    normalizeFareClass(fareClass),
                    context);
        }

        try {
            List<StationZoneMappingView> mappings = getStationZoneMappings(normalizedTenant, context);
            Map<CatalogOption, List<StationZoneMappingView>> groups =
                    groupStationZoneMappings(normalizedTenant, mappings, context);
            return new ZonalPageView(gridView, mappings, groups, null);
        } catch (RuntimeException ex) {
            log.warn("Failed to load station-to-zone mappings for tenant {}: {}",
                    normalizedTenant, ex.getMessage());
            String errorMessage = !isBlank(ex.getMessage())
                    ? ex.getMessage()
                    : "Unable to load station-to-zone mappings.";
            return new ZonalPageView(gridView, List.of(), Map.of(), errorMessage);
        }
    }

    /**
     * Builds Point-to-Point (O-D) matrix from normalized FareRule entities.
     * - Rows: Outbound Destination Terminals
     * - Columns: Ticket Products
     */
    private FareGrid buildOdGrid(Tenant tenant, String originSiteCode, String at) {
        String normalizedTenant = normalizeCode(tenant.getCode());
        String normalizedOrigin = normalizeCode(originSiteCode);

        List<CatalogOption> colHeaders = getOdProducts(normalizedTenant).reversed();
        // Follow conventions of the NYW spreadsheet
        List<CaracalCatalogDtos.SiteSummary> sites = caracalApiClient.fetchSites(normalizedTenant);
        List<CatalogOption> outboundDestinations = toOutboundDestinations(sites, normalizedOrigin);
        String formattedAt = formatAt(at, findSiteZoneId(sites, normalizedOrigin));

        Map<String, FareRule> ruleMap = indexRulesByCoordinates(
                getOdFareRulesWithFormattedAt(
                        normalizedTenant, normalizedOrigin, outboundDestinations, colHeaders, formattedAt));

        List<CatalogOption> visibleRowHeaders = new ArrayList<>();
        List<List<FareCell>> rows = new ArrayList<>();

        for (CatalogOption dest : outboundDestinations) {
            List<FareCell> rowCells = new ArrayList<>();
            boolean hasVisibleCell = false;

            for (CatalogOption prod : colHeaders) {
                FareRule rule = ruleMap.get(coordinateKey(normalizedOrigin, dest.code(), prod.code()));
                FareCell cell = toFareCell(rule, dest.code(), prod.code());
                rowCells.add(cell);

                if (cell.getStatus() == FareStatus.ACTIVE || cell.isHasPendingDraft()) {
                    hasVisibleCell = true;
                }
            }

            if (hasVisibleCell) {
                visibleRowHeaders.add(dest);
                rows.add(rowCells);
            }
        }

        return new FareGrid(colHeaders, visibleRowHeaders, rows);
    }

    /**
     * Builds Zone-to-Zone matrix from normalized FareRule entities.
     * - Rows: Origin Zones
     * - Columns: Destination Zones
     */
    private FareGrid buildZonalGrid(
            Tenant tenant,
            String productCode,
            String at,
            String fareClass,
            RequestHydrationContext context) {
        String normalizedTenant = normalizeCode(tenant.getCode());
        String normalizedProduct = normalizeCode(productCode);
        String normalizedFareClass = normalizeFareClass(fareClass);

        List<CatalogOption> zones = context.getZones(caracalApiClient, normalizedTenant);
        if (zones.isEmpty()) {
            return new FareGrid(List.of(), List.of(), List.of());
        }

        String formattedAt = context.resolveZonalPricingTimestamp(caracalApiClient, normalizedTenant, at);
        List<FareRule> rules = getZonalFareRulesWithFormattedAt(
                normalizedTenant, normalizedProduct, zones, normalizedFareClass, formattedAt);
        Map<String, FareRule> ruleMap = indexRulesByCoordinates(rules);
        List<RateTierSummary> rateTiers = summarizeRateTiers(rules);

        List<List<FareCell>> rows = new ArrayList<>();

        for (CatalogOption originZone : zones) {
            List<FareCell> rowCells = new ArrayList<>();
            for (CatalogOption destZone : zones) {
                FareRule rule = ruleMap.get(coordinateKey(originZone.code(), destZone.code(), normalizedProduct));
                rowCells.add(toFareCell(rule, originZone.code(), destZone.code()));
            }
            rows.add(rowCells);
        }

        return new FareGrid(zones, zones, rows, rateTiers);
    }

    /*
     * Aggregates active zonal FareRules by tierCode into sorted RateTierSummary records.
     */
    public List<RateTierSummary> summarizeRateTiers(List<FareRule> rules) {
        if (rules == null || rules.isEmpty()) {
            return List.of();
        }

        Map<String, List<FareRule>> rulesByTier = new TreeMap<>();
        for (FareRule rule : rules) {
            if (rule == null
                    || rule.getStatus() != FareStatus.ACTIVE
                    || rule.getPrice() == null
                    || isBlank(rule.getTierCode())) {
                continue;
            }
            String normalizedTierCode = normalizeCode(rule.getTierCode());
            rulesByTier.computeIfAbsent(normalizedTierCode, key -> new ArrayList<>()).add(rule);
        }

        if (rulesByTier.isEmpty()) {
            return List.of();
        }

        List<RateTierSummary> summaries = new ArrayList<>(rulesByTier.size());
        for (Map.Entry<String, List<FareRule>> entry : rulesByTier.entrySet()) {
            List<FareRule> tierRules = entry.getValue();
            BigDecimal tierPrice = tierRules.get(0).getPrice().setScale(2, RoundingMode.HALF_UP);
            boolean hasPendingDraft = tierRules.stream().anyMatch(FareRule::isHasPendingDraft);
            summaries.add(RateTierSummary.of(entry.getKey(), tierPrice, tierRules.size(), hasPendingDraft));
        }

        return summaries;
    }

    /**
     * Converts a normalized FareRule into a presentation FareCell for the 2D matrix,
     * preserving tierCode and whether the cell has a staged PENDING draft in PostgreSQL.
     */
    private FareCell toFareCell(FareRule rule, String rowKey, String colKey) {
        if (rule == null || rule.getStatus() == null || rule.getStatus() == FareStatus.NA) {
            return new FareCell(null, FareStatus.NA, false, rowKey, colKey, null);
        }
        if (rule.getStatus() == FareStatus.NOT_SOLD || rule.getPrice() == null) {
            return new FareCell(
                    rule.getPrice(),
                    rule.getStatus(),
                    rule.isHasPendingDraft(),
                    rowKey,
                    colKey,
                    rule.getTierCode());
        }

        BigDecimal price = rule.getPrice().setScale(2, RoundingMode.HALF_UP);
        return new FareCell(
                price,
                rule.getStatus(),
                rule.isHasPendingDraft(),
                rowKey,
                colKey,
                rule.getTierCode());
    }

    // =========================================================================
    // DATA PROVIDER METHODS (Baseline + Draft Overlay)
    // =========================================================================

    /**
     * Returns O-D FareRule entities overlaid with any PENDING drafts in PostgreSQL.
     */
    public List<FareRule> getOdFareRules(String tenantCode, String originSiteCode) {
        return getOdFareRules(tenantCode, originSiteCode, null);
    }

    public List<FareRule> getOdFareRules(String tenantCode, String originSiteCode, String at) {
        if (isBlank(tenantCode) || isBlank(originSiteCode)) {
            return List.of();
        }

        List<FareRule> rules = getBaselineOdFareRules(tenantCode, originSiteCode, at);
        applyPendingDraftsToRules(normalizeCode(tenantCode), rules);
        return rules;
    }

    private List<FareRule> getOdFareRulesWithFormattedAt(
            String normalizedTenant,
            String normalizedOrigin,
            List<CatalogOption> destinations,
            List<CatalogOption> products,
            String formattedAt) {
        List<FareRule> rules = getBaselineOdFareRulesWithFormattedAt(
                normalizedTenant, normalizedOrigin, destinations, products, formattedAt);
        applyPendingDraftsToRules(normalizedTenant, rules);
        return rules;
    }

    /**
     * Returns untouched baseline O-D FareRule entities (never overlaid with drafts).
     */
    public List<FareRule> getBaselineOdFareRules(String tenantCode, String originSiteCode) {
        return getBaselineOdFareRules(tenantCode, originSiteCode, null);
    }

    public List<FareRule> getBaselineOdFareRules(String tenantCode, String originSiteCode, String at) {
        if (isBlank(tenantCode) || isBlank(originSiteCode)) {
            return List.of();
        }
        String normalizedTenant = normalizeCode(tenantCode);
        String normalizedOrigin = normalizeCode(originSiteCode);
        List<CaracalCatalogDtos.SiteSummary> sites = caracalApiClient.fetchSites(normalizedTenant);
        List<CatalogOption> destinations = toOutboundDestinations(sites, normalizedOrigin);
        List<CatalogOption> products = getOdProducts(normalizedTenant);
        String formattedAt = formatAt(at, findSiteZoneId(sites, normalizedOrigin));

        return getBaselineOdFareRulesWithFormattedAt(
                normalizedTenant, normalizedOrigin, destinations, products, formattedAt);
    }

    private List<FareRule> getBaselineOdFareRulesWithFormattedAt(
            String normalizedTenant,
            String normalizedOrigin,
            List<CatalogOption> destinations,
            List<CatalogOption> products,
            String formattedAt) {
        Set<String> soldProductCodes = getRateTable(normalizedTenant, normalizedOrigin);
        if (soldProductCodes.isEmpty()) {
            return List.of();
        }

        List<FareRule> rules = new ArrayList<>();

        for (CatalogOption dest : destinations) {
            for (CatalogOption prod : products) {
                String normalizedProduct = normalizeCode(prod.code());
                if (!soldProductCodes.contains(normalizedProduct)) {
                    rules.add(FareRule.od(
                            normalizedTenant,
                            normalizedOrigin,
                            dest.code(),
                            normalizedProduct,
                            null,
                            null,
                            FareStatus.NOT_SOLD));
                    continue;
                }

                simulateOdFareRuleWithFormattedAt(
                        normalizedTenant, normalizedOrigin, dest.code(), normalizedProduct, formattedAt)
                        .ifPresent(rules::add);
            }
        }

        return rules;
    }

    /**
     * Returns Zonal FareRule entities overlaid with any PENDING drafts in PostgreSQL.
     */
    public List<FareRule> getZonalFareRules(String tenantCode, String productCode) {
        return getZonalFareRules(tenantCode, productCode, null, DEFAULT_FARE_CLASS);
    }

    public List<FareRule> getZonalFareRules(
            String tenantCode, String productCode, String at, String fareClass) {
        if (isBlank(tenantCode) || isBlank(productCode)) {
            return List.of();
        }

        String normalizedTenant = normalizeCode(tenantCode);
        List<FareRule> rules = getBaselineZonalFareRules(normalizedTenant, productCode, at, fareClass);
        applyPendingDraftsToRules(normalizedTenant, rules);
        return rules;
    }

    private List<FareRule> getZonalFareRulesWithFormattedAt(
            String normalizedTenant,
            String normalizedProduct,
            List<CatalogOption> zones,
            String normalizedFareClass,
            String formattedAt) {
        List<FareRule> rules = getBaselineZonalFareRulesWithFormattedAt(
                normalizedTenant, normalizedProduct, zones, normalizedFareClass, formattedAt);
        applyPendingDraftsToRules(normalizedTenant, rules);
        return rules;
    }

    /**
     * Returns untouched baseline Zonal FareRule entities (never overlaid with drafts),
     * with rate tiers synthesized from distinct ACTIVE prices in ascending order.
     */
    public List<FareRule> getBaselineZonalFareRules(String tenantCode, String productCode) {
        return getBaselineZonalFareRules(tenantCode, productCode, null, DEFAULT_FARE_CLASS);
    }

    public List<FareRule> getBaselineZonalFareRules(
            String tenantCode, String productCode, String at, String fareClass) {
        if (isBlank(tenantCode) || isBlank(productCode)) {
            return List.of();
        }

        String normalizedTenant = normalizeCode(tenantCode);
        String normalizedProduct = normalizeCode(productCode);
        String normalizedFareClass = normalizeFareClass(fareClass);

        List<CatalogOption> zones = getZones(normalizedTenant);
        if (zones.isEmpty()) {
            return List.of();
        }

        String formattedAt = resolveZonalPricingTimestamp(normalizedTenant, at);
        return getBaselineZonalFareRulesWithFormattedAt(
                normalizedTenant, normalizedProduct, zones, normalizedFareClass, formattedAt);
    }

    public record ZonePair(String originZone, String destZone) {
    }

    /**
     * Batch-resolves baseline Zonal FareRules for a targeted subset of (originZone, destZone)
     * coordinates, resolving the tenant pricing timestamp at most once at the batch boundary.
     * Returns a map keyed by {@code ORIGIN::DEST::PRODUCT}.
     */
    public Map<String, FareRule> getBaselineZonalFareRulesForCoordinates(
            Tenant tenant,
            String productCode,
            Collection<ZonePair> coordinates,
            String at) {
        return getBaselineZonalFareRulesForCoordinates(
                tenant, productCode, coordinates, at, DEFAULT_FARE_CLASS);
    }

    public Map<String, FareRule> getBaselineZonalFareRulesForCoordinates(
            Tenant tenant,
            String productCode,
            Collection<ZonePair> coordinates,
            String at,
            String fareClass) {
        if (tenant == null || isBlank(tenant.getCode()) || isBlank(productCode)
                || coordinates == null || coordinates.isEmpty()) {
            return Map.of();
        }

        String normalizedTenant = normalizeCode(tenant.getCode());
        String normalizedProduct = normalizeCode(productCode);
        String normalizedFareClass = normalizeFareClass(fareClass);

        Set<ZonePair> uniquePairs = new LinkedHashSet<>();
        for (ZonePair pair : coordinates) {
            if (pair == null || isBlank(pair.originZone()) || isBlank(pair.destZone())) {
                continue;
            }
            uniquePairs.add(new ZonePair(
                    normalizeCode(pair.originZone()),
                    normalizeCode(pair.destZone())));
        }

        if (uniquePairs.isEmpty()) {
            return Map.of();
        }

        String formattedAt = resolveZonalPricingTimestamp(normalizedTenant, at);
        Map<String, FareRule> rulesByCoord = new LinkedHashMap<>();
        boolean conditionMismatch = false;

        for (ZonePair pair : uniquePairs) {
            if (conditionMismatch) {
                FareRule notSoldRule = FareRule.zonal(
                        normalizedTenant,
                        pair.originZone(),
                        pair.destZone(),
                        normalizedProduct,
                        null,
                        null,
                        null,
                        FareStatus.NOT_SOLD);
                rulesByCoord.put(
                        coordinateKey(pair.originZone(), pair.destZone(), normalizedProduct),
                        notSoldRule);
                continue;
            }

            Optional<SimulatedFareResult> simOpt = simulateZonalCell(
                    normalizedTenant,
                    pair.originZone(),
                    pair.destZone(),
                    normalizedProduct,
                    normalizedFareClass,
                    formattedAt);
            if (simOpt.isPresent()) {
                SimulatedFareResult sim = simOpt.get();
                FareRule rule = sim.rule();
                rulesByCoord.put(
                        coordinateKey(rule.getOriginIdentifier(), rule.getDestIdentifier(), rule.getProductCode()),
                        rule);
                if (sim.conditionMismatch()) {
                    conditionMismatch = true;
                }
            }
        }

        return rulesByCoord;
    }

    private List<FareRule> getBaselineZonalFareRulesWithFormattedAt(
            String normalizedTenant,
            String normalizedProduct,
            List<CatalogOption> zones,
            String normalizedFareClass,
            String formattedAt) {
        if (zones == null || zones.isEmpty()) {
            return List.of();
        }

        List<FareRule> rules = new ArrayList<>();
        boolean conditionMismatch = false;

        for (CatalogOption originZone : zones) {
            for (CatalogOption destZone : zones) {
                if (conditionMismatch) {
                    rules.add(FareRule.zonal(
                            normalizedTenant,
                            originZone.code(),
                            destZone.code(),
                            normalizedProduct,
                            null,
                            null,
                            null,
                            FareStatus.NOT_SOLD));
                    continue;
                }

                Optional<SimulatedFareResult> simOpt = simulateZonalCell(
                        normalizedTenant,
                        originZone.code(),
                        destZone.code(),
                        normalizedProduct,
                        normalizedFareClass,
                        formattedAt);
                if (simOpt.isPresent()) {
                    SimulatedFareResult sim = simOpt.get();
                    rules.add(sim.rule());
                    if (sim.conditionMismatch()) {
                        conditionMismatch = true;
                    }
                }
            }
        }

        assignBaselineZonalTiers(rules);
        return rules;
    }

    /**
     * Returns ticket product codes for O-D tenants.
     */
    public List<CatalogOption> getOdProducts(String tenantCode) {
        if (isBlank(tenantCode)) {
            return List.of();
        }
        return getProductsCatalog(normalizeCode(tenantCode));
    }

    /**
     * Returns outbound destination terminals for a given origin terminal in O-D mode.
     */
    public List<CatalogOption> getOutboundDestinations(String tenantCode, String originSiteCode) {
        if (isBlank(tenantCode)) {
            return List.of();
        }
        String normalizedOrigin = normalizeCode(originSiteCode);
        return getSitesCatalog(normalizeCode(tenantCode)).stream()
                .filter(destination -> normalizedOrigin == null
                        || !destination.code().equalsIgnoreCase(normalizedOrigin))
                .toList();
    }

    /**
     * Returns ordered fare zones for Zonal tenants (e.g., Zone A - Zone J for Metra).
     */
    public List<CatalogOption> getZones(String tenantCode) {
        if (isBlank(tenantCode)) {
            return List.of();
        }
        return toCatalogOptions(caracalApiClient.fetchZones(normalizeCode(tenantCode)));
    }

    /**
     * Returns fare class options for Zonal tenants (e.g., FULL, REDUCED, SCPP for Metra).
     */
    public List<CatalogOption> getFareClasses(String tenantCode) {
        if (isBlank(tenantCode)) {
            return List.of();
        }
        return toCatalogOptions(caracalApiClient.fetchFareClasses(normalizeCode(tenantCode)));
    }

    /**
     * Hydrates read-only station-to-zone mappings by joining live Caracal sites
     * with zone bindings and zone display labels, sorted alphabetically by station name.
     */
    public List<StationZoneMappingView> getStationZoneMappings(String tenantCode) {
        return getStationZoneMappings(tenantCode, new RequestHydrationContext());
    }

    private List<StationZoneMappingView> getStationZoneMappings(
            String tenantCode,
            RequestHydrationContext context) {
        if (isBlank(tenantCode)) {
            return List.of();
        }

        String normalizedTenant = normalizeCode(tenantCode);
        List<CaracalCatalogDtos.SiteSummary> sites = context.getSites(caracalApiClient, normalizedTenant);
        if (sites.isEmpty()) {
            return List.of();
        }

        Map<String, String> zoneCodeBySite = new HashMap<>();
        List<CaracalZonalDtos.SiteDimensionBinding> bindings =
                caracalApiClient.fetchStationZoneBindings(normalizedTenant);
        if (bindings != null) {
            for (CaracalZonalDtos.SiteDimensionBinding binding : bindings) {
                if (binding == null || isBlank(binding.siteCode()) || isBlank(binding.valueKey())) {
                    continue;
                }
                if (!isBlank(binding.dimensionKey()) && !"ORIGIN_ZONE".equalsIgnoreCase(binding.dimensionKey().trim())) {
                    continue;
                }
                zoneCodeBySite.put(normalizeCode(binding.siteCode()), normalizeCode(binding.valueKey()));
            }
        }

        Map<String, String> zoneNameByCode = new HashMap<>();
        for (CatalogOption zone : context.getZones(caracalApiClient, normalizedTenant)) {
            zoneNameByCode.put(zone.code(), zone.displayName());
        }

        List<StationZoneMappingView> mappings = new ArrayList<>();
        for (CaracalCatalogDtos.SiteSummary site : sites) {
            if (site == null || isBlank(site.siteCode())) {
                continue;
            }
            String siteCode = normalizeCode(site.siteCode());
            String stationName = isBlank(site.name()) ? siteCode : site.name().trim();
            String zoneCode = zoneCodeBySite.get(siteCode);
            String zoneDisplayName = zoneCode != null
                    ? zoneNameByCode.getOrDefault(zoneCode, zoneCode)
                    : "Unassigned";

            mappings.add(new StationZoneMappingView(siteCode, stationName, zoneCode, zoneDisplayName));
        }

        mappings.sort(Comparator
                .comparing(StationZoneMappingView::stationName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(StationZoneMappingView::siteCode));
        return mappings;
    }

    /**
     * Groups hydrated station mappings in zone order (e.g., Zone A - Zone J) for
     * pure-Thymeleaf accordion rendering, appending an Unassigned group only if needed.
     */
    public Map<CatalogOption, List<StationZoneMappingView>> groupStationZoneMappings(
            String tenantCode,
            List<StationZoneMappingView> mappings) {
        return groupStationZoneMappings(tenantCode, mappings, new RequestHydrationContext());
    }

    private Map<CatalogOption, List<StationZoneMappingView>> groupStationZoneMappings(
            String tenantCode,
            List<StationZoneMappingView> mappings,
            RequestHydrationContext context) {
        if (isBlank(tenantCode) || mappings == null || mappings.isEmpty()) {
            return Map.of();
        }

        String normalizedTenant = normalizeCode(tenantCode);
        Map<String, CatalogOption> zoneOptionsByCode = new LinkedHashMap<>();
        Map<CatalogOption, List<StationZoneMappingView>> grouped = new LinkedHashMap<>();
        for (CatalogOption zone : context.getZones(caracalApiClient, normalizedTenant)) {
            zoneOptionsByCode.put(zone.code(), zone);
            grouped.put(zone, new ArrayList<>());
        }

        List<StationZoneMappingView> unassigned = new ArrayList<>();
        for (StationZoneMappingView mapping : mappings) {
            if (isBlank(mapping.zoneCode())) {
                unassigned.add(mapping);
                continue;
            }
            CatalogOption zoneOption = zoneOptionsByCode.computeIfAbsent(
                    mapping.zoneCode(),
                    code -> new CatalogOption(code, mapping.zoneDisplayName()));
            grouped.computeIfAbsent(zoneOption, key -> new ArrayList<>()).add(mapping);
        }

        if (!unassigned.isEmpty()) {
            grouped.put(new CatalogOption("UNASSIGNED", "Unassigned"), unassigned);
        }

        return grouped;
    }

    // =========================================================================
    // CARACAL API CLIENT HELPERS
    // =========================================================================

    private List<CatalogOption> getProductsCatalog(String normalizedTenant) {
        List<CaracalCatalogDtos.ProductSummary> productList = caracalApiClient.fetchProducts(normalizedTenant);
        if (productList == null) {
            return List.of();
        }

        List<CatalogOption> products = new ArrayList<>();
        for (CaracalCatalogDtos.ProductSummary product : productList) {
            if (isBlank(product.code()) || !product.isActive()) {
                continue;
            }

            products.add(new CatalogOption(normalizeCode(product.code()), product.name()));
        }

        return products;
    }

    private List<CatalogOption> getSitesCatalog(String normalizedTenant) {
        List<CaracalCatalogDtos.SiteSummary> siteList = caracalApiClient.fetchSites(normalizedTenant);
        if (siteList == null) {
            return List.of();
        }

        List<CatalogOption> sites = new ArrayList<>();
        for (CaracalCatalogDtos.SiteSummary site : siteList) {
            if (isBlank(site.siteCode())) {
                continue;
            }

            sites.add(new CatalogOption(normalizeCode(site.siteCode()), site.name()));
        }

        return sites;
    }

    private static List<CatalogOption> toCatalogOptions(List<CaracalZonalDtos.DimensionValueSummary> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }

        List<CatalogOption> options = new ArrayList<>();
        for (CaracalZonalDtos.DimensionValueSummary value : values) {
            if (value == null || isBlank(value.key())) {
                continue;
            }
            String normalizedKey = normalizeCode(value.key());
            String displayName = isBlank(value.name()) ? normalizedKey : value.name().trim();
            options.add(new CatalogOption(normalizedKey, displayName));
        }

        return options;
    }

    private Set<String> getRateTable(String normalizedTenant, String normalizedOrigin) {
        Optional<List<CaracalCatalogDtos.RateAssignmentSummary>> rateAssignmentList = caracalApiClient.fetchRateTable(
                new RateTableGetRequest(normalizedTenant, "RT-" + normalizedOrigin));
        if (rateAssignmentList == null || rateAssignmentList.isEmpty()) {
            return Set.of();
        }

        Set<String> soldProductCodes = new HashSet<>();
        for (CaracalCatalogDtos.RateAssignmentSummary assignment : rateAssignmentList.get()) {
            if (isBlank(assignment.productCode())) {
                continue;
            }
            if (!"VALUE".equalsIgnoreCase(assignment.cellType())) {
                continue;
            }

            soldProductCodes.add(normalizeCode(assignment.productCode()));
        }

        return soldProductCodes;
    }

    private Optional<FareRule> simulateOdFareRuleWithFormattedAt(
            String normalizedTenant,
            String normalizedOrigin,
            String normalizedDest,
            String normalizedProduct,
            String formattedAt) {
        Map<String, String> dimensions = Map.of("DEST", normalizedDest);

        CaracalSimulationDtos.PriceSimulationResult simulatedPrice = caracalApiClient.simulatePrice(
                new PriceSimulateRequest(
                        normalizedTenant, normalizedProduct, normalizedOrigin, dimensions, formattedAt));

        return classifySimulationResult(
                simulatedPrice, normalizedTenant, normalizedOrigin, normalizedDest, normalizedProduct)
                .map(result -> FareRule.od(
                        normalizedTenant,
                        normalizedOrigin,
                        normalizedDest,
                        normalizedProduct,
                        result.priceRuleSetName(),
                        null,
                        result.price(),
                        result.status()));
    }

    private Optional<FareRule> simulateZonalFareRuleWithFormattedAt(
            String normalizedTenant,
            String normalizedOriginZone,
            String normalizedDestZone,
            String normalizedProduct,
            String normalizedFareClass,
            String formattedAt) {
        return simulateZonalCell(
                normalizedTenant,
                normalizedOriginZone,
                normalizedDestZone,
                normalizedProduct,
                normalizedFareClass,
                formattedAt)
                .map(SimulatedFareResult::rule);
    }

    private Optional<SimulatedFareResult> simulateZonalCell(
            String normalizedTenant,
            String normalizedOriginZone,
            String normalizedDestZone,
            String normalizedProduct,
            String normalizedFareClass,
            String formattedAt) {
        Map<String, String> dimensions = Map.of(
                "ORIGIN_ZONE", normalizedOriginZone,
                "DEST_ZONE", normalizedDestZone,
                "FARE_CLASS", normalizedFareClass);

        CaracalSimulationDtos.PriceSimulationResult simulatedPrice = caracalApiClient.simulatePrice(
                new PriceSimulateRequest(
                        normalizedTenant,
                        normalizedProduct,
                        null,
                        dimensions,
                        formattedAt,
                        DEFAULT_CHANNEL));

        return classifySimulationResult(
                simulatedPrice, normalizedTenant, normalizedOriginZone, normalizedDestZone, normalizedProduct)
                .map(result -> new SimulatedFareResult(
                        FareRule.zonal(
                                normalizedTenant,
                                normalizedOriginZone,
                                normalizedDestZone,
                                normalizedProduct,
                                result.priceRuleSetName(),
                                null,
                                result.price(),
                                result.status()),
                        result.conditionMismatch()));
    }

    private Optional<ClassifiedSimulation> classifySimulationResult(
            CaracalSimulationDtos.PriceSimulationResult simulatedPrice,
            String normalizedTenant,
            String origin,
            String dest,
            String normalizedProduct) {
        if (simulatedPrice == null) {
            return Optional.empty();
        }

        if (simulatedPrice.response() == null || simulatedPrice.response().pricing() == null) {
            String msg = simulatedPrice.errorMessage() != null
                    ? simulatedPrice.errorMessage().toLowerCase(Locale.ROOT)
                    : "";

            if (msg.contains(CONDITION)) {
                return Optional.of(new ClassifiedSimulation(null, null, FareStatus.NOT_SOLD, true));
            }

            if (msg.contains(NOT_SOLD)) {
                return Optional.of(new ClassifiedSimulation(null, null, FareStatus.NOT_SOLD, false));
            }

            if (!msg.contains(NO_PRICE_RULE)) {
                log.warn("Unrecognized Caracal 4xx response for {} {}->{} ({}): {}",
                        normalizedTenant, origin, dest, normalizedProduct,
                        simulatedPrice.errorMessage());
            }

            return Optional.of(new ClassifiedSimulation(null, null, FareStatus.NA, false));
        }

        CaracalSimulationDtos.PricingDetail fare = simulatedPrice.response().pricing();
        if (fare.total() == null) {
            log.warn("Caracal returned null total for {} {}->{} ({}); treating as N/A.",
                    normalizedTenant, origin, dest, normalizedProduct);
            return Optional.of(new ClassifiedSimulation(fare.priceRuleSetName(), null, FareStatus.NA, false));
        }

        BigDecimal total = fare.total().setScale(2, RoundingMode.HALF_UP);
        return Optional.of(new ClassifiedSimulation(fare.priceRuleSetName(), total, FareStatus.ACTIVE, false));
    }

    // =========================================================================
    // INTERNAL HELPERS & COORDINATE INDEXING
    // =========================================================================

    /**
     * Synthesizes sequential rate tier codes (TIER_A, TIER_B, ...) by grouping
     * distinct ACTIVE baseline prices in ascending order before draft overlay.
     */
    private void assignBaselineZonalTiers(List<FareRule> rules) {
        if (rules == null || rules.isEmpty()) {
            return;
        }

        TreeSet<BigDecimal> distinctPrices = new TreeSet<>();
        for (FareRule rule : rules) {
            if (rule.getStatus() == FareStatus.ACTIVE && rule.getPrice() != null) {
                distinctPrices.add(rule.getPrice().setScale(2, RoundingMode.HALF_UP));
            }
        }

        if (distinctPrices.isEmpty()) {
            return;
        }

        Map<BigDecimal, String> priceToTierCode = new HashMap<>();
        int index = 0;
        for (BigDecimal price : distinctPrices) {
            priceToTierCode.put(price, toTierCode(index++));
        }

        for (FareRule rule : rules) {
            if (rule.getStatus() == FareStatus.ACTIVE && rule.getPrice() != null) {
                BigDecimal scaledPrice = rule.getPrice().setScale(2, RoundingMode.HALF_UP);
                rule.setTierCode(priceToTierCode.get(scaledPrice));
            }
        }
    }

    private static String toTierCode(int index) {
        if (index < 26) {
            return "TIER_" + (char) ('A' + index);
        }
        return "TIER_" + (index + 1);
    }

    private List<CatalogOption> toOutboundDestinations(
            List<CaracalCatalogDtos.SiteSummary> siteList,
            String normalizedOrigin) {
        if (siteList == null) {
            return List.of();
        }

        List<CatalogOption> destinations = new ArrayList<>();
        for (CaracalCatalogDtos.SiteSummary site : siteList) {
            if (isBlank(site.siteCode())) {
                continue;
            }
            String normalizedSiteCode = normalizeCode(site.siteCode());
            if (normalizedOrigin != null && normalizedSiteCode.equalsIgnoreCase(normalizedOrigin)) {
                continue;
            }
            destinations.add(new CatalogOption(normalizedSiteCode, site.name()));
        }
        return destinations;
    }

    private ZoneId findSiteZoneId(List<CaracalCatalogDtos.SiteSummary> sites, String normalizedSiteCode) {
        if (sites == null || isBlank(normalizedSiteCode)) {
            return ZoneOffset.UTC;
        }
        for (CaracalCatalogDtos.SiteSummary site : sites) {
            if (site.siteCode() != null
                    && site.siteCode().trim().equalsIgnoreCase(normalizedSiteCode)
                    && site.timezone() != null) {
                return site.timezone();
            }
        }
        return ZoneOffset.UTC;
    }

    private static ZoneId findTenantZoneId(List<CaracalCatalogDtos.SiteSummary> sites) {
        if (sites == null) {
            return ZoneOffset.UTC;
        }
        for (CaracalCatalogDtos.SiteSummary site : sites) {
            if (site != null && site.timezone() != null) {
                return site.timezone();
            }
        }
        return ZoneOffset.UTC;
    }

    private String formatAt(String at, ZoneId zoneId) {
        if (isBlank(at)) {
            return null;
        }
        String trimmed = at.trim();
        String offsetTimestamp = tryFormatOffsetDateTime(trimmed);
        if (offsetTimestamp != null) {
            return offsetTimestamp;
        }

        LocalDate date = parseLocalDate(trimmed, at);
        return formatLocalDateAtZone(date, zoneId);
    }

    private static String tryFormatOffsetDateTime(String trimmed) {
        try {
            return OffsetDateTime.parse(trimmed).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static LocalDate parseLocalDate(String trimmed, String rawInput) {
        try {
            return LocalDate.parse(trimmed);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException(
                    "Invalid pricing date format (expected YYYY-MM-DD or ISO-8601 offset datetime): " + rawInput, ex);
        }
    }

    private static String formatLocalDateAtZone(LocalDate date, ZoneId zoneId) {
        ZoneId effectiveZone = zoneId != null ? zoneId : ZoneOffset.UTC;
        return date.atTime(LocalTime.of(10, 0))
                .atZone(effectiveZone)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String normalizeCode(String value) {
        return value == null ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeFareClass(String fareClass) {
        return isBlank(fareClass) ? DEFAULT_FARE_CLASS : normalizeCode(fareClass);
    }

    private Map<String, FareRule> indexRulesByCoordinates(List<FareRule> rules) {
        Map<String, FareRule> map = new LinkedHashMap<>();
        for (FareRule rule : rules) {
            String key = coordinateKey(
                    rule.getOriginIdentifier(),
                    rule.getDestIdentifier(),
                    rule.getProductCode());
            map.put(key, rule);
        }
        return map;
    }

    static String coordinateKey(String origin, String dest, String product) {
        return origin.trim().toUpperCase(Locale.ROOT)
                + "::" + dest.trim().toUpperCase(Locale.ROOT)
                + "::" + product.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Batch-fetches PENDING drafts for the tenant in 1 query and overlays matching rules.
     */
    private void applyPendingDraftsToRules(String normalizedTenant, List<FareRule> rules) {
        if (fareDraftRepository == null || rules.isEmpty()) {
            return;
        }

        List<FareDraft> pendingDrafts = fareDraftRepository.findByTenantCodeAndDraftStatus(
                normalizedTenant, DraftStatus.PENDING);
        if (pendingDrafts.isEmpty()) {
            return;
        }

        Map<String, FareDraft> draftMap = new HashMap<>();
        for (FareDraft draft : pendingDrafts) {
            String key = coordinateKey(
                    draft.getOriginIdentifier(),
                    draft.getDestIdentifier(),
                    draft.getProductCode());
            draftMap.put(key, draft);
        }

        for (FareRule rule : rules) {
            String key = coordinateKey(
                    rule.getOriginIdentifier(),
                    rule.getDestIdentifier(),
                    rule.getProductCode());
            FareDraft matchingDraft = draftMap.get(key);
            if (matchingDraft != null) {
                applyDraftOverlay(rule, matchingDraft);
            }
        }
    }

    /**
     * OVERLAY HELPER (Mutates FareRule in-place when a PENDING FareDraft matches).
     */
    private void applyDraftOverlay(FareRule rule, FareDraft draft) {
        rule.setPrice(draft.getDraftPrice());
        rule.setStatus(draft.getTargetStatus());
        if (draft.getTierCode() != null && !draft.getTierCode().isBlank()) {
            rule.setTierCode(draft.getTierCode());
        }
        rule.setHasPendingDraft(true);
    }

    /**
     * Ephemeral, request-scoped hydration state for a single Zonal request.
     * Never store as a Spring bean field or share across requests.
     */
    static final class RequestHydrationContext {

        private List<CaracalCatalogDtos.SiteSummary> sites;
        private boolean sitesLoaded;
        private ZoneId tenantZoneId;
        private List<CatalogOption> zones;
        private boolean zonesLoaded;

        List<CaracalCatalogDtos.SiteSummary> getSites(
                CaracalApiClient caracalApiClient,
                String normalizedTenant) {
            if (!sitesLoaded) {
                List<CaracalCatalogDtos.SiteSummary> fetched = caracalApiClient.fetchSites(normalizedTenant);
                sites = fetched != null ? fetched : List.of();
                sitesLoaded = true;
            }
            return sites;
        }

        ZoneId getTenantZoneId(
                CaracalApiClient caracalApiClient,
                String normalizedTenant) {
            if (tenantZoneId == null) {
                tenantZoneId = findTenantZoneId(getSites(caracalApiClient, normalizedTenant));
            }
            return tenantZoneId;
        }

        String resolveZonalPricingTimestamp(
                CaracalApiClient caracalApiClient,
                String normalizedTenant,
                String at) {
            if (isBlank(at)) {
                return null;
            }
            String trimmed = at.trim();
            String offsetTimestamp = tryFormatOffsetDateTime(trimmed);
            if (offsetTimestamp != null) {
                return offsetTimestamp;
            }

            LocalDate date = parseLocalDate(trimmed, at);
            ZoneId zone = getTenantZoneId(caracalApiClient, normalizedTenant);
            return formatLocalDateAtZone(date, zone);
        }

        List<CatalogOption> getZones(
                CaracalApiClient caracalApiClient,
                String normalizedTenant) {
            if (!zonesLoaded) {
                zones = toCatalogOptions(caracalApiClient.fetchZones(normalizedTenant));
                zonesLoaded = true;
            }
            return zones;
        }
    }

    private record ClassifiedSimulation(
            String priceRuleSetName,
            BigDecimal price,
            FareStatus status,
            boolean conditionMismatch) {
    }

    private record SimulatedFareResult(FareRule rule, boolean conditionMismatch) {
    }
}