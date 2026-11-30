package ca.sfu.cmpt276.nywfareconfig.fare.dto;

import java.util.List;
import java.util.Map;

/**
 * Aggregates all Zonal mode view data resolved in a single service pass so
 * {@code FareController} can populate the matrix grid and station-to-zone
 * mapping drawer without duplicate Caracal API calls.
 */
public record ZonalPageView(
        FareGrid gridView,
        List<StationZoneMappingView> stationZoneMappings,
        Map<CatalogOption, List<StationZoneMappingView>> stationZoneGroups,
        String stationZoneMappingErrorMessage) {

    public ZonalPageView {
        stationZoneMappings = stationZoneMappings != null ? stationZoneMappings : List.of();
        stationZoneGroups = stationZoneGroups != null ? stationZoneGroups : Map.of();
    }

    public ZonalPageView(
            FareGrid gridView,
            List<StationZoneMappingView> stationZoneMappings,
            Map<CatalogOption, List<StationZoneMappingView>> stationZoneGroups) {
        this(gridView, stationZoneMappings, stationZoneGroups, null);
    }
}