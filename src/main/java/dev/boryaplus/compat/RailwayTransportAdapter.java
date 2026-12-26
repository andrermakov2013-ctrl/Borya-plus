package dev.boryaplus.compat;

import dev.boryaplus.data.BoryaWorldData;
import net.donila.friend.entity.BoryaEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.lang.reflect.Method;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Optional Create train passenger adapter.
 *
 * Create trains do not expose their carriage seats as independent SeatEntity
 * instances. A train carriage is a CarriageContraptionEntity; its contraption
 * stores local seat positions and a UUID-to-seat mapping. This adapter uses
 * that public runtime surface reflectively so Create remains optional.
 */
public final class RailwayTransportAdapter {
    private static final String CREATE_CARRIAGE_ENTITY =
            "com.simibubi.create.content.trains.entity.CarriageContraptionEntity";
    private static final double PLAYER_RANGE = 24.0D;
    private static final double BOARD_RANGE = 8.0D;
    private static final double XP_DISTANCE = 16.0D;
    private static final Map<UUID, RideSession> ACTIVE_RIDES = new HashMap<>();

    private RailwayTransportAdapter() { }

    public static ActionResult board(ServerPlayer player) {
        if (player == null || !BoryaWorldData.get(player.server).canSubmitOrders(player.getUUID())) {
            return new ActionResult(false, "У тебя нет разрешения управлять Борей в этом мире.");
        }
        if (!ModCompat.isLoaded(ModCompat.CREATE)) {
            return new ActionResult(false, "Для посадки на поезд нужен Create.");
        }

        ServerLevel level = player.serverLevel();
        BoryaEntity borya = findNearbyBorya(player, true);
        if (borya == null) return new ActionResult(false, "Рядом нет свободного Бори.");
        if (borya.isPassenger()) return new ActionResult(false, "Боря уже находится в транспорте.");

        List<Entity> carriages = level.getEntitiesOfClass(
                Entity.class, borya.getBoundingBox().inflate(BOARD_RANGE),
                entity -> isCreateCarriage(entity)
                        && entity.isAlive()
                        && player.mayInteract(level, entity.blockPosition())
                        && entity.distanceToSqr(borya) <= BOARD_RANGE * BOARD_RANGE
        );
        carriages.sort(Comparator.comparingDouble(entity -> entity.distanceToSqr(borya)));

        for (Entity carriage : carriages) {
            int seatIndex = firstFreeSeat(carriage);
            if (seatIndex < 0) continue;
            if (!addPassengerToSeat(carriage, borya, seatIndex)) continue;

            IntegrationManager.recordUse(player.server, IntegrationManager.CREATE);
            boolean steamNRails = isSteamNRailsCarriage(carriage);
            if (steamNRails) {
                IntegrationManager.recordUse(player.server, IntegrationManager.STEAM_N_RAILS);
            }
            ACTIVE_RIDES.put(borya.getUUID(), new RideSession(
                    borya.getUUID(), level.dimension(), carriage.getUUID(),
                    IntegrationManager.CREATE, steamNRails, borya.position()
            ));
            return new ActionResult(true, "Боря занял пассажирское место в поезде Create.");
        }

        return new ActionResult(false,
                "Рядом нет свободного пассажирского места в составе Create. Проверь, что вагон собран и в нём есть сиденье.");
    }

    public static ActionResult leave(ServerPlayer player) {
        if (player == null || !BoryaWorldData.get(player.server).canSubmitOrders(player.getUUID())) {
            return new ActionResult(false, "У тебя нет разрешения управлять Борей в этом мире.");
        }
        BoryaEntity borya = findNearbyBorya(player, false);
        if (borya == null) return new ActionResult(false, "Рядом нет Бори.");
        if (!borya.isPassenger() || !isCreateCarriage(borya.getVehicle())
                || !hasSeatMapping(borya.getVehicle(), borya.getUUID())) {
            return new ActionResult(false, "Боря сейчас не сидит в поезде Create.");
        }
        borya.stopRiding();
        ACTIVE_RIDES.remove(borya.getUUID());
        return new ActionResult(true, "Боря вышел из поезда.");
    }

