package dev.boryaplus.compat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reconstructs the exact two-dimensional recipe coordinates implied by Create's
 * directed Mechanical Crafter links. This is validation only: it never mutates
 * blocks, inventories, phases, or slot covers.
 */
final class CreateCrafterGridRules {
    private static final int MAX_CRAFTERS = 81;
    private static final int MAX_GRID_WIDTH = 9;
    private static final int MAX_GRID_HEIGHT = 9;

    private CreateCrafterGridRules() {
    }

    static Layout map(List<CrafterNode> nodes) {
        if (nodes == null || nodes.isEmpty() || nodes.size() > MAX_CRAFTERS) return null;

        Map<String, CrafterNode> byId = new LinkedHashMap<>();
        CrafterNode root = null;
        for (CrafterNode node : nodes) {
            if (node == null || node.id() == null || node.id().isBlank()
                    || node.id().length() > 128 || node.hasItem() && node.covered()
                    || !node.hasItem() && !node.covered()
                    || byId.putIfAbsent(node.id(), node) != null) {
                return null;
            }
            if (node.targetId() == null) {
                if (root != null || node.offsetX() != 0 || node.offsetY() != 0) return null;
                root = node;
            } else if (node.targetId().isBlank() || node.targetId().equals(node.id())
                    || Math.abs(node.offsetX()) + Math.abs(node.offsetY()) != 1) {
                return null;
            }
        }
        if (root == null) return null;

        Map<String, Cell> coordinates = new HashMap<>();
        Set<String> visiting = new HashSet<>();
        for (CrafterNode node : nodes) {
            if (resolve(node, byId, coordinates, visiting) == null) return null;
        }

        Map<Cell, CrafterNode> physicalCells = new HashMap<>();
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        int itemCount = 0;
        for (CrafterNode node : nodes) {
            Cell coordinate = coordinates.get(node.id());
            if (physicalCells.putIfAbsent(coordinate, node) != null) return null;
            if (node.hasItem()) {
                itemCount++;
                minX = Math.min(minX, coordinate.x());
                maxX = Math.max(maxX, coordinate.x());
                minY = Math.min(minY, coordinate.y());
                maxY = Math.max(maxY, coordinate.y());
            }
        }
        // Before Borya has placed any ingredients, Create has no occupied
        // grid from which to trim outer rows/columns. Preserve the full physical
        // rectangle as a conservative candidate shape; recipe matching must
        // still validate the final occupied grid after preflight.
        if (itemCount == 0) {
            for (Cell coordinate : physicalCells.keySet()) {
                minX = Math.min(minX, coordinate.x());
                maxX = Math.max(maxX, coordinate.x());
                minY = Math.min(minY, coordinate.y());
                maxY = Math.max(maxY, coordinate.y());
            }
        }

        int width = maxX - minX + 1;
        int height = maxY - minY + 1;
        if (width < 1 || height < 1 || width > MAX_GRID_WIDTH || height > MAX_GRID_HEIGHT) return null;

        Map<Cell, String> recipeCells = new LinkedHashMap<>();
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                Cell physical = new Cell(minX + column, maxY - row);
                CrafterNode node = physicalCells.get(physical);
                // Create's GroupedItems grid includes empty coordinates between
                // occupied crafters even when no physical crafter occupies that
                // coordinate. A physical crafter with no item must be covered.
                if (node != null && node.hasItem()) {
                    recipeCells.put(new Cell(column, row), node.id());
                }
            }
        }

        return new Layout(width, height, recipeCells, coordinates);
    }

    private static Cell resolve(CrafterNode node, Map<String, CrafterNode> byId,
                                Map<String, Cell> coordinates, Set<String> visiting) {
        Cell known = coordinates.get(node.id());
        if (known != null) return known;
        if (!visiting.add(node.id())) return null;

        Cell result;
        if (node.targetId() == null) {
            result = new Cell(0, 0);
        } else {
            CrafterNode target = byId.get(node.targetId());
            if (target == null) return null;
            Cell targetCell = resolve(target, byId, coordinates, visiting);
            if (targetCell == null) return null;
            result = new Cell(targetCell.x() + node.offsetX(), targetCell.y() + node.offsetY());
        }
        visiting.remove(node.id());
        coordinates.put(node.id(), result);
        return result;
    }

    record CrafterNode(String id, String targetId, int offsetX, int offsetY,
                       boolean hasItem, boolean covered) {
    }

    record Cell(int x, int y) {
    }

    record Layout(int width, int height, Map<Cell, String> recipeCells,
                  Map<String, Cell> physicalCoordinates) {
        Layout {
            recipeCells = Map.copyOf(recipeCells);
            physicalCoordinates = Map.copyOf(physicalCoordinates);
        }
    }
}
