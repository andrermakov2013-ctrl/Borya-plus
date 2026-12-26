package dev.boryaplus.compat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CreateCrafterGridRulesTest {
    @Test
    void mapsEveryPointingDirectionRelativeToItsTarget() {
        var layout = CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("root", null, 0, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("left", "root", 1, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("right", "root", -1, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("up", "root", 0, -1, true, false),
                new CreateCrafterGridRules.CrafterNode("down", "root", 0, 1, true, false)));

        assertNotNull(layout);
        assertEquals(3, layout.width());
        assertEquals(3, layout.height());
        assertEquals(new CreateCrafterGridRules.Cell(0, 0), layout.physicalCoordinates().get("root"));
        assertEquals(new CreateCrafterGridRules.Cell(1, 0), layout.physicalCoordinates().get("left"));
        assertEquals(new CreateCrafterGridRules.Cell(-1, 0), layout.physicalCoordinates().get("right"));
        assertEquals(new CreateCrafterGridRules.Cell(0, -1), layout.physicalCoordinates().get("up"));
        assertEquals(new CreateCrafterGridRules.Cell(0, 1), layout.physicalCoordinates().get("down"));
    }

    @Test
    void keepsCoveredInternalHolesAsEmptyRecipeCells() {
        var layout = CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("center", null, 0, 0, false, true),
                new CreateCrafterGridRules.CrafterNode("left", "center", 1, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("right", "center", -1, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("up", "center", 0, -1, true, false),
                new CreateCrafterGridRules.CrafterNode("down", "center", 0, 1, true, false)));

        assertNotNull(layout);
        assertEquals(3, layout.width());
        assertEquals(3, layout.height());
        assertEquals(4, layout.recipeCells().size());
        assertFalse(layout.recipeCells().containsKey(new CreateCrafterGridRules.Cell(1, 1)));
    }

    @Test
    void discoversAnEmptyUncoveredChainBeforeExecutionPreflight() {
        var layout = CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("root", null, 0, 0, false, false),
                new CreateCrafterGridRules.CrafterNode("left", "root", 1, 0, false, false),
                new CreateCrafterGridRules.CrafterNode("up", "root", 0, -1, false, false)));

        assertNotNull(layout);
        assertEquals(2, layout.width());
        assertEquals(2, layout.height());
        assertTrue(layout.recipeCells().isEmpty());
        assertEquals(3, layout.physicalCoordinates().size());
    }

    @Test
    void trimsCoveredOuterCraftersLikeCreateRecipeInput() {
        var layout = CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("root", null, 0, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("outer", "root", 0, -1, false, true)));

        assertNotNull(layout);
        assertEquals(1, layout.width());
        assertEquals(1, layout.height());
        assertEquals(1, layout.recipeCells().size());
    }

    @Test
    void rejectsCyclesMissingTargetsAndDisconnectedGraphs() {
        assertNull(CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("a", "b", 1, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("b", "a", -1, 0, true, false))));
        assertNull(CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("root", null, 0, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("orphan", "missing", 1, 0, true, false))));
        assertNull(CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("root", null, 0, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("other", null, 0, 0, true, false))));
    }

    @Test
    void rejectsDuplicateCoordinatesAndInvalidCellStates() {
        assertNull(CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("root", null, 0, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("a", "root", 1, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("b", "root", 1, 0, true, false))));
        assertNotNull(CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("root", null, 0, 0, false, false))));
        assertNull(CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("root", null, 0, 0, true, true))));
    }

    @Test
    void preservesImplicitEmptyCoordinatesInsideTheRecipeRectangle() {
        var layout = CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("root", null, 0, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("left", "root", 1, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("up", "root", 0, -1, true, false)));

        assertNotNull(layout);
        assertEquals(2, layout.width());
        assertEquals(2, layout.height());
        assertEquals(3, layout.recipeCells().size());
        assertFalse(layout.recipeCells().containsKey(new CreateCrafterGridRules.Cell(1, 1)));
    }

    @Test
    void rejectsAmbiguousOffsetsAndOversizedLayouts() {
        assertNull(CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("root", null, 0, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("bad", "root", 1, 1, true, false))));
        assertNull(CreateCrafterGridRules.map(List.of(
                new CreateCrafterGridRules.CrafterNode("root", null, 0, 0, true, false),
                new CreateCrafterGridRules.CrafterNode("far", "root", 9, 0, true, false))));
    }
}
