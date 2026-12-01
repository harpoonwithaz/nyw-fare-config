package ca.sfu.cmpt276.nywfareconfig.availability.model;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "temporal_conditions")
public class TemporalCondition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;

    private String conditionType;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "temporal_condition_days", joinColumns = @JoinColumn(name = "condition_id"))
    @Column(name = "day_of_week")
    private List<Integer> daysOfWeek = new ArrayList<>(); // 1 = Mon, 7 = Sun

    private LocalTime startTime;
    private LocalTime endTime;

    private LocalDate startDate;
    private LocalDate endDate;

    public TemporalCondition() {}

    public boolean isActiveOnDate(LocalDate date) {
        if (date == null) {
            return true;
        }
        if ("TEMPORARY_PROMO".equalsIgnoreCase(conditionType)) {
            if (startDate != null && date.isBefore(startDate)) return false;
            if (endDate != null && date.isAfter(endDate)) return false;
            return true;
        }
        if (daysOfWeek != null && !daysOfWeek.isEmpty()) {
            return daysOfWeek.contains(date.getDayOfWeek().getValue());
        }
        return true;
    }

    public boolean isActiveAt(LocalDateTime dt) {
        if (dt == null) {
            return true;
        }
        if (!isActiveOnDate(dt.toLocalDate())) {
            return false;
        }
        if (startTime != null && endTime != null) {
            LocalTime time = dt.toLocalTime();
            if (time.isBefore(startTime) || time.isAfter(endTime)) return false;
        }
        return true;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getConditionType() { return conditionType; }
    public void setConditionType(String conditionType) { this.conditionType = conditionType; }

    public List<Integer> getDaysOfWeek() { return daysOfWeek; }
    public void setDaysOfWeek(List<Integer> daysOfWeek) {
        this.daysOfWeek = daysOfWeek != null ? new ArrayList<>(daysOfWeek) : new ArrayList<>();
    }

    public LocalTime getStartTime() { return startTime; }
    public void setStartTime(LocalTime startTime) { this.startTime = startTime; }

    public LocalTime getEndTime() { return endTime; }
    public void setEndTime(LocalTime endTime) { this.endTime = endTime; }

    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }

    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
}