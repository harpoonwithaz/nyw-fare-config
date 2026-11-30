package ca.sfu.cmpt276.nywfareconfig.fare.dto;

import java.math.*;
import java.util.*;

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

    /*
     * Computes the next sequential tier code (e.g., TIER_D) above all existing rate tiers.
     */
    public static String resolveNextTierCode(Collection<RateTierSummary> existingTiers) {
        if (existingTiers == null || existingTiers.isEmpty()) {
            return "TIER_A";
        }

        int maxIndex = -1;
        Set<String> usedCodes = new HashSet<>();
        for (RateTierSummary tier : existingTiers) {
            if (tier == null || tier.tierCode() == null || tier.tierCode().isBlank()) {
                continue;
            }
            String normalized = tier.tierCode().trim().toUpperCase(Locale.ROOT);
            usedCodes.add(normalized);
            int idx = parseTierIndex(normalized);
            if (idx > maxIndex) {
                maxIndex = idx;
            }
        }

        int nextIndex = maxIndex + 1;
        String candidate = formatTierCode(nextIndex);
        while (usedCodes.contains(candidate)) {
            nextIndex++;
            candidate = formatTierCode(nextIndex);
        }
        return candidate;
    }

    private static int parseTierIndex(String normalizedTierCode) {
        String suffix = normalizedTierCode.replaceFirst("^TIER_", "");
        if (suffix.length() == 1 && suffix.charAt(0) >= 'A' && suffix.charAt(0) <= 'Z') {
            return suffix.charAt(0) - 'A';
        }
        if (suffix.chars().allMatch(Character::isDigit) && !suffix.isEmpty()) {
            try {
                int oneBased = Integer.parseInt(suffix);
                if (oneBased >= 27) {
                    return oneBased - 1;
                }
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }

    private static String formatTierCode(int index) {
        if (index < 26) {
            return "TIER_" + (char) ('A' + index);
        }
        return "TIER_" + (index + 1);
    }
}