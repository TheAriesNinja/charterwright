# Charterwright

**Charterwright** is an automated architectural, settlement, and builder mod for **Minecraft 1.21.1** (**NeoForge 21.1**, **Java 21 LTS**). It enables players to place data-driven JSON structures in both Survival and Creative modes with canonical rotation/mirroring, preflight terrain validation, dependency-ordered construction, Charter Stone settlement protection, autonomous Builder NPCs, an Architect's Blueprint Book GUI with in-world wireframe previews, and an optional off-tick AI architectural planner.

---

## Overview & Standalone Architecture

Charterwright is built to function completely standalone—no external library mods, nation mods, or AI services are required. At the same time, its public API under `com.ariesninja.charterwright.api` and `SettlementRecord.parentNationId` (`Optional<UUID>`) provide clean integration hooks for a future **Kingdom Mod** without introducing hard dependencies.

Key architectural guarantees:
- **Zero-mutation preflight validation**: `StructuralSanitizer` inspects world bounds, loaded chunks, active reservations, territory ownership, protected blocks (`Bedrock`, portals, command/structure blocks, `BlockEntity` containers), and foundations before modifying any block.
- **Snapshot-isolated builds**: `BuildQueueManager` executes immutable `JobSnapshot` instances so server `/reload` calls never disrupt active builds.
- **Two-pass dependency placement**: `PlacementSorter` places solid structural blocks first (Pass 1) and attached/multipart blocks (`DoorBlock` `LOWER` before `UPPER`, `BedBlock` `FOOT` before `HEAD`, torches, lanterns, ladders, signs, redstone, carpets) second (Pass 2).
- **Spatial overlap locking**: `ActiveReservationTracker` maintains per-dimension `BoundingBox` reservations so overlapping worksites cannot collide.

---

## Settlements & the Charter Stone

Settlements are entirely optional—standalone construction in unclaimed wilderness remains unrestricted (`settlementId = Optional.empty()`). When players want territory protection and town progression, they place a physical **Charter Stone** (`charterwright:charter_stone`).

### Charter Stone Lifecycle
- **Founding**: Placing a Charter Stone in the Overworld or any dimension founds an `OUTPOST` settlement (`<PlayerName>'s Outpost`) centered on the Charter Stone, provided the claim does not overlap another settlement in that dimension.
- **Inspecting**: Right-clicking the Charter Stone displays the settlement's name, tier, owner, XZ bounds, and status.
- **Persistence**: Breaking a Charter Stone does **not** erase the settlement record from `CharterSavedData` (`charterwright_settlements` attached to Overworld `DataStorage`); settlements persist across restarts until deliberately removed via `/charterwright settlement abandon confirm`.

### Settlement Tiers (Configurable)
Territories are dimension-isolated horizontal XZ claims:

| Tier | Default Chunk Footprint | Default Block Size | Default Half-Extent |
| :--- | :--- | :--- | :--- |
| `OUTPOST` | 3x3 chunks | 48x48 blocks | 24 blocks |
| `HAMLET` | 5x5 chunks | 80x80 blocks | 40 blocks |
| `VILLAGE` | 7x7 chunks | 112x112 blocks | 56 blocks |
| `TOWN` | 9x9 chunks | 144x144 blocks | 72 blocks |

### Territory Protection
- `StructuralSanitizer` rejects blueprints whose footprint straddles multiple settlements or intersects a settlement without authorization from the owner or `authorizedPlayers`.
- Cross-dimension isolation guarantees claims in `minecraft:overworld`, `minecraft:the_nether`, and `minecraft:the_end` never collide at identical XZ coordinates.

---

## Survival Material Economy & Construction Controller

In Survival mode, structures are built block-by-block from real materials using the **Construction Controller** (`charterwright:construction_controller`).

- **Material Folding (`BlueprintMaterialCalculator`)**: Derives shopping lists directly from `BlueprintDefinition` blocks, folding two-half doors (`DoubleBlockHalf.LOWER`) and two-part beds (`BedPart.FOOT`) into single items while ignoring air and unobtainable blocks.
- **Atomic Inventory Consumption (`SupplyInventoryService`)**: Scans adjacent inventories via NeoForge `Capabilities.ItemHandler.BLOCK` (chests, barrels, depots) and extracts exact required items atomically without duplication or partial loss.
- **Controller State Machine (`ConstructionControllerBlockEntity`)**:
  - `IDLE` -> `BUILDING` -> `WAITING_FOR_RESOURCES` (throttled retry when supplies run low) -> `COMPLETED` / `CANCELLED`.
  - Automatically releases spatial locks in `ActiveReservationTracker` on completion, cancellation, or controller removal.
- **Crash-Safe Persistence (`ConstructionSavedData`)**: Saves active and paused worksites (`WorksiteRecord`, cursor index, `ControllerState`, creative bypass flag, bounding box) to Overworld `DataStorage` under `"charterwright_construction"` and restores spatial reservations cleanly on server restart.

---

