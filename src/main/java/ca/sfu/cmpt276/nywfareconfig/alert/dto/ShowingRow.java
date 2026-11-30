package ca.sfu.cmpt276.nywfareconfig.alert.dto;

import ca.sfu.cmpt276.nywfareconfig.alert.model.ServiceAlert;
import ca.sfu.cmpt276.nywfareconfig.alert.service.AlertSchedule;

// A route and an active alert riders on it would see right now (Story 4.11)
public record ShowingRow(String routeKey, ServiceAlert alert, AlertSchedule.Check check) {
}
