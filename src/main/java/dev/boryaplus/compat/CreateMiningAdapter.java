package dev.boryaplus.compat;

import dev.boryaplus.data.BoryaWorldData;
import net.donila.friend.entity.BoryaEntity;
import net.donila.friend.wheel.Wheel;
import net.donila.friend.wheel.WheelPick;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;

/**
 * Connects missing common Create recipe materials to Borya's original mine
 * expedition. The upstream Wheel, mine task, vein logic, tools and pickup
 * remain in charge; this adapter never breaks blocks or fabricates drops.
 */
public final class CreateMiningAdapter {
    // These are the common ore drops supported by the original Borya mine task.
    // Rare ores and materials requiring a separate smelting/processing step are
    // deliberately excluded.
    private static final Set<String> MINEABLE_MATERIALS = Set.of(
            "minecraft:raw_iron",
            "minecraft:coal",
            "minecraft:lapis_lazuli",
            "minecraft:raw_gold",
            "minecraft:redstone"
    );

    private CreateMiningAdapter() {
    }

    public static MiningResult tryStartForMaterial(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya, String rawItemId
    ) {
        if (level == null || requester == null || borya == null
                || requester.serverLevel() != level || borya.level() != level
                || !borya.isAlive() || borya.isSleeping() || borya.вОбмороке()
                || !BoryaWorldData.get(level.getServer()).canSubmitOrders(requester.getUUID())
                || borya.distanceToSqr(requester) > 36.0) {
            return new MiningResult(false, "Боря сейчас не может начать поход за рудой.");
        }
        if (!MINEABLE_MATERIALS.contains(rawItemId)) {
            return new MiningResult(false,
                    "Этот ингредиент пока не добывается оригинальной системой шахты Бори.");
        }

        if (borya.свояШахта().вПоходе()) {
            return new MiningResult(true, "Боря уже в шахтном походе и продолжает добывать руду.");
        }
        if (borya.свояШахта().ждётДождя()) {
            return new MiningResult(true, "Боря уже ждёт окончания дождя перед походом в шахту.");
        }

        // Prefer the upstream "coal and iron" route. Some pinned McFriend
        // revisions expose the generic "в_шахту" option instead, so keep that
        // compatible fallback without ever selecting the deep diamond route.
        var answers = Wheel.ответы(requester, borya, null);
        var mineOption = answers.stream()
                .filter(answer -> answer.id().equals("в_шахту:верх"))
                .findFirst()
                .orElseGet(() -> answers.stream()
                        .filter(answer -> answer.id().equals("в_шахту"))
                        .findFirst()
                        .orElse(null));
        if (mineOption == null || !mineOption.можно()) {
            String reason = mineOption == null || mineOption.почему() == null || mineOption.почему().isBlank()
                    ? "Оригинальная система Бори сейчас не разрешает поход в шахту."
                    : mineOption.почему();
            return new MiningResult(false, reason);
        }

        boolean accepted = Wheel.выбрал(requester, new WheelPick(mineOption.id(), Long.MIN_VALUE));
        if (!accepted) {
            return new MiningResult(false, "Боря не принял поручение на поход в шахту.");
        }
        if (borya.свояШахта().вПоходе()) {
            return new MiningResult(true, "Боря отправился в шахту добывать руду.");
        }
        if (borya.свояШахта().ждётДождя()) {
            return new MiningResult(true, "Боря отправится в шахту после дождя.");
        }
        return new MiningResult(false,
                "Оригинальная система Бори приняла ответ, но поход пока не начался.");
    }

    public record MiningResult(boolean started, String message) {
        public MiningResult {
            message = message == null ? "" : message;
        }
    }
}