## Builder NPCs

Charterwright adds the **Builder NPC** (`charterwright:builder_npc`, with Creative spawn egg `charterwright:builder_npc_spawn_egg`):

- **State Machine (`BuilderState`)**: `IDLE`, `MOVING_TO_SITE`, `WORKING`, `WAITING_FOR_RESOURCES`, `RETURNING_HOME`.
- **AI & Worksite Navigation (`BuilderWorksiteGoal`)**:
  - Navigates toward active target blocks (`ConstructionControllerBlockEntity.getCurrentTargetPos()`) and swings its main arm while placing blocks.
  - Waits near the Construction Controller when `WAITING_FOR_RESOURCES`.
  - Tracks movement progress and performs a safe perimeter relocation (`findSafePerimeterStandPos`) after 5 seconds (100 ticks) if terrain stalls pathfinding.
  - Persistent (`removeWhenFarAway = false`) so active builders never despawn mid-build.
- **Worksite Coordination (`WorksiteBuilderCoordinator`)**: Reuses nearby `IDLE` builders or auto-spawns a builder (configurable) without creating duplicates per `jobId`, and either keeps builders as `IDLE` residents or dismisses them upon completion based on server config.

---

## Architect's Blueprint Book, GUI, Preview & Recipes

The **Architect's Blueprint Book** (`charterwright:blueprint_book`) provides a visual, command-free survival and creative building workflow:

- **Selection State (`BlueprintBookSelection`)**: Persists selected blueprint ID, clockwise rotation (`0°`, `90°`, `180°`, `270°`), mirror mode (`NONE`, `X`, `Z`), and terrain policy (`SURFACE_CLEARING`, `STRICT_AIR_ONLY`, `TERRAIN_REPLACEMENT`) in item `DataComponents.CUSTOM_DATA`.
- **Server-Authoritative Networking**:
  - `SyncBlueprintCatalogPayload` (Server -> Client): Synchronizes registered templates, dimensions, folded survival material counts (`BlueprintCatalogEntry`), AI availability, and the held book's selection.
  - `UpdateBlueprintBookPayload` (Client -> Server): Validates and updates the held book's selection server-side.
  - `RequestAiBlueprintPayload` (Client -> Server): Submits bounded prompts (up to 256 characters) for off-tick AI generation.
- **Client GUI & In-World Preview**:
  - `BlueprintBookScreen`: Cycle templates, adjust rotation/mirror/terrain policy, inspect itemized material requirements, and trigger AI generation when enabled.
  - `BlueprintPreviewRenderer`: Renders a lightweight wireframe bounding-box preview (`RenderLevelStageEvent`) anchored at the targeted block face while holding the Blueprint Book.
- **Direct Controller Activation**: Right-clicking a `ConstructionControllerBlock` while holding a configured `BlueprintBookItem` applies the book's template, player-facing rotation, mirror mode, and terrain policy immediately (using Creative bypass in Creative mode or adjacent chests in Survival).

### Survival Crafting Recipes
Registered under `data/charterwright/recipe/`:
- **Blueprint Book** (`charterwright:blueprint_book`): `minecraft:book`, 2x `minecraft:paper`, `minecraft:feather`, `minecraft:blue_dye`
- **Construction Controller** (`charterwright:construction_controller`): `minecraft:crafting_table`, 5x `minecraft:iron_ingot`, `minecraft:redstone`, 2x `#minecraft:planks`
- **Charter Stone** (`charterwright:charter_stone`): 6x `minecraft:chiseled_stone_bricks`, 2x `minecraft:gold_ingot`, `minecraft:compass`

---

## Commands (`/charterwright`)

All subcommands under `/charterwright` require permission level `2` (`ArchitectCommands`):

| Command | Description |
| :--- | :--- |
| `/charterwright status` | Shows loaded templates, active/queued jobs, active reservations, and blocks-per-tick budget. |
| `/charterwright list` | Lists all registered blueprints with ID, display name, category, and size (`W x H x L`). |
| `/charterwright clear` | Cancels all queued/active jobs and releases all reservations without deleting placed blocks. |
| `/charterwright validate <template> [facing] [mirror]` | Runs a read-only `StructuralSanitizer` dry run at the caller's target origin and reports pass/fail status, block count, and clearable clutter. |
| `/charterwright build <template> [facing] [mirror]` | Enqueues an instant/queue-driven `BUILD` job with optional facing (`north`, `south`, `east`, `west`; defaults toward player) and mirror (`none`, `left_right`, `front_back`). |
| `/charterwright generate <prompt>` | Calls the configured AI planner off-tick, compiles a parametric blueprint, registers it, validates terrain, and enqueues construction if valid. |
| `/charterwright materials <template>` | Prints a sorted survival material shopping list computed by `BlueprintMaterialCalculator`. |
| `/charterwright worksites` | Lists active and waiting worksites persisted in `ConstructionSavedData` with coordinates, state, and progress percentage. |
| `/charterwright settlement info` | Displays name, ID, tier, owner, member count, Charter Stone coordinates, and XZ bounds for the settlement at the caller's position. |
| `/charterwright settlement list` | Lists all settlements across dimensions with tier and XZ bounds. |
| `/charterwright settlement upgrade` | Promotes the caller's settlement (`OUTPOST` -> `HAMLET` -> `VILLAGE` -> `TOWN`) if owned and non-overlapping. |
| `/charterwright settlement abandon confirm` | Permanently removes the caller's owned settlement record from `CharterSavedData` (omitting `confirm` prompts confirmation). |
| `/charterwright builder list` | Lists `BuilderNpcEntity` instances in the current level with coordinates, state, and assignment. |
| `/charterwright builder spawn` | Spawns a Builder NPC at the caller's position and binds it to the nearest active Construction Controller within 48 blocks if present. |
| `/charterwright builder recall` | Teleports assigned Builder NPCs safely back to their controller perimeter. |

