package dev.boryaplus.chat;

import dev.boryaplus.data.BoryaWorldData;
import dev.boryaplus.compat.IntegrationManager;
import net.donila.friend.entity.BoryaEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Low-frequency, server-authoritative ambient speech for nearby Borya entities.
 * Each Borya has an independent cooldown, so multiplayer players do not cause
 * duplicate lines or share a global speech timer.
 */
public final class BoryaAmbientTalk {
    private static final int CHECK_EVERY_TICKS = 20;
    private static final int MIN_INTERVAL_TICKS = 1_800;
    private static final int MAX_INTERVAL_TICKS = 3_600;
    private static final double HEARING_RANGE = 24.0;

    private static final Map<UUID, Long> NEXT_SPEECH_TICK = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> RAINING_BY_DIMENSION = new ConcurrentHashMap<>();

    private BoryaAmbientTalk() {
    }

    private static void announceStorm(ServerLevel level, MinecraftServer server, long tick) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.serverLevel() != level) continue;
            var nearby = level.getEntitiesOfClass(
                    BoryaEntity.class,
                    player.getBoundingBox().inflate(HEARING_RANGE),
                    borya -> borya.isAlive() && !borya.isRemoved()
                            && !borya.isSleeping() && !borya.вОбмороке()
            );
            BoryaEntity borya = nearby.stream()
                    .min(Comparator.comparingDouble(player::distanceToSqr))
                    .orElse(null);
            if (borya == null || player.distanceToSqr(borya) > HEARING_RANGE * HEARING_RANGE) continue;
            borya.bubble().сказать(BoryaPhraseBook.stormStartedLine(borya.getUUID(), tick));
            long delay = ThreadLocalRandom.current().nextLong(MIN_INTERVAL_TICKS, MAX_INTERVAL_TICKS + 1L);
            NEXT_SPEECH_TICK.put(borya.getUUID(), tick + delay);
            return;
        }
    }

    private static String integrationNoticeLine(String integrationId, String state) {
        boolean restored = "RESTORED".equals(state);
        return switch (integrationId) {
            case IntegrationManager.CREATE -> restored
                    ? "О, Create вернулся! Отлично, я уже соскучился по этим механизмам."
                    : "Эй, куда исчез Create? Мне нравилось работать с этими механизмами. Верните его, пожалуйста!";
            case IntegrationManager.BACKPACKS -> restored
                    ? "Мои рюкзаки снова на месте! Теперь можно нормально разложить инструменты."
                    : "А где мои рюкзаки? Я же там всё удобно разложил. Похоже, мод сейчас не установлен.";
            case IntegrationManager.AERONAUTICS -> restored
                    ? "Воздушные конструкции снова доступны! Надо продолжить разбираться с ними."
                    : "Куда делись мои воздушные конструкции? Я ещё не закончил с ними.";
            case IntegrationManager.STEAM_N_RAILS -> restored
                    ? "Железная дорога вернулась. Пора снова изучать поезда и станции."
                    : "А где поезда? Я уже привык пользоваться железной дорогой.";
            case IntegrationManager.FARMERS_DELIGHT -> restored
                    ? "Кухня снова работает! Можно возвращаться к новым рецептам."
                    : "Похоже, моя любимая кухня пропала. Farmer's Delight сейчас недоступен.";
            default -> restored
                    ? "Знакомая мне интеграция снова доступна."
                    : "Одна из знакомых мне интеграций сейчас недоступна.";
        };
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long tick = server.getTickCount();
        if (tick % CHECK_EVERY_TICKS != 0L) {
            return;
        }

        IntegrationManager.refreshAvailability(server);

        // Detect the start of a storm once per dimension, not once per player.
        for (ServerLevel level : server.getAllLevels()) {
            String dimensionId = level.dimension().location().toString();
            boolean raining = level.isRaining();
            Boolean wasRaining = RAINING_BY_DIMENSION.put(dimensionId, raining);
            if (Boolean.FALSE.equals(wasRaining) && raining) {
                announceStorm(level, server, tick);
            }
        }

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerLevel level = player.serverLevel();
            var nearby = level.getEntitiesOfClass(
                    BoryaEntity.class,
                    player.getBoundingBox().inflate(HEARING_RANGE),
                    borya -> borya.isAlive() && !borya.isRemoved()
            );
            BoryaEntity borya = nearby.stream()
                    .min(Comparator.comparingDouble(player::distanceToSqr))
                    .orElse(null);
            if (borya == null || player.distanceToSqr(borya) > HEARING_RANGE * HEARING_RANGE) {
                continue;
            }

            // Do not speak while asleep or unconscious.
            if (borya.isSleeping() || borya.вОбмороке()) {
                continue;
            }

            UUID boryaId = borya.getUUID();

            var integrationNotice = IntegrationManager.consumeNextPendingNotice(server);
            if (integrationNotice.isPresent()) {
                borya.bubble().сказать(integrationNoticeLine(
                        integrationNotice.get().integrationId(),
                        integrationNotice.get().state()
                ));
                NEXT_SPEECH_TICK.put(boryaId, tick + 1_200L);
                continue;
            }

            long next = NEXT_SPEECH_TICK.getOrDefault(boryaId, tick);
            if (tick < next) {
                continue;
            }

            BoryaWorldData.PlayerMemory memory = BoryaWorldData.get(server)
                    .getPlayerMemory(player.getUUID());
            String line = BoryaPhraseBook.ambientLine(
                    boryaId,
                    tick,
                    memory.areJokesEnabled(),
                    level.isNight(),
                    level.isRaining()
            );
            borya.bubble().сказать(line);

            int socialLevel = BoryaWorldData.get(server).getSkillLevel("social");
            long minDelay = Math.max(600L, MIN_INTERVAL_TICKS - (socialLevel - 1L) * 10L);
            long maxDelay = Math.max(minDelay + 300L, MAX_INTERVAL_TICKS - (socialLevel - 1L) * 18L);
            long delay = ThreadLocalRandom.current().nextLong(minDelay, maxDelay + 1L);
            NEXT_SPEECH_TICK.put(boryaId, tick + delay);
        }
    }
}
