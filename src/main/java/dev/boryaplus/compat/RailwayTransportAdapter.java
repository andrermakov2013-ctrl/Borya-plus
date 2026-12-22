package dev.boryaplus.compat;

import net.donila.friend.entity.BoryaEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Uses real Create-family seat entities as vehicles. No optional mod classes
 * are referenced, so the base mod remains loadable without integrations.
 */
public final class RailwayTransportAdapter {
    private static final double PLAYER_RANGE = 24.0D;
    private static final double SEAT_RANGE = 8.0D;
    private static final double XP_DISTANCE = 16.0D;
    private static final Map<UUID, RideSession> ACTIVE_RIDES = new HashMap<>();

    private RailwayTransportAdapter() { }

    public static ActionResult board(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        BoryaEntity borya = level.getEntitiesOfClass(
                BoryaEntity.class, player.getBoundingBox().inflate(PLAYER_RANGE),
                candidate -> candidate.isAlive() && !candidate.isPassenger()
                        && candidate.distanceToSqr(player) <= PLAYER_RANGE * PLAYER_RANGE
        ).stream().min(Comparator.comparingDouble(candidate -> candidate.distanceToSqr(player))).orElse(null);

        if (borya == null) return new ActionResult(false, "Рядом нет свободного Бори.");
        if (borya.isPassenger()) return new ActionResult(false, "Боря уже находится в транспорте.");

        var seats = level.getEntitiesOfClass(
                Entity.class, borya.getBoundingBox().inflate(SEAT_RANGE),
                entity -> entity != borya && entity.isAlive()
                        && entity.getPassengers().isEmpty() && isSupportedSeat(entity)
        );
        seats.sort(Comparator.comparingDouble(entity -> entity.distanceToSqr(borya)));
        for (Entity seat : seats) {
            if (borya.startRiding(seat, true)) {
                String integration = integrationFor(level, seat);
                IntegrationManager.recordUse(player.server, integration);
                ACTIVE_RIDES.put(borya.getUUID(), new RideSession(
                        borya.getUUID(), level.dimension(), integration, borya.position()
                ));
                return new ActionResult(true, "Боря занял настоящее пассажирское место.");
            }
        }
        return new ActionResult(false,
                "Рядом с Борей нет свободного пассажирского сиденья Create или совместимого транспорта.");
    }

    public static ActionResult leave(ServerPlayer player) {
        BoryaEntity borya = findNearbyBorya(player);
        if (borya == null) return new ActionResult(false, "Рядом нет Бори.");
        Entity vehicle = borya.getVehicle();
        if (!borya.isPassenger() || !isSupportedSeat(vehicle)) {
            return new ActionResult(false, "Боря сейчас не сидит на поддерживаемом месте транспорта.");
        }
        borya.stopRiding();
        ACTIVE_RIDES.remove(borya.getUUID());
        return new ActionResult(true, "Боря вышел из транспорта.");
    }

    public static String status(ServerPlayer player) {
        BoryaEntity borya = findNearbyBorya(player);
        if (borya == null) return "Боря не найден рядом с тобой.";
        Entity vehicle = borya.getVehicle();
        if (!borya.isPassenger() || !isSupportedSeat(vehicle)) {
            return "Боря сейчас не находится на пассажирском месте.";
        }
        return "Боря едет пассажиром. Сиденье: "
                + BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()) + ".";
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0) return;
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
                    || !borya.isPassenger() || !isSupportedSeat(borya.getVehicle())) {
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
                        server, ride.integrationId, skillFor(ride.integrationId), Math.min(awards * 2, 20)
                );
            }
        }
    }

    private static BoryaEntity findNearbyBorya(ServerPlayer player) {
        return player.serverLevel().getEntitiesOfClass(
                BoryaEntity.class, player.getBoundingBox().inflate(PLAYER_RANGE),
                candidate -> candidate.isAlive() && candidate.distanceToSqr(player) <= PLAYER_RANGE * PLAYER_RANGE
        ).stream().min(Comparator.comparingDouble(candidate -> candidate.distanceToSqr(player))).orElse(null);
    }

    private static boolean isSupportedSeat(Entity entity) {
        if (entity == null || !entity.isAlive()) return false;
        var key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (key == null) return false;

        // Do not mistake an unrelated mod's chair, saddle or decorative seat
        // for Create-family transport. Only inspect seat-like entities owned
        // by integrations for which this adapter has an explicit mapping.
        String namespace = key.getNamespace().toLowerCase(java.util.Locale.ROOT);
        boolean supportedNamespace = namespace.equals("create")
                || namespace.equals("create_aeronautics")
                || namespace.equals("sable")
                || namespace.equals("railways");
        if (!supportedNamespace) return false;

        String simple = entity.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
        String path = key.getPath().toLowerCase(java.util.Locale.ROOT);
        return simple.contains("seatentity") || simple.endsWith("seat") || path.contains("seat");
    }

    private static String integrationFor(ServerLevel level, Entity seat) {
        String className = seat.getClass().getName().toLowerCase(java.util.Locale.ROOT);
        String namespace = BuiltInRegistries.ENTITY_TYPE.getKey(seat.getType()).getNamespace();
        if (className.contains("aeronautics") || namespace.equals("create_aeronautics")
                || namespace.equals("sable")) return IntegrationManager.AERONAUTICS;
        if (className.contains("railway") || className.contains("carriage") || className.contains("train")
                || namespace.equals("railways") || nearbyTrainEntity(level, seat)) {
            return IntegrationManager.STEAM_N_RAILS;
        }
        return IntegrationManager.CREATE;
    }

    private static boolean nearbyTrainEntity(ServerLevel level, Entity seat) {
        AABB area = seat.getBoundingBox().inflate(5.0D);
        return !level.getEntitiesOfClass(Entity.class, area, candidate -> candidate != seat
                && candidate.isAlive()
                && (candidate.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT).contains("carriage")
                    || candidate.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT).contains("train"))).isEmpty();
    }

    private static String skillFor(String integrationId) {
        return switch (integrationId) {
            case IntegrationManager.AERONAUTICS -> "flight";
            case IntegrationManager.STEAM_N_RAILS -> "trains";
            default -> "mechanisms";
        };
    }

    public record ActionResult(boolean success, String message) { }

    private static final class RideSession {
        private final UUID boryaId;
        private final ResourceKey<Level> dimension;
        private final String integrationId;
        private Vec3 lastPosition;
        private double distance;

        private RideSession(UUID boryaId, ResourceKey<Level> dimension, String integrationId, Vec3 lastPosition) {
            this.boryaId = boryaId;
            this.dimension = dimension;
            this.integrationId = integrationId;
            this.lastPosition = lastPosition;
        }
    }
}