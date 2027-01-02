package net.donila.friend.task;

import net.donila.friend.entity.BoryaEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Borya walks to a vanilla crop plot before harvesting or planting it. */
public final class Земледелие implements Task {
    private int startedAt;
    private int completedActions;
    private long nextActionAt;
    private BlockPos cropTarget;
    private BlockPos approach;

    @Override
    public String name() {
        return "помогает на грядках";
    }

    @Override
    public int rank() {
        return 2;
    }

    @Override
    public boolean claims(BoryaEntity who) {
        if (!(who.level() instanceof ServerLevel level) || who.isSleeping()
                || level.getGameTime() < this.nextActionAt) return false;
        Player player = level.getNearestPlayer(who, 12.0);
        if (player == null || player.isSpectator()) return false;
        BlockPos target = findTarget(level, player, who.bag());
        return target != null && findApproach(level, target, who.blockPosition()) != null;
    }

    @Override
    public void begin(BoryaEntity who) {
        this.startedAt = who.tickCount;
        this.completedActions = 0;
        this.cropTarget = null;
        this.approach = null;
        if (who.level() instanceof ServerLevel level) {
            Player player = level.getNearestPlayer(who, 12.0);
            if (player != null && !player.isSpectator()) {
                this.cropTarget = findTarget(level, player, who.bag());
                if (this.cropTarget != null) {
                    this.approach = findApproach(level, this.cropTarget, who.blockPosition());
                }
            }
        }
        if (this.approach != null) who.sendTo(this.approach);
    }

    @Override
    public void tick(BoryaEntity who) {
        if (!(who.level() instanceof ServerLevel level) || who.tickCount % 10 != 0
                || this.cropTarget == null || this.approach == null) return;

        Vec3 destination = Vec3.atBottomCenterOf(this.approach);
        if (who.distanceToSqr(destination) > 2.25) {
            if (who.цельХода() == null || !who.цельХода().closerThan(this.approach, 2)) {
                who.sendTo(this.approach);
            }
            return;
        }

        who.stop();
        Player player = level.getNearestPlayer(who, 12.0);
        // Re-check permissions at the moment of mutation. Claims or the
        // nearby player may have changed while Borya was walking here.
        if (player == null || player.isSpectator()
                || !player.mayInteract(level, this.cropTarget)
                || !player.mayInteract(level, this.cropTarget.below())) {
            this.cropTarget = null;
            this.approach = null;
            return;
        }
        BlockState state = level.getBlockState(this.cropTarget);
        if (state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)) {
            // Capture the exact loot before removing the crop. This avoids
            // leaving drops on the ground and lets Borya replant from seeds
            // harvested in this same action.
            var drops = Block.getDrops(state, level, this.cropTarget,
                    level.getBlockEntity(this.cropTarget), who, ItemStack.EMPTY);
            if (level.destroyBlock(this.cropTarget, false, who)) {
                for (ItemStack drop : drops) {
                    if (drop.isEmpty()) continue;
                    ItemStack remainder = who.stow(drop);
                    if (!remainder.isEmpty()) who.spawnAtLocation(remainder);
                }

                Item seed = seedForCrop(state.getBlock());
                int slot = seed == null ? -1 : findItemSlot(who.bag(), seed);
                if (slot >= 0 && level.getBlockState(this.cropTarget).isAir()
                        && level.getBlockState(this.cropTarget.below()).is(Blocks.FARMLAND)) {
                    if (level.setBlock(this.cropTarget, crop.getStateForAge(0), 3)) {
                        who.bag().removeItem(slot, 1);
                    }
                }
                this.completedActions++;
                this.nextActionAt = level.getGameTime() + 80L;
            }
            return;
        }

