package dev.boryaplus.compat;

import dev.boryaplus.data.BoryaWorldData;
import net.donila.friend.entity.BoryaEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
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
 * Optional Aeronautics passenger adapter for propeller-bearing aircraft.
 * Aeronautics' propeller contraption extends Create's controlled contraption
 * entity, so its real passenger seats are reused through the inherited public
 * Create seat API. No Aeronautics or Create class is linked at mod load time.
 */
public final class AeronauticsTransportAdapter {
    private static final String AIRCRAFT_ENTITY =
            "dev.eriksonn.aeronautics.content.blocks.propeller.bearing.contraption.PropellerBearingContraptionEntity";
    private static final double PLAYER_RANGE = 24.0D;
    private static final double BOARD_RANGE = 8.0D;
    private static final double XP_DISTANCE = 16.0D;
    private static final Map<UUID, FlightSession> ACTIVE_FLIGHTS = new HashMap<>();

    private AeronauticsTransportAdapter() { }

    public static ActionResult board(ServerPlayer player) {
        if (player == null || !BoryaWorldData.get(player.server).canSubmitOrders(player.getUUID())) {
            return new ActionResult(false, "У тебя нет разрешения управлять Борей в этом мире.");
        }
        if (!ModCompat.isLoaded(ModCompat.CREATE_AERONAUTICS)) {
            return new ActionResult(false, "Для полёта с Борей нужен Create: Aeronautics.");
        }

        ServerLevel level = player.serverLevel();
        BoryaEntity borya = findNearbyBorya(player, true);
        if (borya == null) return new ActionResult(false, "Рядом нет свободного Бори.");
        if (borya.isPassenger()) return new ActionResult(false, "Боря уже находится в транспорте.");

        List<Entity> aircraft = level.getEntitiesOfClass(
                Entity.class, borya.getBoundingBox().inflate(BOARD_RANGE),
                entity -> isAircraft(entity) && entity.isAlive()
                        && player.mayInteract(level, entity.blockPosition())
                        && entity.distanceToSqr(borya) <= BOARD_RANGE * BOARD_RANGE
        );
        aircraft.sort(Comparator.comparingDouble(entity -> entity.distanceToSqr(borya)));

        for (Entity vehicle : aircraft) {
            int seatIndex = firstFreeSeat(vehicle);
            if (seatIndex < 0) continue;
            if (!addPassengerToSeat(vehicle, borya, seatIndex)) continue;

            IntegrationManager.recordUse(player.server, IntegrationManager.AERONAUTICS);
            IntegrationManager.awardSkillExperience(
                    player.server, IntegrationManager.AERONAUTICS, "assembly", 5
            );
            ACTIVE_FLIGHTS.put(borya.getUUID(), new FlightSession(
                    borya.getUUID(), level.dimension(), vehicle.getUUID(), borya.position()
            ));
            return new ActionResult(true, "Боря занял пассажирское место на воздушной конструкции Aeronautics.");
        }

        return new ActionResult(false,
                "Рядом нет воздушной конструкции Aeronautics со свободным пассажирским сиденьем.");
    }

    public static ActionResult leave(ServerPlayer player) {
        if (player == null || !BoryaWorldData.get(player.server).canSubmitOrders(player.getUUID())) {
            return new ActionResult(false, "У тебя нет разрешения управлять Борей в этом мире.");
        }
        BoryaEntity borya = findNearbyBorya(player, false);
        if (borya == null) return new ActionResult(false, "Рядом нет Бори.");
        Entity vehicle = borya.getVehicle();
        if (!borya.isPassenger() || !isAircraft(vehicle)
                || !hasSeatMapping(vehicle, borya.getUUID())) {
            return new ActionResult(false, "Боря сейчас не сидит на воздушной конструкции Aeronautics.");
        }
        borya.stopRiding();
        ACTIVE_FLIGHTS.remove(borya.getUUID());
        if (!borya.isPassenger()) {
            IntegrationManager.awardSkillExperience(
                    player.server, IntegrationManager.AERONAUTICS, "safety", 2
            );
        }
        return new ActionResult(true, "Боря покинул воздушную конструкцию.");
    }

