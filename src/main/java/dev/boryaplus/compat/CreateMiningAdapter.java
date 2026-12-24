package dev.boryaplus.compat;

import net.donila.friend.entity.BoryaEntity;
import net.donila.friend.perception.Eyes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.Set;

/**
 * Connects missing common Create recipe materials to Borya's original ore-mining
 * goal. This adapter selects only visible vanilla ores in the current dimension;
 * the upstream MineGoal remains responsible for navigation, mining and pickup.
 */
public final class CreateMiningAdapter {
    private static final Map<String, Set<String>> MATERIAL_ORES = Map.of(
            "minecraft:raw_iron", Set.of("minecraft:iron_ore", "minecraft:deepslate_iron_ore"),
            "minecraft:raw_copper", Set.of("minecraft:copper_ore", "minecraft:deepslate_copper_ore"),
            "minecraft:raw_gold", Set.of("minecraft:gold_ore", "minecraft:deepslate_gold_ore"),
            "minecraft:coal", Set.of("minecraft:coal_ore", "minecraft:deepslate_coal_ore"),
            "minecraft:redstone", Set.of("minecraft:redstone_ore", "minecraft:deepslate_redstone_ore"),
            "minecraft:lapis_lazuli", Set.of("minecraft:lapis_ore", "minecraft:deepslate_lapis_ore"),
            "minecraft:quartz", Set.of("minecraft:nether_quartz_ore")
    );

    private CreateMiningAdapter() {
    }

    public static MiningResult tryStartForMaterial(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya, String rawItemId
    ) {
        if (level == null || requester == null || borya == null
                || requester.serverLevel() != level || borya.level() != level
                || !borya.isAlive() || borya.isSleeping() || borya.вОбмороке()
                || borya.ordered() || borya.дрова() != null || borya.найдиЕды() != null
                || borya.distanceToSqr(requester) > 36.0) {
            return new MiningResult(false, BlockPos.ZERO, "Боря сейчас не может начать добычу для Create.");
        }

        Set<String> acceptedOres = MATERIAL_ORES.get(rawItemId);
        if (acceptedOres == null) {
            return new MiningResult(false, BlockPos.ZERO,
                    "Для этого ингредиента пока нет безопасного соответствия обычной руде.");
        }
        if (!borya.hasPickaxe()) {
            return new MiningResult(false, BlockPos.ZERO,
                    "Для добычи " + rawItemId + " Боре нужна кирка в основном слоте.");
        }

        BlockPos currentTarget = borya.getMiningTarget();
        if (currentTarget != null && level.hasChunkAt(currentTarget)) {
            String currentId = BuiltInRegistries.BLOCK.getKey(
                    level.getBlockState(currentTarget).getBlock()).toString();
            if (acceptedOres.contains(currentId)) {
                return new MiningResult(true, currentTarget, "Боря уже добывает подходящую руду.");
            }
            return new MiningResult(false, currentTarget,
                    "Боря уже занят другой рудой. Не переключаю его посреди добычи.");
        }

        Eyes.Sighting target = Eyes.inspect(borya).stream()
                .filter(sighting -> sighting.verdict() == Eyes.Verdict.SEEN)
                .filter(sighting -> acceptedOres.contains(
                        BuiltInRegistries.BLOCK.getKey(sighting.block()).toString()))
                .min(java.util.Comparator.comparingDouble(Eyes.Sighting::distance))
                .orElse(null);
        if (target == null) {
            return new MiningResult(false, BlockPos.ZERO,
                    "Подходящей видимой руды рядом нет. Боря не будет ломать блоки наугад.");
        }

        if (!borya.requestMiningTarget(target.pos())) {
            return new MiningResult(false, target.pos(),
                    "Оригинальная система Бори не приняла цель добычи.");
        }
        return new MiningResult(true, target.pos(),
                "Боря нашёл подходящую руду и начал добычу по оригинальной системе.");
    }

    public static void clearMiningPreference(BoryaEntity borya) {
        if (borya != null) {
            borya.clearRequestedMiningTarget();
        }
    }

    public record MiningResult(boolean started, BlockPos target, String message) {
        public MiningResult {
            target = target == null ? BlockPos.ZERO : target;
            message = message == null ? "" : message;
        }
    }
}
