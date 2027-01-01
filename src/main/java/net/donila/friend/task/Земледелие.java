package net.donila.friend.task;

import net.donila.friend.entity.BoryaEntity;
import net.minecraft.core.BlockPos;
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

/** Borya harvests mature vanilla crops and replants supported crops from his bag. */
public final class Земледелие implements Task {
    private int startedAt;
    private int completedActions;
    private long nextActionAt;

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
                || level.getGameTime() < this.nextActionAt) {
            return false;
        }
        Player player = level.getNearestPlayer(who, 12.0);
        return player != null && !player.isSpectator()
                && findTarget(level, player, who.bag()) != null;
    }

    @Override
    public void begin(BoryaEntity who) {
        this.startedAt = who.tickCount;
        this.completedActions = 0;
    }

    @Override
    public void tick(BoryaEntity who) {
        if (!(who.level() instanceof ServerLevel level) || who.tickCount % 20 != 0) {
            return;
        }
        Player player = level.getNearestPlayer(who, 12.0);
        if (player == null || player.isSpectator()) {
            return;
        }

        BlockPos target = findTarget(level, player, who.bag());
        if (target == null) {
            return;
        }

        BlockState state = level.getBlockState(target);
        if (state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)) {
            if (level.destroyBlock(target, true, who)) {
                Item seed = seedForCrop(state.getBlock());
                int slot = seed == null ? -1 : findItemSlot(who.bag(), seed);
                if (slot >= 0 && level.getBlockState(target).isAir()
                        && level.getBlockState(target.below()).is(Blocks.FARMLAND)) {
                    BlockState replanted = crop.getStateForAge(0);
                    if (level.setBlock(target, replanted, 3)) {
                        who.bag().removeItem(slot, 1);
                    }
                }
                this.completedActions++;
                this.nextActionAt = level.getGameTime() + 80L;
            }
            return;
        }

        if (state.isAir() && level.getBlockState(target.below()).is(Blocks.FARMLAND)) {
            int slot = findAnySeedSlot(who.bag());
            if (slot >= 0) {
                ItemStack seedStack = who.bag().getItem(slot);
                CropBlock crop = cropForSeed(seedStack.getItem());
                if (crop != null && level.setBlock(target, crop.getStateForAge(0), 3)) {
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

        // Harvest ripe crops first; only then use spare seeds on empty farmland.
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = -3; dy <= 1; dy++) {
                    cursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (!level.getBlockState(cursor).is(Blocks.FARMLAND)) {
                        continue;
                    }
                    BlockPos cropPos = cursor.above();
                    BlockState cropState = level.getBlockState(cropPos);
                    if (cropState.getBlock() instanceof CropBlock crop && crop.isMaxAge(cropState)) {
                        return cropPos.immutable();
                    }
                }
            }
        }

        if (findAnySeedSlot(bag) < 0) {
            return null;
        }
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = -3; dy <= 1; dy++) {
                    cursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (level.getBlockState(cursor).is(Blocks.FARMLAND)
                            && level.getBlockState(cursor.above()).isAir()) {
                        return cursor.above().immutable();
                    }
                }
            }
        }
        return null;
    }

    private static int findAnySeedSlot(Container bag) {
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            if (cropForSeed(bag.getItem(slot).getItem()) != null) {
                return slot;
            }
        }
        return -1;
    }

    private static int findItemSlot(Container bag, Item item) {
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            if (bag.getItem(slot).is(item)) {
                return slot;
            }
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
    }

    @Override
    public boolean done(BoryaEntity who) {
        return this.completedActions > 0 || who.tickCount - this.startedAt > 400;
    }
}