        if (state.isAir() && level.getBlockState(this.cropTarget.below()).is(Blocks.FARMLAND)) {
            int slot = findAnySeedSlot(who.bag());
            if (slot >= 0) {
                CropBlock crop = cropForSeed(who.bag().getItem(slot).getItem());
                if (crop != null && level.setBlock(this.cropTarget, crop.getStateForAge(0), 3)) {
                    who.bag().removeItem(slot, 1);
                    this.completedActions++;
                    this.nextActionAt = level.getGameTime() + 80L;
                }
            }
        }
    }

    private static BlockPos findTarget(ServerLevel level, Player player, Container bag) {
        BlockPos origin = player.blockPosition();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = -3; dy <= 1; dy++) {
                    cursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (!level.isLoaded(cursor) || !level.getBlockState(cursor).is(Blocks.FARMLAND)) continue;
                    BlockPos cropPos = cursor.above();
                    if (!level.isLoaded(cropPos) || !player.mayInteract(level, cursor)
                            || !player.mayInteract(level, cropPos)) continue;
                    BlockState cropState = level.getBlockState(cropPos);
                    if (cropState.getBlock() instanceof CropBlock crop && crop.isMaxAge(cropState)) {
                        return cropPos.immutable();
                    }
                }
            }
        }

        if (findAnySeedSlot(bag) < 0) return null;
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = -3; dy <= 1; dy++) {
                    cursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    BlockPos cropPos = cursor.above();
                    if (level.isLoaded(cursor) && level.isLoaded(cropPos)
                            && level.getBlockState(cursor).is(Blocks.FARMLAND)
                            && level.getBlockState(cropPos).isAir()
                            && player.mayInteract(level, cursor)
                            && player.mayInteract(level, cropPos)) {
                        return cropPos.immutable();
                    }
                }
            }
        }
        return null;
    }

    private static BlockPos findApproach(ServerLevel level, BlockPos crop, BlockPos origin) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos candidate = crop.relative(direction);
            BlockPos floor = candidate.below();
            if (!level.getBlockState(candidate).isAir()
                    || !level.getBlockState(candidate.above()).isAir()
                    || !level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) {
                continue;
            }
            double distance = origin.distSqr(candidate);
            if (distance < bestDistance) {
                best = candidate.immutable();
                bestDistance = distance;
            }
        }
        return best;
    }

    private static int findAnySeedSlot(Container bag) {
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            if (cropForSeed(bag.getItem(slot).getItem()) != null) return slot;
        }
        return -1;
    }

    private static int findItemSlot(Container bag, Item item) {
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            if (bag.getItem(slot).is(item)) return slot;
        }
        return -1;
    }

    private static CropBlock cropForSeed(Item item) {
        Block block = item == Items.WHEAT_SEEDS ? Blocks.WHEAT
                : item == Items.CARROT ? Blocks.CARROTS
                : item == Items.POTATO ? Blocks.POTATOES
                : item == Items.BEETROOT_SEEDS ? Blocks.BEETROOTS
                : item == Items.MELON_SEEDS ? Blocks.MELON_STEM
                : item == Items.PUMPKIN_SEEDS ? Blocks.PUMPKIN_STEM
                : item == Items.TORCHFLOWER_SEEDS ? Blocks.TORCHFLOWER_CROP
                : Blocks.AIR;
        return block instanceof CropBlock crop ? crop : null;
    }

    private static Item seedForCrop(Block block) {
        if (block == Blocks.WHEAT) return Items.WHEAT_SEEDS;
        if (block == Blocks.CARROTS) return Items.CARROT;
        if (block == Blocks.POTATOES) return Items.POTATO;
        if (block == Blocks.BEETROOTS) return Items.BEETROOT_SEEDS;
        if (block == Blocks.MELON_STEM) return Items.MELON_SEEDS;
        if (block == Blocks.PUMPKIN_STEM) return Items.PUMPKIN_SEEDS;
        if (block == Blocks.TORCHFLOWER_CROP) return Items.TORCHFLOWER_SEEDS;
        return null;
    }

    @Override
    public void end(BoryaEntity who) {
        if (this.approach != null && who.цельХода() != null
                && who.цельХода().closerThan(this.approach, 2)) {
            who.stop();
        }
        this.cropTarget = null;
        this.approach = null;
    }

    @Override
    public boolean done(BoryaEntity who) {
        return this.completedActions > 0 || who.tickCount - this.startedAt > 400;
    }
}