    public static String status(ServerPlayer player) {
        BoryaEntity borya = findNearbyBorya(player, false);
        if (borya == null) return "Боря не найден рядом с тобой.";
        Entity carriage = borya.getVehicle();
        if (!borya.isPassenger() || !isCreateCarriage(carriage)
                || !hasSeatMapping(carriage, borya.getUUID())) {
            return "Боря сейчас не находится на пассажирском месте поезда Create.";
        }
        return "Боря едет пассажиром в поезде Create: "
                + BuiltInRegistries.ENTITY_TYPE.getKey(carriage.getType()) + ".";
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        ACTIVE_RIDES.clear();
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0) return;

        // Rebuild transient tracking after a world reload or chunk unload.
        // Minecraft persists the passenger relationship, while this adapter's
        // distance accumulator is intentionally transient.
        BoryaEntity loadedBorya = dev.boryaplus.resource.ResourceMonitor.findBorya(server);
        if (loadedBorya != null && loadedBorya.level() instanceof ServerLevel loadedLevel
                && loadedBorya.isPassenger() && isCreateCarriage(loadedBorya.getVehicle())
                && hasSeatMapping(loadedBorya.getVehicle(), loadedBorya.getUUID())) {
            Entity loadedCarriage = loadedBorya.getVehicle();
            boolean steamNRails = isSteamNRailsCarriage(loadedCarriage);
            ACTIVE_RIDES.putIfAbsent(loadedBorya.getUUID(), new RideSession(
                    loadedBorya.getUUID(), loadedLevel.dimension(), loadedCarriage.getUUID(),
                    IntegrationManager.CREATE, steamNRails, loadedBorya.position()));
        }

