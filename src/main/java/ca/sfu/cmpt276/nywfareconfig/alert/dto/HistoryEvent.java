package ca.sfu.cmpt276.nywfareconfig.alert.dto;

import ca.sfu.cmpt276.nywfareconfig.alert.service.AlertSchedule;

import java.time.Instant;
import java.time.LocalDateTime;

// One line in an alert's history (Story 4.10): created, saved, made active or archived, by whom
public record HistoryEvent(Instant at, String action, String actor, Long alertId) {

    // Shown in the terminal's time zone, the same one the schedule checks use
    public LocalDateTime getLocalTime() {
        return at == null ? null : LocalDateTime.ofInstant(at, AlertSchedule.ZONE);
    }
}
