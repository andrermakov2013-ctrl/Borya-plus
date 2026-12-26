package dev.boryaplus.data;

import java.util.List;

/**
 * Minecraft-independent validation rules for persisted Create production stages.
 * Kept separate so the constraints can be tested without bootstrapping a game runtime.
 */
final class CreateProductionStageRules {
    private CreateProductionStageRules() {
    }

    static boolean isValid(String stationType, List<Integer> ingredientAmounts, int batches) {
        if (batches < 1 || batches > 64 || ingredientAmounts == null
                || ingredientAmounts.isEmpty() || ingredientAmounts.size() > 9) {
            return false;
        }
        boolean singleInputStation = "PRESS".equals(stationType)
                || "MILLSTONE".equals(stationType)
                || "SAW".equals(stationType);
        if (!singleInputStation && !("MIXER".equals(stationType) || "COMPACTING".equals(stationType))) {
            return false;
        }
        if (singleInputStation && ingredientAmounts.size() != 1) {
            return false;
        }
        return ingredientAmounts.stream().allMatch(amount ->
                amount != null && amount >= batches && amount <= 64 && amount % batches == 0);
    }
}
