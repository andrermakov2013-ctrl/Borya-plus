package dev.boryaplus.data;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CreateProductionStageTest {
    private static BoryaWorldData.CreateProductionStage stage(String station) {
        return new BoryaWorldData.CreateProductionStage(
                "create:example_recipe",
                station,
                List.of(new BoryaWorldData.CreateMixerIngredient("minecraft:iron_ingot", 2)),
                "minecraft:iron_plate",
                2
        );
    }

    @Test
    void acceptsOnlyStationsWithImplementedExecutionAdapters() {
        assertDoesNotThrow(() -> stage("PRESS"));
        assertDoesNotThrow(() -> stage("MILLSTONE"));
        assertDoesNotThrow(() -> stage("MIXER"));
        assertThrows(IllegalArgumentException.class, () -> stage("SAW"));
        assertThrows(IllegalArgumentException.class, () -> stage("CRUSHING_WHEELS"));
    }

    @Test
    void stageCopiesItsIngredientList() {
        List<BoryaWorldData.CreateMixerIngredient> ingredients = new ArrayList<>();
        ingredients.add(new BoryaWorldData.CreateMixerIngredient("minecraft:iron_ingot", 2));

        BoryaWorldData.CreateProductionStage stage = new BoryaWorldData.CreateProductionStage(
                "create:example_recipe", "PRESS", ingredients, "minecraft:iron_plate", 2);
        ingredients.clear();

        assertEquals(1, stage.ingredients().size());
        assertThrows(UnsupportedOperationException.class,
                () -> stage.ingredients().add(
                        new BoryaWorldData.CreateMixerIngredient("minecraft:gold_ingot", 2)));
    }

    @Test
    void rejectsStagesWhoseInputCannotCoverEveryBatch() {
        assertThrows(IllegalArgumentException.class, () ->
                new BoryaWorldData.CreateProductionStage(
                        "create:example_recipe", "PRESS",
                        List.of(new BoryaWorldData.CreateMixerIngredient("minecraft:iron_ingot", 1)),
                        "minecraft:iron_plate", 2));
    }

    @Test
    void rejectsInvalidBatchCountsAndEmptyIngredients() {
        assertThrows(IllegalArgumentException.class, () ->
                new BoryaWorldData.CreateProductionStage(
                        "create:example_recipe", "PRESS", List.of(),
                        "minecraft:iron_plate", 1));
        assertThrows(IllegalArgumentException.class, () ->
                new BoryaWorldData.CreateProductionStage(
                        "create:example_recipe", "PRESS",
                        List.of(new BoryaWorldData.CreateMixerIngredient("minecraft:iron_ingot", 64)),
                        "minecraft:iron_plate", 65));
    }
}