---

## Datapack Blueprint JSON Schema v1

Datapack templates load automatically on startup and `/reload` via `BlueprintReloadListener` from:

```text
data/<namespace>/charterwright_templates/<name>.json
```

### Built-In Starter Templates
- `charterwright:watchpost_starter` — Always-available built-in fallback watchpost (`3x5x3`, ladders, wall torches, `entrance` & `foundation_post` markers)
- `charterwright:timber_cabin` — Data-driven `7x5x7` gabled timber cabin
- `charterwright:charter_hall` — Data-driven `11x6x9` administrative hall with `entrance` & `workstation` markers
- `charterwright:supply_depot` — Data-driven `9x5x7` logistics depot with `entrance` & `supply_chest` markers

### Schema v1 Example
```json
{
  "schema_version": 1,
  "display_name": "Mini Watchpost",
  "category": "defense",
  "default_facing": "north",
  "terrain_policy": "SURFACE_CLEARING",
  "foundation_mode": "FULL_FOOTPRINT",
  "anchor": [1, 0, 1],
  "size": [3, 3, 3],
  "palette": {
    "S": { "block": "minecraft:stone_bricks" },
    "P": { "block": "minecraft:oak_planks" },
    "D": {
      "block": "minecraft:oak_door",
      "properties": { "facing": "north", "half": "lower", "hinge": "left", "open": "false" }
    }
  },
  "layers": [
    ["SSS", "SPS", "SSS"],
    ["SDS", "P.P", "SPS"],
    ["SSS", "SSS", "SSS"]
  ],
  "markers": {
    "entrance": [[1, 1, 0]]
  }
}
```

Supported `terrain_policy` values: `STRICT_AIR_ONLY`, `SURFACE_CLEARING`, `TERRAIN_REPLACEMENT`.  
Supported `foundation_mode` values: `FULL_FOOTPRINT`, `PERIMETER_ONLY`, `ANCHOR_POINTS`, `NONE`.

---

## Server Configuration & Optional AI Provider

Server configuration lives in the `charterwright-server.toml` (`ModConfig.Type.SERVER`) generated per world:

- **`[ai]`**:
  - `mode`: `DISABLED` (default), `OLLAMA`, or `OPENAI_COMPATIBLE`
  - `baseUrl` (default `http://localhost:11434/api`), `model` (default `llama3.1:8b`), `apiKey` (never logged, serialized into `SavedData`, or synced to clients)
  - `allowLocalLan` (`false` default), `requestTimeoutSeconds` (`20`), `maxConcurrentRequests` (`2`), `perPlayerCooldownSeconds` (`10`)
  - Bounding clamps: `maxFootprintWidth` (`24`), `maxFootprintLength` (`24`), `maxFloors` (`3`)
  - **SSRF Guard (`EndpointValidator`)**: Allows HTTP/HTTPS only on loopback (`localhost`, `127.0.0.1`, `::1`), requires HTTPS for remote endpoints, and blocks cloud metadata / link-local / private ranges unless explicitly permitted via `allowLocalLan`.
  - **Parametric Compiler (`ParametricBlueprintCompiler`)**: AI responses emit high-level semantic intent (`SemanticBuildingPlan`) which Java deterministically compiles into structurally valid `BlueprintDefinition` layouts.
- **`[settlement]`**: Configurable widths for `outpostBlockWidth` (`48`), `hamletBlockWidth` (`80`), `villageBlockWidth` (`112`), and `townBlockWidth` (`144`).
- **`[construction]`**: `blocksPerTick` (`32`, clamped `>= 1`) and `maxConcurrentJobs` (`16`, clamped `>= 1`).
- **`[builder]`**: `autoSpawnForWorksites` (`true`) and `dismissOnCompletion` (`false`).

---

## Development & Testing

### Requirements
- **Java**: Eclipse Temurin / OpenJDK **21 LTS**
- **Minecraft**: `1.21.1`
- **NeoForge**: `21.1.268`

### Gradle Commands
```powershell
./gradlew test compileJava
```

```powershell
./gradlew runClient
```
