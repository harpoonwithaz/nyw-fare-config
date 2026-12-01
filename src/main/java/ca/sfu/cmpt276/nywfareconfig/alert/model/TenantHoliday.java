package ca.sfu.cmpt276.nywfareconfig.alert.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;

// One holiday on a tenant's list (Story 4.7). Recurring ones match the same month and day every year.
@Entity
@Table(name = "tenant_holidays")
public class TenantHoliday {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_code", nullable = false)
    private String tenantCode;

    @Column(name = "holiday_date", nullable = false)
    private LocalDate date;

    @Column(nullable = false)
    private boolean recurring;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(name = "created_by")
    private String createdBy;

    protected TenantHoliday() {
    }

    public TenantHoliday(String tenantCode, LocalDate date, boolean recurring, String name, String createdBy) {
        this.tenantCode = tenantCode;
        this.date = date;
        this.recurring = recurring;
        this.name = name;
        this.createdBy = createdBy;
    }

    // ponytail: a recurring Feb 29 only matches in leap years
    public boolean matches(LocalDate day) {
        return recurring
                ? day.getMonth() == date.getMonth() && day.getDayOfMonth() == date.getDayOfMonth()
                : day.equals(date);
    }

    public Long getId() {
        return id;
    }

    public String getTenantCode() {
        return tenantCode;
    }

    public LocalDate getDate() {
        return date;
    }

    public boolean isRecurring() {
        return recurring;
    }

    public String getName() {
        return name;
    }

    public String getCreatedBy() {
        return createdBy;
    }
}
