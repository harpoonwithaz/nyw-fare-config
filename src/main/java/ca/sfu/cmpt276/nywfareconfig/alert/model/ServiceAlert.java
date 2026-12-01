package ca.sfu.cmpt276.nywfareconfig.alert.model;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

@Entity
@Table(name = "service_notices")
public class ServiceAlert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_code", nullable = false)
    private String tenantCode;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "service_notice_routes", joinColumns = @JoinColumn(name = "notice_id"))
    @Column(name = "route_key", nullable = false, length = 80)
    private Set<String> routeKeys = new LinkedHashSet<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, length = 40)
    private TriggerType triggerType = TriggerType.WEEKENDS;

    @Column(name = "start_date")
    private LocalDate startDate;

    // When it shows (Story 4.4). New columns are nullable so Postgres can add them to existing rows.
    // Days the route does not run
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "service_notice_closed_days", joinColumns = @JoinColumn(name = "notice_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "day_of_week", nullable = false, length = 10)
    private Set<DayOfWeek> closedDays = new TreeSet<>();

    // Service hours; outside them the alert shows. Both blank = no hours rule.
    @Column(name = "service_start")
    private LocalTime serviceStart;

    @Column(name = "service_end")
    private LocalTime serviceEnd;

    // Show on the tenant's holidays (Story 4.7)
    @Column(name = "show_on_holidays")
    private Boolean showOnHolidays;

    // Last day the alert shows (Story 4.11); blank = no end
    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "product_code", length = 40)
    private String productCode;

    // Message in the tenant's main language, kept for the list page and search.
    // The column name is from when alerts were English/Spanish only.
    @Column(name = "message_en", nullable = false, length = 500)
    private String primaryMessage;

    // Wording per language code (en, es, fr, ...), following the tenant's supported locales
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "service_notice_texts", joinColumns = @JoinColumn(name = "notice_id"))
    @MapKeyColumn(name = "language", length = 12)
    private Map<String, AlertText> texts = new LinkedHashMap<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertStatus status = AlertStatus.DRAFT;

    @Column(name = "replaces_alert_id")
    private Long replacesAlertId;

    @Column(name = "created_by")
    private String createdBy;

    @Column(name = "updated_by")
    private String updatedBy;

    @Column(name = "published_by")
    private String publishedBy;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "archived_by")
    private String archivedBy;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ServiceAlert() {
    }

    public ServiceAlert(String tenantCode) {
        this.tenantCode = tenantCode;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getTenantCode() {
        return tenantCode;
    }

    public Set<String> getRouteKeys() {
        return routeKeys;
    }

    public TriggerType getTriggerType() {
        return triggerType;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public Set<DayOfWeek> getClosedDays() {
        return closedDays;
    }

    public LocalTime getServiceStart() {
        return serviceStart;
    }

    public LocalTime getServiceEnd() {
        return serviceEnd;
    }

    public boolean isShowOnHolidays() {
        return Boolean.TRUE.equals(showOnHolidays);
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public String getProductCode() {
        return productCode;
    }

    public String getPrimaryMessage() {
        return primaryMessage;
    }

    public Map<String, AlertText> getTexts() {
        return texts;
    }

    public AlertStatus getStatus() {
        return status;
    }

    public Long getReplacesAlertId() {
        return replacesAlertId;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public String getPublishedBy() {
        return publishedBy;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public String getArchivedBy() {
        return archivedBy;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setRouteKeys(Set<String> keys) {
        this.routeKeys.clear();
        this.routeKeys.addAll(keys);
    }

    public void setTriggerType(TriggerType triggerType) {
        this.triggerType = triggerType;
    }

    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
    }

    public void setClosedDays(Set<DayOfWeek> days) {
        this.closedDays.clear();
        if (days != null) {
            this.closedDays.addAll(days);
        }
    }

    public void setServiceHours(LocalTime start, LocalTime end) {
        this.serviceStart = start;
        this.serviceEnd = end;
    }

    public void setShowOnHolidays(boolean showOnHolidays) {
        this.showOnHolidays = showOnHolidays;
    }

    public void setEndDate(LocalDate endDate) {
        this.endDate = endDate;
    }

    public void setProductCode(String productCode) {
        this.productCode = productCode;
    }

    public void setPrimaryMessage(String primaryMessage) {
        this.primaryMessage = primaryMessage;
    }

    public void setTexts(Map<String, AlertText> texts) {
        this.texts.clear();
        if (texts != null) {
            this.texts.putAll(texts);
        }
    }

    public void setStatus(AlertStatus status) {
        this.status = status;
    }

    public void setReplacesAlertId(Long replacesAlertId) {
        this.replacesAlertId = replacesAlertId;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }

    public void setPublishedBy(String publishedBy) {
        this.publishedBy = publishedBy;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }

    public void setArchivedBy(String archivedBy) {
        this.archivedBy = archivedBy;
    }

    public void setArchivedAt(Instant archivedAt) {
        this.archivedAt = archivedAt;
    }
}