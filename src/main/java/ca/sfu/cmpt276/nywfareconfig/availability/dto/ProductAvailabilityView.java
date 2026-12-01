package ca.sfu.cmpt276.nywfareconfig.availability.dto;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ProductAvailabilityView {

    private final String tenantCode;
    private final String siteCode;
    private final String routeCode;
    private final List<String> productCodes;
    private final Map<String, String> productNames;
    private final Map<String, Boolean> baseAvailability;
    private final Map<String, Boolean> effectiveAvailability;
    private final Map<String, String> statusReasons;
    private final Map<String, String> conditionSummaries;
    private final Map<String, String> conditionTypes;
    private final Map<String, String> conditionDays;
    private final Map<String, String> conditionStartTimes;
    private final Map<String, String> conditionEndTimes;
    private final Map<String, String> conditionStartDates;
    private final Map<String, String> conditionEndDates;
    private final Set<String> pendingDraftProducts;
    private final Set<String> phasedOutProducts;
    private final Set<String> closedOnDateProducts;

    public ProductAvailabilityView(String tenantCode,
                                   String siteCode,
                                   String routeCode,
                                   List<String> productCodes,
                                   Map<String, String> productNames,
                                   Map<String, Boolean> baseAvailability,
                                   Map<String, Boolean> effectiveAvailability,
                                   Map<String, String> statusReasons,
                                   Map<String, String> conditionSummaries,
                                   Map<String, String> conditionTypes,
                                   Map<String, String> conditionDays,
                                   Map<String, String> conditionStartTimes,
                                   Map<String, String> conditionEndTimes,
                                   Map<String, String> conditionStartDates,
                                   Map<String, String> conditionEndDates,
                                   Set<String> pendingDraftProducts,
                                   Set<String> phasedOutProducts,
                                   Set<String> closedOnDateProducts) {
        this.tenantCode = tenantCode;
        this.siteCode = siteCode;
        this.routeCode = routeCode;
        this.productCodes = List.copyOf(productCodes);
        this.productNames = Collections.unmodifiableMap(new LinkedHashMap<>(productNames));
        this.baseAvailability = Collections.unmodifiableMap(new LinkedHashMap<>(baseAvailability));
        this.effectiveAvailability = Collections.unmodifiableMap(new LinkedHashMap<>(effectiveAvailability));
        this.statusReasons = Collections.unmodifiableMap(new LinkedHashMap<>(statusReasons));
        this.conditionSummaries = Collections.unmodifiableMap(new LinkedHashMap<>(conditionSummaries));
        this.conditionTypes = Collections.unmodifiableMap(new LinkedHashMap<>(conditionTypes));
        this.conditionDays = Collections.unmodifiableMap(new LinkedHashMap<>(conditionDays));
        this.conditionStartTimes = Collections.unmodifiableMap(new LinkedHashMap<>(conditionStartTimes));
        this.conditionEndTimes = Collections.unmodifiableMap(new LinkedHashMap<>(conditionEndTimes));
        this.conditionStartDates = Collections.unmodifiableMap(new LinkedHashMap<>(conditionStartDates));
        this.conditionEndDates = Collections.unmodifiableMap(new LinkedHashMap<>(conditionEndDates));
        this.pendingDraftProducts = Set.copyOf(pendingDraftProducts);
        this.phasedOutProducts = Set.copyOf(phasedOutProducts);
        this.closedOnDateProducts = Set.copyOf(closedOnDateProducts);
    }

    public String getTenantCode() { return tenantCode; }
    public String getSiteCode() { return siteCode; }
    public String getRouteCode() { return routeCode; }
    public List<String> getProductCodes() { return productCodes; }

    public String getProductDisplayName(String productCode) {
        return productNames.getOrDefault(productCode, productCode);
    }

    public boolean isProductBaseAvailable(String productCode) {
        return Boolean.TRUE.equals(baseAvailability.get(productCode));
    }

    public boolean isProductAvailable(String productCode) {
        return Boolean.TRUE.equals(effectiveAvailability.get(productCode));
    }

    public String getStatusReason(String productCode) {
        return statusReasons.getOrDefault(productCode, "");
    }

    public String getConditionSummary(String productCode) {
        return conditionSummaries.getOrDefault(productCode, "All Days Active");
    }

    public String getConditionType(String productCode) {
        return conditionTypes.getOrDefault(productCode, "");
    }

    public String getConditionDays(String productCode) {
        return conditionDays.getOrDefault(productCode, "");
    }

    public String getConditionStartTime(String productCode) {
        return conditionStartTimes.getOrDefault(productCode, "");
    }

    public String getConditionEndTime(String productCode) {
        return conditionEndTimes.getOrDefault(productCode, "");
    }

    public String getConditionStartDate(String productCode) {
        return conditionStartDates.getOrDefault(productCode, "");
    }

    public String getConditionEndDate(String productCode) {
        return conditionEndDates.getOrDefault(productCode, "");
    }

    public boolean hasPendingDraft(String productCode) {
        return pendingDraftProducts.contains(productCode);
    }

    public boolean hasAnyPendingDrafts() {
        return !pendingDraftProducts.isEmpty();
    }

    public boolean isProductPhasedOut(String productCode) {
        return phasedOutProducts.contains(productCode);
    }

    public boolean isClosedOnSelectedDate(String productCode) {
        return closedOnDateProducts.contains(productCode);
    }
}