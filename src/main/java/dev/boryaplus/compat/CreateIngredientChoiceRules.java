package dev.boryaplus.compat;

import java.util.ArrayList;
import java.util.HashMap;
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
        if (candidates == null || candidates.isEmpty() || reservedByItem == null
                || reservedByItem.values().stream().anyMatch(value -> value == null || value < 0L)) {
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

    /**
     * Allocates ingredient alternatives in fail-first order. Ingredients with
     * fewer fully stocked choices reserve their resources before flexible slots.
     * The returned selections retain the caller's original ingredient order.
     */
    static List<Candidate> chooseAll(List<List<Candidate>> candidateGroups,
                                     Map<String, Long> initialReservations) {
        if (candidateGroups == null || candidateGroups.isEmpty() || initialReservations == null
                || initialReservations.values().stream().anyMatch(value -> value == null || value < 0L)) {
            return null;
        }

        Map<String, Long> reservations = new HashMap<>(initialReservations);
        List<Candidate> selections = new ArrayList<>(
                java.util.Collections.nCopies(candidateGroups.size(), null));
        List<Integer> pending = new ArrayList<>();
        for (int i = 0; i < candidateGroups.size(); i++) {
            List<Candidate> group = candidateGroups.get(i);
            if (group == null || group.isEmpty()) return null;
            pending.add(i);
        }

        while (!pending.isEmpty()) {
            int bestPendingPosition = -1;
            int bestPriority = Integer.MAX_VALUE;
            int bestChoiceCount = Integer.MAX_VALUE;

            for (int position = 0; position < pending.size(); position++) {
                List<Candidate> group = candidateGroups.get(pending.get(position));
                int validCount = 0;
                int stockedCount = 0;
                int fullyStockedCount = 0;
                for (Candidate candidate : group) {
                    if (candidate == null || candidate.index() < 0 || candidate.itemId() == null
                            || candidate.itemId().isBlank() || candidate.totalStock() < 0L
                            || candidate.requiredAmount() < 1) continue;
                    validCount++;
                    long available = Math.max(0L,
                            candidate.totalStock() - reservations.getOrDefault(candidate.itemId(), 0L));
                    if (available > 0L) stockedCount++;
                    if (available >= candidate.requiredAmount()) fullyStockedCount++;
                }
                if (validCount == 0) return null;

                int priority = fullyStockedCount > 0 ? 0 : stockedCount > 0 ? 1 : 2;
                int choiceCount = priority == 0 ? fullyStockedCount
                        : priority == 1 ? stockedCount : validCount;
                if (priority < bestPriority
                        || priority == bestPriority && choiceCount < bestChoiceCount) {
                    bestPendingPosition = position;
                    bestPriority = priority;
                    bestChoiceCount = choiceCount;
                }
            }

            if (bestPendingPosition < 0) return null;
            int originalIndex = pending.remove(bestPendingPosition);
            Candidate selected = choose(candidateGroups.get(originalIndex), reservations);
            if (selected == null) return null;
            try {
                reservations.merge(selected.itemId(), (long) selected.requiredAmount(), Math::addExact);
            } catch (ArithmeticException overflow) {
                return null;
            }
            selections.set(originalIndex, selected);
        }

        return List.copyOf(selections);
    }

    record Candidate(int index, String itemId, long totalStock, int requiredAmount) {
    }
}
