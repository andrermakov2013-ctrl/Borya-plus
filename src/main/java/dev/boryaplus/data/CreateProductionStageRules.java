package dev.boryaplus.data;

import java.util.List;

/**
 * Minecraft-independent validation rules for persisted Create production stages.
 * Only stations with complete, persistent execution adapters are allowed here.
 * Mechanical Crafter, fan processing, sequenced assembly and crushing wheels remain
 * excluded until their input layout, output capture and rollback can be guaranteed.
 * Kept separate so the constraints can be tested without bootstrapping a game runtime.
 */
final class CreateProductionStageRules {
    private CreateProductionStageRules() {
    }

    static boolean isSupportedPlanStation(String stationType) {
        return "PRESS".equals(stationType)
                || "MILLSTONE".equals(stationType)
                || "MIXER".equals(stationType)
                || "COMPACTING".equals(stationType)
                || "SAW".equals(stationType)
                || "DEPLOYER".equals(stationType);
    }

    static boolean isValid(String stationType, List<Integer> ingredientAmounts, int batches) {
        if (!isSupportedPlanStation(stationType)
                || batches < 1 || batches > 64 || ingredientAmounts == null
                || ingredientAmounts.isEmpty() || ingredientAmounts.size() > 9) {
            return false;
        }
        boolean singleInputStation = "PRESS".equals(stationType)
                || "MILLSTONE".equals(stationType)
                || "SAW".equals(stationType)
                || "DEPLOYER".equals(stationType);
        if (singleInputStation && ingredientAmounts.size() != 1) {
            return false;
        }
        return ingredientAmounts.stream().allMatch(amount ->
                amount != null && amount >= batches && amount <= 64 && amount % batches == 0);
    }
}
