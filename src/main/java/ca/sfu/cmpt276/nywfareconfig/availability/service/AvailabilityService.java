package ca.sfu.cmpt276.nywfareconfig.availability.service;

import ca.sfu.cmpt276.nywfareconfig.availability.dto.AvailabilityDraftDTO;
import ca.sfu.cmpt276.nywfareconfig.availability.dto.ProductAvailabilityView;
import ca.sfu.cmpt276.nywfareconfig.availability.model.AvailabilityRule;
import ca.sfu.cmpt276.nywfareconfig.availability.model.TemporalCondition;
import ca.sfu.cmpt276.nywfareconfig.availability.repository.AvailabilityRuleRepository;
import ca.sfu.cmpt276.nywfareconfig.caracal.CaracalApiClient;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalCatalogDtos;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalSimulationDtos;
import ca.sfu.cmpt276.nywfareconfig.caracal.dto.CaracalZonalDtos;
import ca.sfu.cmpt276.nywfareconfig.fare.dto.FareStatus;
import ca.sfu.cmpt276.nywfareconfig.fare.model.DraftStatus;
import ca.sfu.cmpt276.nywfareconfig.fare.model.FareDraft;
import ca.sfu.cmpt276.nywfareconfig.fare.model.GridMode;
import ca.sfu.cmpt276.nywfareconfig.fare.repository.FareDraftRepository;
import ca.sfu.cmpt276.nywfareconfig.security.ActorService;
import ca.sfu.cmpt276.nywfareconfig.tenant.model.Tenant;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class AvailabilityService {

    private static final String DEFAULT_CHANNEL = "UNATTENDED";
    private static final String DEFAULT_FARE_CLASS = "FULL";

    public record StationOption(String code, String name) {}

    public record AvailabilityPageData(
            List<StationOption> terminals,
            List<StationOption> connectedDestinations,
            String resolvedSite,
            String resolvedDest,
            String routeCode,
            ProductAvailabilityView availabilityView
    ) {}

    private final AvailabilityRuleRepository availabilityRuleRepository;
    private final FareDraftRepository fareDraftRepository;
    private final CaracalApiClient caracalApiClient;
    private final ActorService actorService;

    public AvailabilityService(AvailabilityRuleRepository availabilityRuleRepository,
                               FareDraftRepository fareDraftRepository,
                               CaracalApiClient caracalApiClient,
                               ActorService actorService) {
        this.availabilityRuleRepository = availabilityRuleRepository;
        this.fareDraftRepository = fareDraftRepository;
        this.caracalApiClient = caracalApiClient;
        this.actorService = actorService;
    }

    /**
     * Single-pass page hydration: fetches sites, products, and RT-<origin> at most once per request
     * and caches destination simulations so selected routes are never simulated twice.
     */
    @Transactional(readOnly = true)
    public AvailabilityPageData loadAvailabilityPage(Tenant tenant,
                                                     String candidateSite,
                                                     String candidateDest,
                                                     LocalDate effectiveDate) {
        String normalizedTenant = normalizeCode(tenant.getCode());
        LocalDate resolvedDate = effectiveDate != null ? effectiveDate : LocalDate.now();

        List<CaracalCatalogDtos.SiteSummary> rawSites = caracalApiClient.fetchSites(normalizedTenant);
        List<StationOption> terminals = toStationOptions(rawSites);
        if (terminals.isEmpty()) {
            return new AvailabilityPageData(List.of(), List.of(), null, AvailabilityRule.ALL_ROUTES, AvailabilityRule.ALL_ROUTES, null);
        }

        String resolvedSite = terminals.get(0).code();
        if (candidateSite != null && !candidateSite.isBlank()) {
            for (StationOption option : terminals) {
                if (option.code().equalsIgnoreCase(candidateSite.trim())) {
                    resolvedSite = option.code();
                    break;
                }
            }
        }

        List<CaracalCatalogDtos.ProductSummary> catalogProducts = caracalApiClient.fetchProducts(normalizedTenant);
        List<String> activeProductCodes = new ArrayList<>();
        Map<String, String> productNames = new LinkedHashMap<>();
        if (catalogProducts != null) {
            for (CaracalCatalogDtos.ProductSummary prod : catalogProducts) {
                if (prod == null || !prod.isActive() || prod.code() == null || prod.code().isBlank()) {
                    continue;
                }
                String code = normalizeCode(prod.code());
                activeProductCodes.add(code);
                productNames.put(code, (prod.name() == null || prod.name().isBlank()) ? code : prod.name().trim());
            }
        }

        List<CaracalCatalogDtos.RateAssignmentSummary> originRateTable = List.of();
        if (tenant.getGridMode() == GridMode.OD) {
            originRateTable = caracalApiClient.fetchRateTable(
                    new CaracalCatalogDtos.RateTableGetRequest(normalizedTenant, "RT-" + resolvedSite))
                    .orElse(List.of());
        }

        List<StationOption> connectedDestinations = List.of();
        String resolvedDest = AvailabilityRule.ALL_ROUTES;
        Map<String, Map<String, CaracalSimulationDtos.PriceSimulationResult>> cachedOdSimulations = new HashMap<>();

        if (tenant.getGridMode() == GridMode.OD) {
            ZoneId originZone = findSiteZoneId(rawSites, resolvedSite);
            String formattedAt = formatPricingTimestamp(resolvedDate, originZone);
            connectedDestinations = computeConnectedDestinations(
                    normalizedTenant, resolvedSite, terminals, activeProductCodes, originRateTable, formattedAt, cachedOdSimulations);

            if (candidateDest != null
                    && !candidateDest.isBlank()
                    && !AvailabilityRule.ALL_ROUTES.equalsIgnoreCase(candidateDest.trim())
                    && !resolvedSite.equalsIgnoreCase(candidateDest.trim())) {
                for (StationOption connected : connectedDestinations) {
                    if (connected.code().equalsIgnoreCase(candidateDest.trim())) {
                        resolvedDest = connected.code();
                        break;
                    }
                }
            }
        }

        String routeCode = AvailabilityRule.ALL_ROUTES.equals(resolvedDest)
                ? AvailabilityRule.ALL_ROUTES
                : resolvedSite + "->" + resolvedDest;

        ProductAvailabilityView view = buildProductAvailabilityView(
                tenant,
                normalizedTenant,
                resolvedSite,
                routeCode,
                resolvedDate,
                rawSites,
                activeProductCodes,
                productNames,
                originRateTable,
                cachedOdSimulations.getOrDefault(resolvedDest, Map.of()));

        return new AvailabilityPageData(terminals, connectedDestinations, resolvedSite, resolvedDest, routeCode, view);
    }

    public List<StationOption> getStationsForTenant(String tenantCode) {
        return toStationOptions(caracalApiClient.fetchSites(normalizeCode(tenantCode)));
    }

    public List<StationOption> getConnectedDestinations(String tenantCode,
                                                        String originSiteCode,
                                                        List<StationOption> allStations,
                                                        LocalDate targetDate) {
        String normalizedTenant = normalizeCode(tenantCode);
        String normalizedOrigin = normalizeCode(originSiteCode);
        List<CaracalCatalogDtos.SiteSummary> rawSites = caracalApiClient.fetchSites(normalizedTenant);
        List<CaracalCatalogDtos.ProductSummary> products = caracalApiClient.fetchProducts(normalizedTenant);
        List<String> activeProducts = (products == null ? List.<CaracalCatalogDtos.ProductSummary>of() : products)
                .stream()
                .filter(p -> p != null && p.isActive() && p.code() != null && !p.code().isBlank())
                .map(p -> normalizeCode(p.code()))
                .toList();
        List<CaracalCatalogDtos.RateAssignmentSummary> rateTable = caracalApiClient.fetchRateTable(
                new CaracalCatalogDtos.RateTableGetRequest(normalizedTenant, "RT-" + normalizedOrigin))
                .orElse(List.of());
        String formattedAt = formatPricingTimestamp(targetDate, findSiteZoneId(rawSites, normalizedOrigin));
        return computeConnectedDestinations(
                normalizedTenant, normalizedOrigin, allStations, activeProducts, rateTable, formattedAt, new HashMap<>());
    }

    @Transactional(readOnly = true)
    public ProductAvailabilityView getProductAvailability(Tenant tenant,
                                                          String siteCode,
                                                          String routeCode,
                                                          LocalDate targetDate) {
        String normalizedTenant = normalizeCode(tenant.getCode());
        String normalizedSite = normalizeCode(siteCode);
        String normalizedRoute = normalizeRouteCode(routeCode);
        LocalDate effectiveDate = targetDate != null ? targetDate : LocalDate.now();

        List<CaracalCatalogDtos.SiteSummary> rawSites = caracalApiClient.fetchSites(normalizedTenant);
        List<CaracalCatalogDtos.ProductSummary> catalogProducts = caracalApiClient.fetchProducts(normalizedTenant);
        List<String> activeProductCodes = new ArrayList<>();
        Map<String, String> productNames = new LinkedHashMap<>();
        if (catalogProducts != null) {
            for (CaracalCatalogDtos.ProductSummary prod : catalogProducts) {
                if (prod == null || !prod.isActive() || prod.code() == null || prod.code().isBlank()) {
                    continue;
                }
                String code = normalizeCode(prod.code());
                activeProductCodes.add(code);
                productNames.put(code, (prod.name() == null || prod.name().isBlank()) ? code : prod.name().trim());
            }
        }

        List<CaracalCatalogDtos.RateAssignmentSummary> originRateTable = tenant.getGridMode() == GridMode.OD
                ? caracalApiClient.fetchRateTable(
                        new CaracalCatalogDtos.RateTableGetRequest(normalizedTenant, "RT-" + normalizedSite))
                        .orElse(List.of())
                : List.of();

        return buildProductAvailabilityView(
                tenant, normalizedTenant, normalizedSite, normalizedRoute, effectiveDate,
                rawSites, activeProductCodes, productNames, originRateTable, Map.of());
    }

    private List<StationOption> computeConnectedDestinations(
            String normalizedTenant,
            String normalizedOrigin,
            List<StationOption> allStations,
            List<String> activeProductCodes,
            List<CaracalCatalogDtos.RateAssignmentSummary> originRateTable,
            String formattedAt,
            Map<String, Map<String, CaracalSimulationDtos.PriceSimulationResult>> simulationCache) {
        if (activeProductCodes.isEmpty()) {
            return List.of();
        }

        Set<String> activeSet = new LinkedHashSet<>(activeProductCodes);
        Set<String> sellableProducts = new LinkedHashSet<>();
        for (CaracalCatalogDtos.RateAssignmentSummary entry : originRateTable) {
            if (entry != null && entry.productCode() != null && "VALUE".equalsIgnoreCase(entry.cellType())) {
                String code = normalizeCode(entry.productCode());
                if (activeSet.contains(code)) {
                    sellableProducts.add(code);
                }
            }
        }
        if (sellableProducts.isEmpty() && originRateTable.isEmpty()) {
            sellableProducts.addAll(activeProductCodes);
        }
        if (sellableProducts.isEmpty()) {
            return List.of();
        }

        List<StationOption> connected = new ArrayList<>();
        for (StationOption candidate : allStations) {
            if (candidate == null || normalizedOrigin.equals(candidate.code())) {
                continue;
            }
            boolean hasRoute = false;
            Map<String, CaracalSimulationDtos.PriceSimulationResult> destResults = new HashMap<>();
            for (String productCode : sellableProducts) {
                CaracalSimulationDtos.PriceSimulationResult sim = caracalApiClient.simulatePrice(
                        new CaracalSimulationDtos.PriceSimulateRequest(
                                normalizedTenant,
                                productCode,
                                normalizedOrigin,
                                Map.of("ORIGIN", normalizedOrigin, "DEST", candidate.code()),
                                formattedAt,
                                DEFAULT_CHANNEL));
                destResults.put(productCode, sim);
                if (isServedSimulationResult(sim)) {
                    hasRoute = true;
                }
            }
            if (hasRoute) {
                connected.add(candidate);
                simulationCache.put(candidate.code(), destResults);
            }
        }
        return connected;
    }

    private boolean isServedSimulationResult(CaracalSimulationDtos.PriceSimulationResult sim) {
        if (sim == null) {
            return false;
        }
        if (sim.response() != null && sim.response().pricing() != null && sim.response().pricing().total() != null) {
            return true;
        }
        String err = sim.errorMessage() != null ? sim.errorMessage().toLowerCase(Locale.ROOT) : "";
        return err.contains("not sold") || err.contains("not_sold") || err.contains("condition");
    }

    private ProductAvailabilityView buildProductAvailabilityView(
            Tenant tenant,
            String normalizedTenant,
            String normalizedSite,
            String normalizedRoute,
            LocalDate effectiveDate,
            List<CaracalCatalogDtos.SiteSummary> rawSites,
            List<String> rawProductCodes,
            Map<String, String> productNames,
            List<CaracalCatalogDtos.RateAssignmentSummary> originRateTable,
            Map<String, CaracalSimulationDtos.PriceSimulationResult> precomputedDestSims) {

        Map<String, Boolean> baselineAvailable = new LinkedHashMap<>();
        Map<String, String> statusReasons = new LinkedHashMap<>();
        for (String prod : rawProductCodes) {
            baselineAvailable.put(prod, false);
            statusReasons.put(prod, "NOT_SOLD");
        }

        if (tenant.getGridMode() == GridMode.ZONAL) {
            ZoneId tenantZone = findTenantZoneId(rawSites);
            String formattedAt = formatPricingTimestamp(effectiveDate, tenantZone);
            populateZonalAvailability(normalizedTenant, normalizedSite, rawProductCodes, formattedAt, baselineAvailable, statusReasons);
        } else {
            ZoneId originZone = findSiteZoneId(rawSites, normalizedSite);
            String formattedAt = formatPricingTimestamp(effectiveDate, originZone);
            populateOdAvailability(normalizedTenant, normalizedSite, normalizedRoute, rawProductCodes,
                    originRateTable, precomputedDestSims, formattedAt, baselineAvailable, statusReasons);
        }

        // Overlay pending O-D FareDrafts only when both origin and specific destination match
        // (Zonal FareDrafts are zone-pair scoped and never overwrite station-wide availability)
        String selectedDest = extractDestinationFromRoute(normalizedRoute);
        if (tenant.getGridMode() == GridMode.OD && selectedDest != null) {
            List<FareDraft> tenantFareDrafts = fareDraftRepository.findByTenantCodeAndDraftStatus(
                    normalizedTenant, DraftStatus.PENDING);
            if (tenantFareDrafts != null) {
                for (FareDraft fd : tenantFareDrafts) {
                    if (fd == null || fd.getProductCode() == null) {
                        continue;
                    }
                    String prod = normalizeCode(fd.getProductCode());
                    if (!baselineAvailable.containsKey(prod)) {
                        continue;
                    }
                    String draftOrigin = normalizeCode(fd.getOriginIdentifier());
                    String draftDest = normalizeCode(fd.getDestIdentifier());
                    if (!normalizedSite.equals(draftOrigin) || !selectedDest.equals(draftDest)) {
                        continue;
                    }
                    if (fd.getTargetStatus() == FareStatus.ACTIVE) {
                        baselineAvailable.put(prod, true);
                        statusReasons.put(prod, "FARE_DRAFT_ACTIVE");
                    } else if (fd.getTargetStatus() == FareStatus.NOT_SOLD || fd.getTargetStatus() == FareStatus.NA) {
                        baselineAvailable.put(prod, false);
                        statusReasons.put(prod, "FARE_DRAFT_" + fd.getTargetStatus().name());
                    }
                }
            }
        }

        // Load PostgreSQL AvailabilityRules: terminal-wide (ALL) overlaid by route-specific rules
        List<AvailabilityRule> siteRules = availabilityRuleRepository.findByTenantCodeAndSiteCode(normalizedTenant, normalizedSite);
        Map<String, AvailabilityRule> effectiveRules = new LinkedHashMap<>();
        for (AvailabilityRule rule : siteRules) {
            if (AvailabilityRule.ALL_ROUTES.equals(normalizeRouteCode(rule.getRouteCode()))) {
                effectiveRules.put(normalizeCode(rule.getProductCode()), rule);
            }
        }
        if (!AvailabilityRule.ALL_ROUTES.equals(normalizedRoute)) {
            for (AvailabilityRule rule : siteRules) {
                if (normalizedRoute.equals(normalizeRouteCode(rule.getRouteCode()))) {
                    effectiveRules.put(normalizeCode(rule.getProductCode()), rule);
                }
            }
        }

        Map<String, Boolean> effectiveAvailability = new LinkedHashMap<>();
        Map<String, String> conditionSummaries = new LinkedHashMap<>();
        Map<String, String> conditionTypes = new LinkedHashMap<>();
        Map<String, String> conditionDays = new LinkedHashMap<>();
        Map<String, String> conditionStartTimes = new LinkedHashMap<>();
        Map<String, String> conditionEndTimes = new LinkedHashMap<>();
        Map<String, String> conditionStartDates = new LinkedHashMap<>();
        Map<String, String> conditionEndDates = new LinkedHashMap<>();
        Set<String> pendingDraftProducts = new LinkedHashSet<>();
        Set<String> phasedOutProducts = new LinkedHashSet<>();
        Set<String> closedOnDateProducts = new LinkedHashSet<>();

        for (String prod : rawProductCodes) {
            AvailabilityRule rule = effectiveRules.get(prod);
            boolean isAvail = baselineAvailable.getOrDefault(prod, false);

            if (rule != null) {
                if (rule.isPendingPublish()) {
                    pendingDraftProducts.add(prod);
                }
                if (rule.isPhasedOut()) {
                    phasedOutProducts.add(prod);
                    isAvail = false;
                    statusReasons.put(prod, "PHASED_OUT");
                } else {
                    isAvail = rule.isAvailable();
                    statusReasons.put(prod, isAvail ? "AVAILABLE" : "UNAVAILABLE");
                }

                TemporalCondition cond = rule.getTemporalCondition();
                if (cond != null) {
                    populateConditionMetadata(prod, cond, conditionSummaries, conditionTypes, conditionDays,
                            conditionStartTimes, conditionEndTimes, conditionStartDates, conditionEndDates);
                    if (isAvail && !cond.isActiveOnDate(effectiveDate)) {
                        isAvail = false;
                        closedOnDateProducts.add(prod);
                        statusReasons.put(prod, "OUTSIDE_WINDOW");
                    }
                }
            }

            effectiveAvailability.put(prod, isAvail);
        }

        // Sort: active products first, closed-on-date / phased-out / unavailable below, preserving catalog order within ties
        List<String> sortedProducts = new ArrayList<>(rawProductCodes);
        sortedProducts.sort(Comparator
                .comparing((String p) -> !Boolean.TRUE.equals(effectiveAvailability.get(p)))
                .thenComparing(closedOnDateProducts::contains)
                .thenComparing(phasedOutProducts::contains));

        return new ProductAvailabilityView(
                normalizedTenant,
                normalizedSite,
                normalizedRoute,
                sortedProducts,
                productNames,
                effectiveAvailability,
                statusReasons,
                conditionSummaries,
                conditionTypes,
                conditionDays,
                conditionStartTimes,
                conditionEndTimes,
                conditionStartDates,
                conditionEndDates,
                pendingDraftProducts,
                phasedOutProducts,
                closedOnDateProducts
        );
    }

    private void populateOdAvailability(String tenantCode,
                                        String originSite,
                                        String normalizedRoute,
                                        List<String> productCodes,
                                        List<CaracalCatalogDtos.RateAssignmentSummary> originRateTable,
                                        Map<String, CaracalSimulationDtos.PriceSimulationResult> precomputedDestSims,
                                        String formattedAt,
                                        Map<String, Boolean> baselineAvailable,
                                        Map<String, String> statusReasons) {
        Map<String, String> cellTypes = new HashMap<>();
        for (CaracalCatalogDtos.RateAssignmentSummary assignment : originRateTable) {
            if (assignment != null && assignment.productCode() != null) {
                cellTypes.put(normalizeCode(assignment.productCode()), assignment.cellType());
            }
        }

        String destSite = extractDestinationFromRoute(normalizedRoute);
        for (String prod : productCodes) {
            String cellType = cellTypes.getOrDefault(prod, "NOT_SOLD");
            if (!"VALUE".equalsIgnoreCase(cellType)) {
                baselineAvailable.put(prod, false);
                statusReasons.put(prod, "NOT_SOLD");
                continue;
            }
            if (destSite == null) {
                baselineAvailable.put(prod, true);
                statusReasons.put(prod, "AVAILABLE");
                continue;
            }
            CaracalSimulationDtos.PriceSimulationResult sim = precomputedDestSims.containsKey(prod)
                    ? precomputedDestSims.get(prod)
                    : caracalApiClient.simulatePrice(
                            new CaracalSimulationDtos.PriceSimulateRequest(
                                    tenantCode,
                                    prod,
                                    originSite,
                                    Map.of("ORIGIN", originSite, "DEST", destSite),
                                    formattedAt,
                                    DEFAULT_CHANNEL));
            if (sim != null && sim.response() != null && sim.response().pricing() != null && sim.response().pricing().total() != null) {
                baselineAvailable.put(prod, true);
                statusReasons.put(prod, "AVAILABLE");
            } else {
                baselineAvailable.put(prod, false);
                String err = sim != null && sim.errorMessage() != null ? sim.errorMessage().toLowerCase(Locale.ROOT) : "";
                statusReasons.put(prod, err.contains("condition") ? "OUTSIDE_WINDOW" : "NOT_SOLD");
            }
        }
    }

    private void populateZonalAvailability(String tenantCode,
                                           String stationCode,
                                           List<String> productCodes,
                                           String formattedAt,
                                           Map<String, Boolean> baselineAvailable,
                                           Map<String, String> statusReasons) {
        String originZoneKey = null;
        List<CaracalZonalDtos.SiteDimensionBinding> bindings = caracalApiClient.fetchStationZoneBindings(tenantCode);
        if (bindings != null) {
            for (CaracalZonalDtos.SiteDimensionBinding b : bindings) {
                if (b != null && stationCode.equalsIgnoreCase(b.siteCode())
                        && (b.dimensionKey() == null || "ORIGIN_ZONE".equalsIgnoreCase(b.dimensionKey().trim()))) {
                    originZoneKey = normalizeCode(b.valueKey());
                    break;
                }
            }
        }

        List<CaracalZonalDtos.DimensionValueSummary> zones = caracalApiClient.fetchZones(tenantCode);
        List<String> destZoneKeys = new ArrayList<>();
        if (zones != null) {
            for (CaracalZonalDtos.DimensionValueSummary z : zones) {
                if (z != null && z.key() != null && !z.key().isBlank()) {
                    destZoneKeys.add(normalizeCode(z.key()));
                }
            }
        }

        if (originZoneKey == null && !destZoneKeys.isEmpty()) {
            originZoneKey = destZoneKeys.get(0);
        }
        if (originZoneKey == null) {
            return;
        }
        if (destZoneKeys.isEmpty()) {
            destZoneKeys.add(originZoneKey);
        }

        for (String prod : productCodes) {
            boolean anyZonePairPriced = false;
            boolean sawConditionBlock = false;
            for (String destZoneKey : destZoneKeys) {
                CaracalSimulationDtos.PriceSimulationResult sim = caracalApiClient.simulatePrice(
                        new CaracalSimulationDtos.PriceSimulateRequest(
                                tenantCode,
                                prod,
                                null,
                                Map.of("ORIGIN_ZONE", originZoneKey, "DEST_ZONE", destZoneKey, "FARE_CLASS", DEFAULT_FARE_CLASS),
                                formattedAt,
                                DEFAULT_CHANNEL));
                if (sim != null && sim.response() != null && sim.response().pricing() != null && sim.response().pricing().total() != null) {
                    anyZonePairPriced = true;
                    break;
                }
                String err = sim != null && sim.errorMessage() != null ? sim.errorMessage().toLowerCase(Locale.ROOT) : "";
                if (err.contains("condition")) {
                    sawConditionBlock = true;
                }
            }
            if (anyZonePairPriced) {
                baselineAvailable.put(prod, true);
                statusReasons.put(prod, "AVAILABLE");
            } else {
                baselineAvailable.put(prod, false);
                statusReasons.put(prod, sawConditionBlock ? "OUTSIDE_WINDOW" : "NOT_SOLD");
            }
        }
    }

    @Transactional
    public void stageAvailabilityDrafts(String tenantCode, List<AvailabilityDraftDTO> drafts) {
        if (drafts == null || drafts.isEmpty()) {
            throw new IllegalArgumentException("At least one availability rule draft is required.");
        }
        String normalizedTenant = normalizeCode(tenantCode);
        String actor = actorService.currentActorHeader();
        boolean isClientServices = currentUserIsClientServices();

        for (AvailabilityDraftDTO dto : drafts) {
            String normalizedSite = normalizeCode(dto.getSiteCode());
            String normalizedRoute = normalizeRouteCode(dto.getRouteCode());
            String normalizedProduct = normalizeCode(dto.getProductCode());

            AvailabilityRule rule = availabilityRuleRepository
                    .findByTenantCodeAndSiteCodeAndRouteCodeAndProductCode(
                            normalizedTenant, normalizedSite, normalizedRoute, normalizedProduct)
                    .orElseGet(() -> new AvailabilityRule(
                            normalizedTenant, normalizedSite, normalizedRoute, normalizedProduct, dto.isAvailable()));

            boolean requestedPhasedOut = Boolean.TRUE.equals(dto.getPhasedOut());
            if ((rule.isPhasedOut() || requestedPhasedOut) && !isClientServices) {
                throw new AccessDeniedException(
                        "Only CLIENT_SERVICES administrators can phase out or reactivate products.");
            }

            if (dto.getPhasedOut() != null) {
                rule.setPhasedOut(requestedPhasedOut);
            }
            rule.setAvailable(!rule.isPhasedOut() && dto.isAvailable());
            rule.setPendingPublish(true);
            rule.setUpdatedBy(actor);
            rule.setLastUpdated(LocalDateTime.now());

            if (dto.isClearCondition()) {
                rule.setTemporalCondition(null);
            } else if (dto.getConditionType() != null && !dto.getConditionType().isBlank()) {
                TemporalCondition cond = buildTemporalCondition(dto);
                rule.setTemporalCondition(cond);
            }

            availabilityRuleRepository.save(rule);
        }
    }

    @Transactional
    public void discardSavedDrafts(String tenantCode, String siteCode, String routeCode) {
        String normalizedTenant = normalizeCode(tenantCode);
        String normalizedSite = normalizeCode(siteCode);
        String normalizedRoute = normalizeRouteCode(routeCode);

        List<AvailabilityRule> pendingMatches = availabilityRuleRepository
                .findByTenantCodeAndSiteCodeAndRouteCode(normalizedTenant, normalizedSite, normalizedRoute)
                .stream()
                .filter(AvailabilityRule::isPendingPublish)
                .toList();

        if (!pendingMatches.isEmpty()) {
            availabilityRuleRepository.deleteAll(pendingMatches);
        }
    }

    public boolean isConditionActiveOnDate(TemporalCondition cond, LocalDate date) {
        return cond == null || cond.isActiveOnDate(date);
    }

    private TemporalCondition buildTemporalCondition(AvailabilityDraftDTO dto) {
        String type = dto.getConditionType().trim().toUpperCase(Locale.ROOT);
        LocalTime startTime = parseLocalTime(dto.getStartTime());
        LocalTime endTime = parseLocalTime(dto.getEndTime());

        if ("TEMPORARY_PROMO".equals(type)) {
            LocalDate startDate = parseLocalDate(dto.getStartDate());
            LocalDate endDate = parseLocalDate(dto.getEndDate());
            if (startDate == null || endDate == null) {
                throw new IllegalArgumentException("Start date and end date are required for a temporary promo.");
            }
            if (endDate.isBefore(startDate)) {
                throw new IllegalArgumentException("End date cannot be earlier than start date.");
            }
            TemporalCondition cond = new TemporalCondition();
            cond.setConditionType("TEMPORARY_PROMO");
            cond.setStartDate(startDate);
            cond.setEndDate(endDate);
            cond.setStartTime(startTime);
            cond.setEndTime(endTime);
            return cond;
        }

        List<Integer> days = dto.getDaysOfWeek() != null
                ? new ArrayList<>(new LinkedHashSet<>(dto.getDaysOfWeek()))
                : new ArrayList<>();
        if (days.isEmpty()) {
            throw new IllegalArgumentException("At least one active day of the week must be selected.");
        }
        TemporalCondition cond = new TemporalCondition();
        cond.setConditionType("RECURRING_WEEKLY");
        cond.setDaysOfWeek(days);
        cond.setStartTime(startTime);
        cond.setEndTime(endTime);
        return cond;
    }

    private void populateConditionMetadata(String prod,
                                           TemporalCondition cond,
                                           Map<String, String> summaries,
                                           Map<String, String> types,
                                           Map<String, String> daysMap,
                                           Map<String, String> startTimes,
                                           Map<String, String> endTimes,
                                           Map<String, String> startDates,
                                           Map<String, String> endDates) {
        String type = cond.getConditionType() != null ? cond.getConditionType() : "RECURRING_WEEKLY";
        types.put(prod, type);

        String timeSuffix = "";
        if (cond.getStartTime() != null && cond.getEndTime() != null) {
            String st = cond.getStartTime().toString().substring(0, 5);
            String et = cond.getEndTime().toString().substring(0, 5);
            startTimes.put(prod, st);
            endTimes.put(prod, et);
            timeSuffix = " (" + st + "-" + et + ")";
        }

        if ("TEMPORARY_PROMO".equalsIgnoreCase(type)) {
            String sd = cond.getStartDate() != null ? cond.getStartDate().toString() : "";
            String ed = cond.getEndDate() != null ? cond.getEndDate().toString() : "";
            startDates.put(prod, sd);
            endDates.put(prod, ed);
            summaries.put(prod, "Promo (" + sd + " to " + ed + ")" + timeSuffix);
        } else {
            List<Integer> days = cond.getDaysOfWeek() != null ? cond.getDaysOfWeek() : List.of();
            String joinedNums = days.stream().distinct().sorted().map(String::valueOf).collect(Collectors.joining(","));
            daysMap.put(prod, joinedNums);
            String dayNames = days.stream()
                    .distinct()
                    .sorted()
                    .map(d -> DayOfWeek.of(d).getDisplayName(TextStyle.SHORT, Locale.ENGLISH))
                    .collect(Collectors.joining(", "));
            summaries.put(prod, (dayNames.isEmpty() ? "All Days" : dayNames) + timeSuffix);
        }
    }

    private List<StationOption> toStationOptions(List<CaracalCatalogDtos.SiteSummary> sites) {
        if (sites == null || sites.isEmpty()) {
            return List.of();
        }
        return sites.stream()
                .filter(s -> s != null && s.siteCode() != null && !s.siteCode().isBlank())
                .map(s -> new StationOption(
                        normalizeCode(s.siteCode()),
                        (s.name() == null || s.name().isBlank()) ? normalizeCode(s.siteCode()) : s.name().trim()))
                .toList();
    }

    private ZoneId findSiteZoneId(List<CaracalCatalogDtos.SiteSummary> sites, String siteCode) {
        if (sites != null && siteCode != null) {
            for (CaracalCatalogDtos.SiteSummary s : sites) {
                if (s != null && siteCode.equalsIgnoreCase(s.siteCode()) && s.timezone() != null) {
                    return s.timezone();
                }
            }
        }
        return findTenantZoneId(sites);
    }

    private ZoneId findTenantZoneId(List<CaracalCatalogDtos.SiteSummary> sites) {
        if (sites != null) {
            for (CaracalCatalogDtos.SiteSummary s : sites) {
                if (s != null && s.timezone() != null) {
                    return s.timezone();
                }
            }
        }
        return ZoneOffset.UTC;
    }

    private String formatPricingTimestamp(LocalDate date, ZoneId zoneId) {
        LocalDate resolved = date != null ? date : LocalDate.now();
        ZoneId zone = zoneId != null ? zoneId : ZoneOffset.UTC;
        return resolved.atStartOfDay(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    private String extractDestinationFromRoute(String normalizedRoute) {
        if (normalizedRoute == null || AvailabilityRule.ALL_ROUTES.equals(normalizedRoute)) {
            return null;
        }
        int arrowIdx = normalizedRoute.indexOf("->");
        if (arrowIdx < 0 || arrowIdx + 2 >= normalizedRoute.length()) {
            return null;
        }
        return normalizeCode(normalizedRoute.substring(arrowIdx + 2));
    }

    private boolean currentUserIsClientServices() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getAuthorities() == null) {
            return false;
        }
        return auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_CLIENT_SERVICES".equals(a.getAuthority()));
    }

    private LocalTime parseLocalTime(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalTime.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Invalid time format: " + raw);
        }
    }

    private LocalDate parseLocalDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Invalid date format: " + raw);
        }
    }

    private String normalizeCode(String value) {
        return value == null ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeRouteCode(String routeCode) {
        if (routeCode == null || routeCode.isBlank()) {
            return AvailabilityRule.ALL_ROUTES;
        }
        return routeCode.trim().toUpperCase(Locale.ROOT);
    }
}