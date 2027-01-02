package net.donila.friend.task;

import java.util.List;
import net.donila.friend.entity.BoryaEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Borya walks to a compatible pair before feeding them from his bag. */
public final class Животноводство implements Task {
    private long nextActionAt;
    private int startedAt;
    private boolean completed;
    private BlockPos approach;

    @Override
    public String name() {
        return "помогает разводить животных";
    }

    @Override
    public int rank() {
        return 2;
    }

    @Override
    public boolean claims(BoryaEntity who) {
        if (!(who.level() instanceof ServerLevel level) || who.isSleeping()
                || level.getGameTime() < this.nextActionAt) {
            return false;
        }
        Player player = level.getNearestPlayer(who, 12.0);
        if (player == null || player.isSpectator()) return false;
        Animal[] pair = findPair(level, player.getBoundingBox().inflate(8.0));
        return pair != null && findFoodSlots(who.bag(), pair) != null
                && findApproach(level, pair, who.blockPosition()) != null;
    }

    @Override
    public void begin(BoryaEntity who) {
        this.startedAt = who.tickCount;
        this.completed = false;
        this.approach = null;
        if (who.level() instanceof ServerLevel level) {
            Player player = level.getNearestPlayer(who, 12.0);
            Animal[] pair = player == null ? null
                    : findPair(level, player.getBoundingBox().inflate(8.0));
            if (pair != null) {
                this.approach = findApproach(level, pair, who.blockPosition());
            }
        }
        if (this.approach != null) who.sendTo(this.approach);
    }

    @Override
    public void tick(BoryaEntity who) {
        if (this.completed || !(who.level() instanceof ServerLevel level)
                || who.tickCount % 10 != 0) return;

        Player player = level.getNearestPlayer(who, 12.0);
        if (player == null || player.isSpectator()) return;

        if (this.approach == null) {
            Animal[] nearby = findPair(level, player.getBoundingBox().inflate(8.0));
            if (nearby == null) return;
            this.approach = findApproach(level, nearby, who.blockPosition());
            if (this.approach == null) return;
        }

        Vec3 destination = Vec3.atBottomCenterOf(this.approach);
        if (who.distanceToSqr(destination) > 2.25) {
            if (who.цельХода() == null || !who.цельХода().closerThan(this.approach, 2)) {
                who.sendTo(this.approach);
            }
            return;
        }

        who.stop();
        Animal[] pair = findPair(level, who.getBoundingBox().inflate(3.5));
        if (pair == null) {
            // The animals may have wandered while Borya was approaching.
            this.approach = null;
            return;
        }

        FoodSlots foodSlots = findFoodSlots(who.bag(), pair);
        if (foodSlots == null || !pair[0].canMate(pair[1])) return;

        // Breeding requires one food item for each animal. The two items
        // may be in one stack or split across two stacks in Borya's bag.
        if (foodSlots.first() == foodSlots.second()) {
            who.bag().removeItem(foodSlots.first(), 2);
        } else {
            who.bag().removeItem(foodSlots.first(), 1);
            who.bag().removeItem(foodSlots.second(), 1);
        }
        pair[0].setInLove(player);
        pair[1].setInLove(player);
        this.completed = true;
        this.nextActionAt = level.getGameTime() + 200L;
    }

    private static Animal[] findPair(ServerLevel level, AABB area) {
        List<Animal> animals = level.getEntitiesOfClass(
                Animal.class, area,
                animal -> animal.isAlive() && !animal.isBaby() && animal.canFallInLove());
        for (int i = 0; i < animals.size(); i++) {
            Animal first = animals.get(i);
            for (int j = i + 1; j < animals.size(); j++) {
                Animal second = animals.get(j);
                if (first.canMate(second)) return new Animal[]{first, second};
            }
        }
        return null;
    }

    private static BlockPos findApproach(ServerLevel level, Animal[] pair,
                                         BlockPos origin) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        // Search beside either animal, but only accept a standing point from
        // which both animals are close enough to be fed in the same visit.
        for (Animal animal : pair) {
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos candidate = animal.blockPosition().relative(direction);
                BlockPos head = candidate.above();
                BlockPos floor = candidate.below();
                // Do not inspect adjacent positions in unloaded chunks. An
                // animal can stand at a chunk edge while its safe approach
                // point belongs to a chunk that has not been loaded.
                if (!level.hasChunkAt(candidate) || !level.hasChunkAt(head)
                        || !level.hasChunkAt(floor)) {
                    continue;
                }
                BlockState feet = level.getBlockState(candidate);
                if (!level.getBlockState(head).isAir() || !feet.isAir()
                        || !level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) {
                    continue;
                }

                Vec3 standingPoint = Vec3.atBottomCenterOf(candidate);
                if (pair[0].distanceToSqr(standingPoint) > 12.25
                        || pair[1].distanceToSqr(standingPoint) > 12.25) {
                    continue;
                }

                double distance = origin.distSqr(candidate);
                if (distance < bestDistance) {
                    best = candidate.immutable();
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    private static FoodSlots findFoodSlots(Container bag, Animal[] pair) {
        for (int first = 0; first < bag.getContainerSize(); first++) {
            ItemStack stack = bag.getItem(first);
            if (stack.isEmpty() || !pair[0].isFood(stack) || !pair[1].isFood(stack)) continue;
            if (stack.getCount() >= 2) return new FoodSlots(first, first);

            for (int second = first + 1; second < bag.getContainerSize(); second++) {
                ItemStack other = bag.getItem(second);
                if (!other.isEmpty() && other.is(stack.getItem())
                        && pair[0].isFood(other) && pair[1].isFood(other)) {
                    return new FoodSlots(first, second);
                }
            }
        }
        return null;
    }

    private record FoodSlots(int first, int second) {
    }

    @Override
    public void end(BoryaEntity who) {
        if (this.approach != null && who.цельХода() != null
                && who.цельХода().closerThan(this.approach, 2)) {
            who.stop();
        }
        this.approach = null;
    }

    @Override
    public boolean done(BoryaEntity who) {
        return this.completed || who.tickCount - this.startedAt > 400;
    }
}
