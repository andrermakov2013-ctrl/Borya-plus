# Create Mechanical Crafter adapter: implementation contract

## Current status

Mechanical Crafting is catalogued and its solid ingredients can be planned/gathered, but it is **not an executable production stage**. Keep `MECHANICAL_CRAFTER` out of `CreateProductionStageRules.isSupportedPlanStation` until every requirement below is implemented and tested. This is intentional; a recipe-grid machine cannot be safely treated like a one-input press.

## Verified Create 1.21.1 behavior

The adapter must be based on Create's native crafter graph and state machine, not on a guessed row-major inventory layout.

- Every `MechanicalCrafterBlockEntity` owns a one-slot inventory. Its inventory rejects insertion unless its phase is `IDLE`, and rejects insertion while that cell is covered.
- Empty cells are represented by the block entity's separate `covered` flag. The native start check accepts either an item or a cover in each connected crafter. A redstone-powered start instead requires an actual item in every cell.
- The connected-input capability returns a combined inventory ordered top-to-bottom and then along an axis derived from the horizontal facing. This is an inventory ordering for capability access, not enough evidence by itself to map recipe coordinates.
- Create constructs the actual grid by traversing the connected crafter graph. Each crafter's `POINTING` value offsets its `GroupedItems` coordinates. `MechanicalCraftingInput.of` then trims only the outer empty rows/columns and preserves internal empty cells.
- The crafter chain has multiple phases: `IDLE`, `ACCEPTING`, `ASSEMBLING`, `EXPORTING`, `WAITING`, `CRAFTING`, and `INSERTING`. Upstream transitions move item groups between connected blocks before the terminal crafter evaluates the recipe.
- Recipe evaluation uses Create's native `RecipeGridHandler.tryToApplyRecipe`: depending on server config, it may first check ordinary crafting recipes, then Create's mechanical-crafting recipe type.
- Crafting remainders are retained as additional grid items. The completed result and remainders are subsequently inserted through the configured target inventory or belt. If there is no valid output target, Create ejects the grid as item entities.
- Insertion can be partial: successfully inserted grid entries are removed while remaining entries stay in the `INSERTING` phase. A job must therefore track every expected output and remainder until all have been accounted for.
- Ejecting/cancelling the chain drops its currently held grid and cell inventory contents as item entities. It is not an atomic rollback to Borya's bag.

## Implementation progress

- Added a pure validation helper, `CreateCrafterGridRules`, that reconstructs unique coordinates from a supplied directed crafter graph, rejects cycles/missing targets/duplicate cells, enforces the 9×9 bound, and preserves implicit empty coordinates inside the trimmed recipe rectangle.
- Added unit tests for directional offsets, internal covered holes, outer covered cells, graph failures, duplicate coordinates, invalid cell states, and oversized layouts.
- Added read-only live graph discovery through Create's own `RecipeGridHandler`. It validates loaded/permission-accessible crafter blocks, directed links, per-cell phase and inventory, actual cover flags, a shared horizontal facing, and the 9×9 coordinate mapping.
- Added pure shaped-recipe placement preflight rules. They enumerate valid offsets and optional mirrored placements, map every non-empty recipe cell to a physical crafter, and reject layouts with occupied crafters outside the recipe's ingredient cells. This is a geometry check only: ingredient alternatives still need to be tested against the actual stacks before any insertion.
- Empty covered chains now remain discoverable before ingredients are placed; their physical bounds are treated as a conservative candidate shape. Once items are inserted, Create's occupied-item bounds determine the trimmed recipe rectangle.
- Discovery still does not insert items, apply covers, or start jobs. The station remains disabled until the full adapter contract below is implemented.

## Required adapter design

1. **Discover and validate the graph.** Resolve every crafter block entity in the connected chain, verify all chunks are already loaded, verify the same horizontal facing, reject cycles/disconnected or ambiguous graphs, and respect the requester's block-interaction permissions for every touched block.
2. **Derive exact cell coordinates.** Reconstruct the same directed graph and `POINTING` offsets used by Create's `GroupedItems.mergeOnto`. Do not infer recipe coordinates from the combined inventory's slot index. Reject any graph that cannot be mapped to one unique rectangular grid.
3. **Match the recipe before moving items.** Build the exact trimmed grid shape, including internal empty cells, and compare it with the registered mechanical-crafting recipe. Validate ingredient alternatives against the actual selected item stacks.
4. **Preflight every cell.** Simulate all item insertions, ensure each non-empty cell has exactly the required stack, and ensure every empty cell can be covered. Record exact source inventory slots, counts, cell positions, and cover state before the first mutation.
5. **Preflight output handling.** Establish a controlled output destination with enough capacity for the result and all crafting remainders. Do not start a recipe if Create would eject output into the world or if an unrelated hopper/belt could take it.
6. **Commit with rollback.** Insert cells and apply covers only after the entire preflight succeeds. If any cell fails, restore exact original stacks and cover states. Never rely on Create's eject behavior as rollback.
7. **Start through Create's native path.** Let the normal connected-crafter start checks and state machine run. Do not write phase, countdown, or grouped-item internals to force progress.
8. **Persist and reconcile.** Save the graph identity, recipe ID, expected cell contents, covers, source bag slots, expected result/remainders, output destination, and observed output counts. On reload, reconcile actual machine state before resuming; if the graph changed or state is ambiguous, pause and flag the order rather than extracting or duplicating items.
9. **Collect incrementally.** Handle partial insertion and partial output collection. Complete the job only after the result and all crafting remainders have been verified in Borya's inventory. Detect unexpected/excess output and stop safely.

## Required tests before enabling the station

- Grid coordinate reconstruction for all horizontal facings and every supported `POINTING` direction.
- Shaped recipes with internal holes, trimmed outer rows/columns, and multiple ingredient alternatives.
- Missing cover, occupied cell, covered cell, stale/changed graph, cycle, unloaded chunk, and insufficient permission.
- Full output inventory, partial insertion, unrelated hopper/belt, crafting remainders, and output destination removal.
- Failure after each individual cell insertion, with exact source inventory and cover rollback.
- Save/reload in every native phase, including partial output insertion.
- Cancellation and machine break/removal without item loss or duplication.
- No Create installed: Borya Plus still loads and this adapter remains inactive.

Until these conditions pass, recipe lookup and ingredient gathering may be offered, but the production planner must continue to reject `MECHANICAL_CRAFTER` as an automatic station.
