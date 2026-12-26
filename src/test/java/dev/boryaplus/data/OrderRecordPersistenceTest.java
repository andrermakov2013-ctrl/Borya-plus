package dev.boryaplus.data;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrderRecordPersistenceTest {
    @Test
    void preservesDispatchedFoodOrderAcrossRecordReload() {
        BoryaWorldData world = new BoryaWorldData();
        UUID requester = UUID.randomUUID();
        UUID borya = UUID.randomUUID();

        BoryaWorldData.OrderRecord created = world.addOrder(
                requester, "Requester", "Find food", 120L);
        assertNotNull(created);
        assertTrue(world.startFoodExecution(created.id(), requester, borya, 18, 240L));
        world.observeFoodExecution(created.id(), borya, 7);

        CompoundTag saved = created.save();
        BoryaWorldData.OrderRecord restored = BoryaWorldData.OrderRecord.load(saved);

        assertEquals(created.id(), restored.id());
        assertEquals(requester, restored.requesterId());
        assertEquals("Requester", restored.requesterName());
        assertEquals("Find food", restored.description());
        assertEquals("IN_PROGRESS", restored.status());
        assertEquals(borya, restored.assigneeId());
        assertEquals("FOOD", restored.executionAction());
        assertEquals(18, restored.targetCount());
        assertEquals(7, restored.observedAmount());
        assertEquals(240L, restored.dispatchedAt());
        assertEquals(0, restored.progress());
    }

    @Test
    void clampsInvalidProgressAndCountsWhenReadingLegacyOrCorruptData() {
        CompoundTag saved = new CompoundTag();
        saved.putLong("Id", 4L);
        saved.putString("Requester", UUID.randomUUID().toString());
        saved.putString("RequesterName", "Player");
        saved.putString("Description", "Collect wood");
        saved.putLong("CreatedAt", 10L);
        saved.putString("Status", "UNKNOWN_STATUS");
        saved.putInt("Progress", 140);
        saved.putInt("TargetCount", -2);
        saved.putInt("ObservedAmount", -9);
        saved.putLong("DispatchedAt", -1L);

        BoryaWorldData.OrderRecord restored = BoryaWorldData.OrderRecord.load(saved);

        assertEquals("PENDING", restored.status());
        assertEquals(100, restored.progress());
        assertEquals(0, restored.targetCount());
        assertEquals(0, restored.observedAmount());
        assertEquals(0L, restored.dispatchedAt());
    }

    @Test
    void rejectsOrdersWithoutValidRequesterOrDescription() {
        CompoundTag missingRequester = new CompoundTag();
        missingRequester.putString("Description", "Valid description");
        assertThrows(IllegalArgumentException.class,
                () -> BoryaWorldData.OrderRecord.load(missingRequester));

        CompoundTag missingDescription = new CompoundTag();
        missingDescription.putString("Requester", UUID.randomUUID().toString());
        assertThrows(IllegalArgumentException.class,
                () -> BoryaWorldData.OrderRecord.load(missingDescription));
    }
}
