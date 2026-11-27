package ca.sfu.cmpt276.nywfareconfig.fare.dto;

import java.math.*;

public record RateTierSummary(
        String tierCode,
        String displayName,
        BigDecimal price,
        String formattedPrice,
        int linkedPairCount,
        boolean hasPendingDraft) {

    /*
     * Normalizes price scale and derives displayName and formattedPrice when omitted.
     */
    public RateTierSummary {
        price = price != null ? price.setScale(2, RoundingMode.HALF_UP) : null;
        if (displayName == null || displayName.isBlank()) {
            displayName = formatDisplayName(tierCode);
        }
        if (formattedPrice == null && price != null) {
            formattedPrice = String.format("$%.2f", price);
        }
    }

    /*
     * Creates a RateTierSummary with a derived display label and currency string.
     */
    public static RateTierSummary of(
            String tierCode,
            BigDecimal price,
            int linkedPairCount,
            boolean hasPendingDraft) {
        BigDecimal normalizedPrice = price != null ? price.setScale(2, RoundingMode.HALF_UP) : null;
        String formattedPrice = normalizedPrice != null ? String.format("$%.2f", normalizedPrice) : null;
        return new RateTierSummary(
                tierCode,
                formatDisplayName(tierCode),
                normalizedPrice,
                formattedPrice,
                linkedPairCount,
                hasPendingDraft);
    }

    /*
     * Formats a tier code such as TIER_A into a readable label such as Tier A.
     */
    public static String formatDisplayName(String tierCode) {
        if (tierCode == null || tierCode.isBlank()) {
            return "";
        }
        String suffix = tierCode.trim().replaceFirst("(?i)^TIER_", "");
        return "Tier " + suffix;
    }
}