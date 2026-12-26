package dev.boryaplus.compat;

import java.util.List;
import java.util.Map;

/**
 * Chooses recipe ingredient alternatives without spending the same available
 * inventory more than once while a material plan is being assembled.
 *
 * The rule prefers the closest fully stocked alternative. If none can satisfy
 * the complete slot, it chooses the alternative with the highest stock coverage.
 */
final class CreateIngredientChoiceRules {
    private CreateIngredientChoiceRules() {
    }

    static Candidate choose(List<Candidate> candidates, Map<String, Long> reservedByItem) {
        if (candidates == null || candidates.isEmpty() || reservedByItem == null) {
            return null;
        }

        Candidate bestCovered = null;
        long bestSurplus = Long.MAX_VALUE;
        Candidate bestPartial = null;
        double bestCoverage = -1.0;
        long bestPartialStock = -1L;

        for (Candidate candidate : candidates) {
            if (candidate == null || candidate.index() < 0
                    || candidate.itemId() == null || candidate.itemId().isBlank()
                    || candidate.totalStock() < 0L || candidate.requiredAmount() < 1) {
                continue;
            }

            long alreadyReserved = reservedByItem.getOrDefault(candidate.itemId(), 0L);
            if (alreadyReserved < 0L) {
                return null;
            }
            long available = Math.max(0L, candidate.totalStock() - alreadyReserved);
            if (available >= candidate.requiredAmount()) {
                long surplus = available - candidate.requiredAmount();
                if (bestCovered == null || surplus < bestSurplus) {
                    bestCovered = candidate;
                    bestSurplus = surplus;
                }
                continue;
            }

            double coverage = (double) available / candidate.requiredAmount();
            if (bestPartial == null || coverage > bestCoverage
                    || Double.compare(coverage, bestCoverage) == 0 && available > bestPartialStock) {
                bestPartial = candidate;
                bestCoverage = coverage;
                bestPartialStock = available;
            }
        }

        return bestCovered != null ? bestCovered : bestPartial;
    }

    record Candidate(int index, String itemId, long totalStock, int requiredAmount) {
    }
}