    public static String status(ServerPlayer player) {
        BoryaEntity borya = findNearbyBorya(player, false);
        if (borya == null) return "Боря не найден рядом с тобой.";
        Entity vehicle = borya.getVehicle();
        if (!borya.isPassenger() || !isAircraft(vehicle)
                || !hasSeatMapping(vehicle, borya.getUUID())) {
            return "Боря сейчас не находится на пассажирском месте Aeronautics.";
        }
        return "Боря находится на воздушной конструкции Aeronautics: "
                + BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()) + ".";
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        ACTIVE_FLIGHTS.clear();
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0) return;

        // Rebuild transient tracking after a world reload or chunk unload.
        // The passenger relationship is persisted by Minecraft; flight XP
        // tracking must not silently remain disabled after that relationship loads.
        BoryaEntity loadedBorya = dev.boryaplus.resource.ResourceMonitor.findBorya(server);
        if (loadedBorya != null && loadedBorya.level() instanceof ServerLevel loadedLevel
                && loadedBorya.isPassenger() && isAircraft(loadedBorya.getVehicle())
                && hasSeatMapping(loadedBorya.getVehicle(), loadedBorya.getUUID())) {
            ACTIVE_FLIGHTS.putIfAbsent(loadedBorya.getUUID(), new FlightSession(
                    loadedBorya.getUUID(), loadedLevel.dimension(),
                    loadedBorya.getVehicle().getUUID(), loadedBorya.position()));
        }

        Iterator<FlightSession> iterator = ACTIVE_FLIGHTS.values().iterator();
        while (iterator.hasNext()) {
            FlightSession flight = iterator.next();
            ServerLevel level = server.getLevel(flight.dimension);
            if (level == null) {
                iterator.remove();
                continue;
            }

            Entity entity = level.getEntity(flight.boryaId);
            if (!(entity instanceof BoryaEntity borya) || !borya.isAlive()
                    || !borya.isPassenger() || !isAircraft(borya.getVehicle())
                    || !flight.vehicleId.equals(borya.getVehicle().getUUID())
                    || !hasSeatMapping(borya.getVehicle(), borya.getUUID())) {
                iterator.remove();
                continue;
            }

            Vec3 now = borya.position();
            double moved = now.distanceTo(flight.lastPosition);
            if (Double.isFinite(moved) && moved <= 64.0D) flight.distance += moved;
            flight.lastPosition = now;

            if (flight.distance >= XP_DISTANCE) {
                int awards = (int) (flight.distance / XP_DISTANCE);
                flight.distance -= awards * XP_DISTANCE;
                IntegrationManager.awardSkillExperience(
                        server, IntegrationManager.AERONAUTICS, "flight", Math.min(awards * 2, 20)
                );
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

    private static boolean isAircraft(Entity entity) {
        if (entity == null || !entity.isAlive()) {
            return false;
        }
        try {
            // Use assignability rather than an exact class-name comparison:
            // Aeronautics addons may subclass the supported propeller-bearing
            // contraption while retaining the same inherited passenger-seat API.
            Class<?> aircraftType = Class.forName(
                    AIRCRAFT_ENTITY, false, entity.getClass().getClassLoader()
            );
            return aircraftType.isInstance(entity);
        } catch (ClassNotFoundException | LinkageError ignored) {
            // Keep the adapter safely disabled if Aeronautics is absent or its
            // entity class cannot be resolved by this runtime class loader.
            return false;
        }
    }

    private static int firstFreeSeat(Entity vehicle) {
        try {
            Object contraption = invokeNoArgs(vehicle, "getContraption");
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
            // An unsupported Aeronautics/Create API safely disables boarding.
        }
        return -1;
    }

    private static boolean addPassengerToSeat(Entity vehicle, BoryaEntity borya, int seatIndex) {
        try {
            Method method = vehicle.getClass().getMethod("addSittingPassenger", Entity.class, int.class);
            method.invoke(vehicle, borya, seatIndex);
            return borya.getVehicle() == vehicle && hasSeatMapping(vehicle, borya.getUUID());
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private static boolean hasSeatMapping(Entity vehicle, UUID passengerId) {
        if (vehicle == null || passengerId == null) return false;
        try {
            Object contraption = invokeNoArgs(vehicle, "getContraption");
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

    private static final class FlightSession {
        private final UUID boryaId;
        private final ResourceKey<Level> dimension;
        private final UUID vehicleId;
        private Vec3 lastPosition;
        private double distance;

        private FlightSession(UUID boryaId, ResourceKey<Level> dimension, UUID vehicleId, Vec3 lastPosition) {
            this.boryaId = boryaId;
            this.dimension = dimension;
            this.vehicleId = vehicleId;
            this.lastPosition = lastPosition;
        }
    }
}
