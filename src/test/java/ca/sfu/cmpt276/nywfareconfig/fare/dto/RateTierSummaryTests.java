package ca.sfu.cmpt276.nywfareconfig.fare.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

class RateTierSummaryTests {

    @Test
    void ofNormalizesPriceScaleAndDerivesDisplayFields() {
        RateTierSummary summary = RateTierSummary.of(
                "tier_b", new BigDecimal("6.1"), 3, true);

        assertEquals("tier_b", summary.tierCode());
        assertEquals("Tier b", summary.displayName());
        assertEquals(new BigDecimal("6.10"), summary.price());
        assertEquals("$6.10", summary.formattedPrice());
        assertEquals(3, summary.linkedPairCount());
        assertEquals(true, summary.hasPendingDraft());
    }

    @Test
    void resolveNextTierCodeUsesHighestExistingTierAndSkipsUsedCodes() {
        List<RateTierSummary> tiers = List.of(
                RateTierSummary.of("TIER_A", new BigDecimal("4.00"), 1, false),
                RateTierSummary.of("TIER_C", new BigDecimal("5.00"), 2, false),
                RateTierSummary.of("TIER_D", new BigDecimal("6.00"), 3, false));

        assertEquals("TIER_E", RateTierSummary.resolveNextTierCode(tiers));
        assertEquals("TIER_A", RateTierSummary.resolveNextTierCode(List.of()));
    }

    @Test
    void fareGridDerivesNextTierFromUpdatedSummaries() {
        FareGrid grid = new FareGrid();
        grid.setRateTiers(List.of(
                RateTierSummary.of("TIER_A", new BigDecimal("4.00"), 1, false),
                RateTierSummary.of("TIER_B", new BigDecimal("5.00"), 1, false)));

        assertEquals("TIER_C", grid.getNextTierCode());
        assertEquals("Tier C", grid.getNextTierDisplayName());

        grid.setRateTiers(null);
        assertEquals("TIER_A", grid.getNextTierCode());
        assertEquals("Tier A", grid.getNextTierDisplayName());
    }
}
