package net.donila.friend.task;

import java.util.List;
import net.donila.friend.entity.BoryaEntity;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.Vec3;

/**
 * Borya independently fishes at a nearby shoreline using the vanilla fishing loot table.
 * The task deliberately uses vanilla loot rules, while its cast/reel timing is AI-driven.
 */
public final class Рыбалка implements Task {
    private static final int MAX_CATCHES = 3;
    private static final int MAX_DURATION = 1200;
    private static final long COOLDOWN = 2400L;

    private long nextActionAt;
    private int startedAt;
    private int catches;
    private boolean completed;
    private BlockPos shore;
    private BlockPos water;
    private ItemStack rod = ItemStack.EMPTY;
    private ItemStack previousMainHand = ItemStack.EMPTY;
    private long catchAt = -1L;
    private long nextCastAt;
    private boolean equipped;

    @Override
    public String name() {
        return "рыбачит";
    }

    @Override
    public int rank() {
        return 2;
    }

    @Override
    public String doing() {
        return this.catchAt >= 0L ? "ждёт поклёвку" : "готовится к забросу";
    }

    @Override
    public boolean claims(BoryaEntity who) {
        if (!(who.level() instanceof ServerLevel level) || who.isSleeping()
                || who.isInWater() || who.isPassenger()
                || level.getGameTime() < this.nextActionAt) {
            return false;
        }
        Player player = level.getNearestPlayer(who, 16.0);
        return player != null && !player.isSpectator()
                && findRodSlot(who.bag()) >= 0
                && findSpot(level, player.blockPosition()) != null;
    }

    @Override
    public void begin(BoryaEntity who) {
        this.startedAt = who.tickCount;
        this.catches = 0;
        this.completed = false;
        this.catchAt = -1L;
        this.equipped = false;
        if (!(who.level() instanceof ServerLevel level)) {
            this.completed = true;
            return;
        }

        Player player = level.getNearestPlayer(who, 16.0);
        Spot spot = player == null ? null : findSpot(level, player.blockPosition());
        int slot = findRodSlot(who.bag());
        if (spot == null || slot < 0) {
            this.finish(who);
            return;
        }

        this.shore = spot.shore();
        this.water = spot.water();
        this.rod = who.bag().removeItem(slot, 1);
        if (this.rod.isEmpty()) {
            this.finish(who);
            return;
        }

        this.previousMainHand = who.getMainHandItem().copy();
        who.setItemSlot(EquipmentSlot.MAINHAND, this.rod);
        this.equipped = true;
        who.sendTo(this.shore);
    }

    @Override
    public void tick(BoryaEntity who) {
        if (this.completed || !(who.level() instanceof ServerLevel level)) {
            return;
        }
        Player player = level.getNearestPlayer(who, 20.0);
        if (player == null || player.isSpectator()
                || !level.getFluidState(this.water).is(FluidTags.WATER)) {
            this.finish(who);
            return;
        }

        Vec3 standAt = Vec3.atBottomCenterOf(this.shore);
        if (who.distanceToSqr(standAt) > 6.25) {
            who.присесть(false);
            if (who.цельХода() == null && who.tickCount % 20 == 0) {
                who.sendTo(this.shore);
            }
            if (who.tickCount - this.startedAt > 240) {
                this.finish(who);
            }
            return;
        }

        who.stop();
        who.присесть(true);
        who.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(this.water));
        long now = level.getGameTime();
        if (this.catchAt < 0L) {
            if (now >= this.nextCastAt) {
                who.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                this.catchAt = now + 100L + who.getRandom().nextInt(120);
            }
            return;
        }

        if (now >= this.catchAt) {
            this.reelIn(who, level);
            this.catchAt = -1L;
            this.nextCastAt = now + 40L + who.getRandom().nextInt(40);
            if (this.catches >= MAX_CATCHES) {
                this.finish(who);
            }
        }
        if (who.tickCount - this.startedAt > MAX_DURATION) {
            this.finish(who);
        }
    }

    private void finish(BoryaEntity who) {
        this.completed = true;
        if (who.level() instanceof ServerLevel level) {
            this.nextActionAt = level.getGameTime() + COOLDOWN;
        }
    }

    private void reelIn(BoryaEntity who, ServerLevel level) {
        who.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        LootParams params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(this.water))
                .withParameter(LootContextParams.TOOL, who.getMainHandItem().copy())
                .withOptionalParameter(LootContextParams.THIS_ENTITY, who)
                .create(LootContextParamSets.FISHING);
        ResourceKey<LootTable> key = BuiltInLootTables.FISHING;
        LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
        List<ItemStack> caughtLoot = table.getRandomItems(params);
        boolean collected = false;
        for (ItemStack stack : caughtLoot) {
            if (stack.isEmpty()) continue;
            ItemStack remainder = who.stow(stack);
            if (!remainder.isEmpty()) {
                who.spawnAtLocation(remainder);
            }
            collected = true;
        }
        if (collected) {
            // Match vanilla fishing: a successful retrieval wears the rod by one point.
            who.getMainHandItem().hurtAndBreak(1, who, EquipmentSlot.MAINHAND);
            this.catches++;
        }
    }

    @Override
    public void end(BoryaEntity who) {
        who.присесть(false);
        if (who.цельХода() != null && this.shore != null
                && who.цельХода().closerThan(this.shore, 2)) {
            who.stop();
        }
        if (this.equipped) {
            ItemStack currentRod = who.getMainHandItem();
            if (!currentRod.isEmpty() && currentRod.is(Items.FISHING_ROD)) {
                ItemStack remainder = who.stow(currentRod.copy());
                if (!remainder.isEmpty()) who.spawnAtLocation(remainder);
            }
            who.setItemSlot(EquipmentSlot.MAINHAND, this.previousMainHand);
        }
        this.rod = ItemStack.EMPTY;
        this.previousMainHand = ItemStack.EMPTY;
        this.shore = null;
        this.water = null;
        this.equipped = false;
    }

    @Override
    public boolean done(BoryaEntity who) {
        return this.completed || who.tickCount - this.startedAt > MAX_DURATION;
    }

    private static int findRodSlot(Container bag) {
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            if (bag.getItem(slot).is(Items.FISHING_ROD)) return slot;
        }
        return -1;
    }

    private static Spot findSpot(ServerLevel level, BlockPos center) {
        Spot best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                for (int dy = -2; dy <= 1; dy++) {
                    BlockPos waterPos = center.offset(dx, dy, dz);
                    if (!level.hasChunkAt(waterPos)
                            || !level.getFluidState(waterPos).is(FluidTags.WATER)
                            || !level.getFluidState(waterPos).isSource()) {
                        continue;
                    }
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        BlockPos stand = waterPos.relative(side);
                        BlockPos head = stand.above();
                        BlockPos floor = stand.below();
                        // The water block may be loaded while the shoreline
                        // position lies across an unloaded chunk boundary.
                        if (!level.hasChunkAt(stand) || !level.hasChunkAt(head)
                                || !level.hasChunkAt(floor)) {
                            continue;
                        }
                        if (!level.getBlockState(stand).isAir()
                                || !level.getBlockState(head).isAir()
                                || !level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) {
                            continue;
                        }
                        double distance = center.distSqr(stand);
                        if (distance < bestDistance) {
                            bestDistance = distance;
                            best = new Spot(stand.immutable(), waterPos.immutable());
                        }
                    }
                }
            }
        }
        return best;
    }

    private record Spot(BlockPos shore, BlockPos water) {
    }
}
