package dev.boryaplus.data;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CreateProductionStageTest {
    @Test
    void acceptsOnlyStationsWithImplementedExecutionAdapters() {
        assertTrue(CreateProductionStageRules.isValid("PRESS", List.of(2), 2));
        assertTrue(CreateProductionStageRules.isValid("MILLSTONE", List.of(2), 2));
        assertTrue(CreateProductionStageRules.isValid("MIXER", List.of(2, 4), 2));
        assertTrue(CreateProductionStageRules.isValid("COMPACTING", List.of(2, 4), 2));
        assertTrue(CreateProductionStageRules.isValid("SAW", List.of(2), 2));
        assertTrue(CreateProductionStageRules.isValid("DEPLOYER", List.of(2), 2));
        assertFalse(CreateProductionStageRules.isValid("CRUSHING_WHEELS", List.of(2), 2));
        assertFalse(CreateProductionStageRules.isValid("MECHANICAL_CRAFTER", List.of(2), 2));
        assertFalse(CreateProductionStageRules.isValid("FAN", List.of(2), 2));
        assertFalse(CreateProductionStageRules.isValid("SEQUENCED_ASSEMBLY", List.of(2), 2));
    }

    @Test
    void recognizesEveryImplementedProductionPlanStation() {
        assertTrue(CreateProductionStageRules.isSupportedPlanStation("PRESS"));
        assertTrue(CreateProductionStageRules.isSupportedPlanStation("MILLSTONE"));
        assertTrue(CreateProductionStageRules.isSupportedPlanStation("MIXER"));
        assertTrue(CreateProductionStageRules.isSupportedPlanStation("COMPACTING"));
        assertTrue(CreateProductionStageRules.isSupportedPlanStation("SAW"));
        assertTrue(CreateProductionStageRules.isSupportedPlanStation("DEPLOYER"));
        assertFalse(CreateProductionStageRules.isSupportedPlanStation("CRUSHING_WHEELS"));
        assertFalse(CreateProductionStageRules.isSupportedPlanStation("MECHANICAL_CRAFTER"));
        assertFalse(CreateProductionStageRules.isSupportedPlanStation("FAN"));
        assertFalse(CreateProductionStageRules.isSupportedPlanStation("SEQUENCED_ASSEMBLY"));
        assertFalse(CreateProductionStageRules.isSupportedPlanStation(null));
    }

    @Test
    void rejectsMultipleInputsForSingleInputStations() {
        assertFalse(CreateProductionStageRules.isValid("PRESS", List.of(1, 1), 1));
        assertFalse(CreateProductionStageRules.isValid("MILLSTONE", List.of(1, 1), 1));
        assertFalse(CreateProductionStageRules.isValid("SAW", List.of(1, 1), 1));
        assertFalse(CreateProductionStageRules.isValid("DEPLOYER", List.of(1, 1), 1));
        assertTrue(CreateProductionStageRules.isValid("COMPACTING", List.of(1, 1), 1));
        assertTrue(CreateProductionStageRules.isValid("MIXER", List.of(1, 1), 1));
    }

    @Test
    void rejectsInputsThatCannotCoverEveryBatch() {
        assertFalse(CreateProductionStageRules.isValid("PRESS", List.of(1), 2));
        assertFalse(CreateProductionStageRules.isValid("MIXER", List.of(2, 1), 2));
        assertFalse(CreateProductionStageRules.isValid("PRESS", List.of(3), 2));
        assertFalse(CreateProductionStageRules.isValid("MIXER", List.of(3, 2), 2));
    }

    @Test
    void rejectsInvalidBatchCountsAndIngredientLists() {
        assertFalse(CreateProductionStageRules.isValid("PRESS", List.of(1), 0));
        assertFalse(CreateProductionStageRules.isValid("PRESS", List.of(65), 1));
        assertFalse(CreateProductionStageRules.isValid("PRESS", List.of(), 1));
        assertFalse(CreateProductionStageRules.isValid("PRESS", null, 1));
        assertFalse(CreateProductionStageRules.isValid("PRESS",
                List.of(1, 1, 1, 1, 1, 1, 1, 1, 1, 1), 1));
    }

    @Test
    void rejectsNullIngredientAmountsAndUnknownStationValues() {
        assertFalse(CreateProductionStageRules.isValid("PRESS",
                java.util.Arrays.asList(2, null), 1));
        assertFalse(CreateProductionStageRules.isValid(null, List.of(1), 1));
        assertFalse(CreateProductionStageRules.isValid("UNKNOWN", List.of(1), 1));
    }

    @Test
    void acceptsBoundaryBatchAndIngredientCounts() {
        assertTrue(CreateProductionStageRules.isValid("PRESS", List.of(64), 64));
        assertTrue(CreateProductionStageRules.isValid("MIXER",
                List.of(64, 64, 64, 64, 64, 64, 64, 64, 64), 64));
        assertFalse(CreateProductionStageRules.isValid("PRESS", List.of(64), 65));
    }
}
