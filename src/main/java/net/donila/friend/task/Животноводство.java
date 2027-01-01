package net.donila.friend.task;

import java.util.List;
import net.donila.friend.entity.BoryaEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/** Borya helps breed a compatible pair near the player using food from his bag. */
public final class Животноводство implements Task {
    private long nextActionAt;
    private int startedAt;
    private boolean completed;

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
        if (player == null || player.isSpectator()) {
            return false;
        }
        Animal[] pair = findPair(level, player);
        return pair != null && findFoodSlot(who.bag(), pair) >= 0;
    }

    @Override
    public void begin(BoryaEntity who) {
        this.startedAt = who.tickCount;
        this.completed = false;
    }

    @Override
    public void tick(BoryaEntity who) {
        if (this.completed || !(who.level() instanceof ServerLevel level)
                || who.tickCount % 20 != 0) {
            return;
        }
        Player player = level.getNearestPlayer(who, 12.0);
        if (player == null || player.isSpectator()) {
            return;
        }

        Animal[] pair = findPair(level, player);
        if (pair == null) {
            return;
        }
        Container bag = who.bag();
        int slot = findFoodSlot(bag, pair);
        if (slot < 0) {
            return;
        }

        ItemStack food = bag.getItem(slot);
        if (food.isEmpty() || !pair[0].isFood(food) || !pair[1].isFood(food)
                || !pair[0].canMate(pair[1])) {
            return;
        }

        bag.removeItem(slot, 1);
        pair[0].setInLove(player);
        pair[1].setInLove(player);
        this.completed = true;
        this.nextActionAt = level.getGameTime() + 200L;
    }

    private static Animal[] findPair(ServerLevel level, Player player) {
        List<Animal> animals = level.getEntitiesOfClass(
                Animal.class,
                player.getBoundingBox().inflate(8.0),
                animal -> animal.isAlive() && !animal.isBaby() && animal.canFallInLove());
        for (int i = 0; i < animals.size(); i++) {
            Animal first = animals.get(i);
            for (int j = i + 1; j < animals.size(); j++) {
                Animal second = animals.get(j);
                if (first.canMate(second)) {
                    return new Animal[]{first, second};
                }
            }
        }
        return null;
    }

    private static int findFoodSlot(Container bag, Animal[] pair) {
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            ItemStack stack = bag.getItem(slot);
            if (!stack.isEmpty() && pair[0].isFood(stack) && pair[1].isFood(stack)) {
                return slot;
            }
        }
        return -1;
    }

    @Override
    public void end(BoryaEntity who) {
    }

    @Override
    public boolean done(BoryaEntity who) {
        return this.completed || who.tickCount - this.startedAt > 400;
    }
}