        Iterator<RideSession> iterator = ACTIVE_RIDES.values().iterator();
        while (iterator.hasNext()) {
            RideSession ride = iterator.next();
            ServerLevel level = server.getLevel(ride.dimension);
            if (level == null) {
                iterator.remove();
                continue;
            }

            Entity entity = level.getEntity(ride.boryaId);
            if (!(entity instanceof BoryaEntity borya) || !borya.isAlive()
                    || !borya.isPassenger() || !isCreateCarriage(borya.getVehicle())
                    || !ride.vehicleId.equals(borya.getVehicle().getUUID())
                    || !hasSeatMapping(borya.getVehicle(), borya.getUUID())) {
                iterator.remove();
                continue;
            }

            Vec3 now = borya.position();
            double moved = now.distanceTo(ride.lastPosition);
            if (Double.isFinite(moved) && moved <= 64.0D) ride.distance += moved;
            ride.lastPosition = now;

            if (ride.distance >= XP_DISTANCE) {
                int awards = (int) (ride.distance / XP_DISTANCE);
                ride.distance -= awards * XP_DISTANCE;
                IntegrationManager.awardSkillExperience(
                        server, ride.integrationId, "trains", Math.min(awards * 2, 20)
                );
                if (ride.steamNRails) {
                    IntegrationManager.awardSkillExperience(
                            server, IntegrationManager.STEAM_N_RAILS, "trains", Math.min(awards * 2, 20)
                    );
                }
            }
        }
    }

    private static BoryaEntity findNearbyBorya(ServerPlayer player, boolean mustBeUnseated) {
        return player.serverLevel().getEntitiesOfClass(
                BoryaEntity.class, player.getBoundingBox().inflate(PLAYER_RANGE),
                candidate -> candidate.isAlive()
                        && (!mustBeUnseated || !candidate.isPassenger())
                        && candidate.distanceToSqr(player) <= PLAYER_RANGE * PLAYER_RANGE
        ).stream().min(Comparator.comparingDouble(candidate -> candidate.distanceToSqr(player))).orElse(null);
    }

    private static boolean isCreateCarriage(Entity entity) {
        if (entity == null || !entity.isAlive()) {
            return false;
        }
        try {
            // Accept compatible carriage subclasses used by optional railway
            // addons while keeping Create absent-safe and reflection-only.
            Class<?> carriageType = Class.forName(
                    CREATE_CARRIAGE_ENTITY, false, entity.getClass().getClassLoader()
            );
            return carriageType.isInstance(entity);
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }

    /**
     * Returns the first free local seat index in the carriage's contraption.
     * Reflection is intentional: no Create classes are loaded by Borya Plus.
     */
    private static int firstFreeSeat(Entity carriage) {
        try {
            Object contraption = invokeNoArgs(carriage, "getContraption");
            if (contraption == null) return -1;

            Object seatsValue = invokeNoArgs(contraption, "getSeats");
            Object mappingValue = invokeNoArgs(contraption, "getSeatMapping");
            if (!(seatsValue instanceof List<?> seats) || seats.isEmpty()
                    || !(mappingValue instanceof Map<?, ?> mapping)) return -1;

            boolean[] occupied = new boolean[seats.size()];
            for (Object value : mapping.values()) {
                if (value instanceof Integer index && index >= 0 && index < occupied.length) {
                    occupied[index] = true;
                }
            }
            for (int i = 0; i < occupied.length; i++) {
                if (!occupied[i]) return i;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // A mismatched optional Create version disables this adapter safely.
        }
        return -1;
    }

    private static boolean addPassengerToSeat(Entity carriage, BoryaEntity borya, int seatIndex) {
        try {
            Method method = carriage.getClass().getMethod("addSittingPassenger", Entity.class, int.class);
            method.invoke(carriage, borya, seatIndex);
            return borya.getVehicle() == carriage
                    && hasSeatMapping(carriage, borya.getUUID());
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Detects Steam 'n' Rails rolling-stock blocks inside the moving carriage.
     * The Create contraption API is accessed reflectively; no Railways class is
     * referenced or loaded when the optional addon is absent.
     */
    private static boolean isSteamNRailsCarriage(Entity carriage) {
        if (!ModCompat.isLoaded(ModCompat.STEAM_N_RAILS)) return false;
        try {
            Object contraption = invokeNoArgs(carriage, "getContraption");
            if (contraption == null) return false;
            Object blocksValue = invokeNoArgs(contraption, "getBlocks");
            if (!(blocksValue instanceof Map<?, ?> blocks)) return false;

            for (Object blockInfo : blocks.values()) {
                if (blockInfo == null) continue;
                Object rawState;
                try {
                    rawState = blockInfo.getClass().getMethod("state").invoke(blockInfo);
                } catch (NoSuchMethodException ignored) {
                    rawState = blockInfo.getClass().getMethod("getState").invoke(blockInfo);
                }
                if (rawState instanceof BlockState state) {
                    var key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
                    if (key != null && ModCompat.STEAM_N_RAILS.equals(key.getNamespace())) {
                        return true;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // If the optional API shape differs, keep ordinary Create train support.
        }
        return false;
    }

    private static boolean hasSeatMapping(Entity carriage, UUID passengerId) {
        if (carriage == null || passengerId == null) return false;
        try {
            Object contraption = invokeNoArgs(carriage, "getContraption");
            if (contraption == null) return false;
            Object mappingValue = invokeNoArgs(contraption, "getSeatMapping");
            return mappingValue instanceof Map<?, ?> mapping && mapping.containsKey(passengerId);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private static Object invokeNoArgs(Object target, String methodName) throws ReflectiveOperationException {
        Method method = target.getClass().getMethod(methodName);
        return method.invoke(target);
    }

    public record ActionResult(boolean success, String message) { }

    private static final class RideSession {
        private final UUID boryaId;
        private final ResourceKey<Level> dimension;
        private final UUID vehicleId;
        private final String integrationId;
        private final boolean steamNRails;
        private Vec3 lastPosition;
        private double distance;

        private RideSession(UUID boryaId, ResourceKey<Level> dimension, UUID vehicleId,
                            String integrationId, boolean steamNRails, Vec3 lastPosition) {
            this.boryaId = boryaId;
            this.dimension = dimension;
            this.vehicleId = vehicleId;
            this.integrationId = integrationId;
            this.steamNRails = steamNRails;
            this.lastPosition = lastPosition;
        }
    }
}