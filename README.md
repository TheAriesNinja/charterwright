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
- **Inspecting & Upgrading**: Right-clicking the Charter Stone displays the settlement's name, tier, owner, XZ bounds, active status, and tier perks; **Shift + Right-clicking** as the settlement owner promotes the settlement to the next tier (`OUTPOST` -> `HAMLET` -> `VILLAGE` -> `TOWN`).
- **Persistence**: Breaking a Charter Stone does **not** erase the settlement record from `CharterSavedData` (`charterwright_settlements` attached to Overworld `DataStorage`); settlements persist across restarts until deliberately removed via `/charterwright settlement abandon confirm`.

### Settlement Tiers & Progression Perks (Configurable)
Territories are dimension-isolated horizontal XZ claims with configurable progression perks (`SettlementMobSpawnHandler`, `StructuralSanitizer`, `WorksiteBuilderCoordinator`, `SettlementPopulationCoordinator`):

| Tier | Default Size | Max Builders | Max Blueprint Size | Hostile Spawn Reduction | Max Residents |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `OUTPOST` | 48x48 (3x3 chunks) | 1 | 12x12 | 35% | 4 |
| `HAMLET` | 80x80 (5x5 chunks) | 2 | 16x16 | 60% | 8 |
| `VILLAGE` | 112x112 (7x7 chunks) | 4 | 20x20 | 85% | 14 |
| `TOWN` | 144x144 (9x9 chunks) | 6 | 24x24 | 100% | 24 |

Unclaimed wilderness remains unrestricted (`settlementId = Optional.empty()`).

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

## Themed Resident & Guard NPCs, Builder NPCs & Exterior Polish

Charterwright populates completed settlements with both construction workers and town inhabitants:

- **Builder NPC (`charterwright:builder_npc`)**:
  - `BuilderState`: `IDLE`, `MOVING_TO_SITE`, `WORKING`, `WAITING_FOR_RESOURCES`, `RETURNING_HOME`.
  - `BuilderWorkStage`: `IDLE`, `CLEARING`, `FOUNDATION`, `BUILDING`, `FURNISHING`, `DECONSTRUCTING` with live swing animations and stuck-recovery nudges (`BuilderWorksiteGoal`).
  - Coordinated via `WorksiteBuilderCoordinator`, respecting settlement tier max concurrent builder caps.
- **Themed Resident & Guard NPCs (`charterwright:settler_npc`, spawn egg `charterwright:settler_npc_spawn_egg`)**:
  - `SettlementPopulationCoordinator` automatically assigns role-appropriate NPCs upon building completion (`GUARD` for watchposts/towers/gatehouses/keeps, `BLACKSMITH` for forges, `INNKEEPER` for taverns, `BAKER` for bakeries, `FARMER` for farms/barns/stables, `MERCHANT` for markets/depots, `SCHOLAR` for libraries/chapels/halls, `APOTHECARY`, `WOODCUTTER`, `HUNTER`), capped by the settlement tier's `maxResidents`.
  - `SettlerRoutineGoal` schedules daytime work at workstations, evening socializing near lit lanterns/torches, and night rest near beds, while Guards (`SettlerRole.GUARD`) patrol perimeter waypoints (`PATROLLING`) and defend against nearby monsters (`DEFENDING`).
- **Exterior Settlement Polish (`ExteriorPolishPlanner`)**:
  - Optionally places palette-matched perimeter fencing with an entrance fence gate, flanking lantern streetlamp posts, and a formatted building nameplate sign when construction finishes (controlled in `charterwright-server.toml` under `[polish]`).

---

## City Layout & District Planner (`v1.4.0`)

Charterwright can lay out and construct full multi-building towns with connected infrastructure:

- **Zoned Districts (`CityLayoutPlanner`)**: Divides city plots cleanly into `CENTRAL_SQUARE`, `PERIMETER_DEFENSE`, `ARTISAN_MARKET`, and `RESIDENTIAL` quarters with zero overlapping lots, configurable lot spacing, and strict adherence to per-building footprint bounds and claimed settlement borders.
- **Road & Lantern Network (`RoadNetworkPlanner`)**: Grades corridors and lot footprints (`SITE_PREP`), builds intersecting palette-matched cobblestone/gravel avenues, central plazas, and spur connections, places flanking lantern streetlamps, and erects optional perimeter defensive walls with gate archways.
- **Staged City Build Queue (`CityBuildQueueManager`)**: Executes construction cleanly in four ordered phases (`SITE_PREP` -> `ROADS_AND_LAMPS` -> `CORE_LANDMARKS` -> `SECONDARY_BUILDINGS` -> `COMPLETED`) while throttling per-tick block placements and capping max concurrent Builder NPCs.
- **Built-In City Presets & Optional AI City Theme (`CityPreset`, `AiCityThemePlanner`)**: Includes offline presets `Medieval Market Town`, `Fortified Border Keep`, and `Timberland Hamlet` backed by the 20 furnished built-in templates, plus optional off-tick AI theme customization (`gemini-3.5-flash-lite` default).
- **Town Charter Stone Action**: Right-clicking an owned Charter Stone while holding an Architect's `BlueprintBook` launches a city layout matching the settlement tier and book's regional palette.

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
| `/charterwright resident list` | Lists spawned `SettlerNpcEntity` residents and guards with position, role, activity, and home position. |
| `/charterwright city presets` | Lists built-in city presets (`medieval_market_town`, `fortified_border_keep`, `timberland_hamlet`). |
| `/charterwright city plan <preset>` | Runs a read-only dry-run city layout and displays bounds, lot count, road blocks, and lamps. |
| `/charterwright city build <preset> [theme]` | Plans and enqueues a staged city build (optionally themed off-tick via AI when enabled). |
| `/charterwright city status` | Reports active city build stage, progress percentage, lots, and concurrent builder cap. |
| `/charterwright city cancel` | Cancels all active city builds and releases spatial reservations and builders. |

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
- **`[settlement]`**: Configurable widths (`outpostBlockWidth`..`townBlockWidth`), `maxSettlementsPerPlayer` (`-1` default = unlimited, enforcing only non-overlapping zones), `enforceTierBlueprintScale`, `enableHostileSpawnReduction`, and per-tier `MaxConcurrentBuilders`, `MaxBlueprintSize`, `HostileSpawnReduction`, and `MaxResidents`.
- **`[construction]`**: `blocksPerTick` (`32`, clamped `>= 1`), `maxConcurrentJobs` (`16`, clamped `>= 1`), `autoClearTerrain`, `maxFoundationFillDepth`, and `foundationFillBlock`.
- **`[builder]`**: `autoSpawnForWorksites` (`true`), `dismissOnCompletion` (`false`), and `maxVisibleBuilders` (`4` physical Builder NPC entities per active zone while maintaining logical build throughput).
- **`[settlers]`**: `autoSpawnOnCompletion` (`true`).
- **`[polish]`**: `enableExteriorPolish`, `enableStreetlamps`, `enableBuildingNameplate`, and `enablePerimeterFencing`.
- **`[city]`**: `blocksPerTick` (`32`), `maxConcurrentBuilders` (`4`), `defaultRoadWidth` (`3`), `lotSpacing` (`4`), and `aiThemeModel` (`gemini-3.5-flash-lite`).
- **`[performance]`**: `enableOverloadWarnings` (`true`), `enableAutoBuildThrottling` (`true`), `warningMsptThreshold` (`40.0`), `criticalMsptThreshold` (`48.0`), and `maxTotalActiveQueuedBlocks` (`250000`) via `ServerHealthMonitor` (steps `blocksPerTick` down `32 -> 16 -> 8` under sustained load and recovers below `32.0 ms`).
- **`[guards]`**: `enableAutoSettlementGuards` (`true`) and `guardRespawnSeconds` (`300`) controlling automatic Charter Stone garrisons and death respawn cooldowns.
- **`[leaders]`**: `enableSettlementLeaders` (`true`) and `leaderRespawnSeconds` (`300`) controlling settlement nobility leaders and death respawn cooldowns.
- **`[citizens]`**: `enableSettlementCitizens` (`true`) and `citizenRespawnSeconds` (`300`) controlling tier-scaled trading townsfolk, 200-tick workstation scans, and respawn cooldowns.

---

## v1.5.0 Civic Core, Unified City Planner, GUIs & Palettes

- **Paired 144x144x144 Civic Core Zones (`CharterZoneSavedData` / `charterwright_zones.dat`)**: Placing a `CharterStoneBlock` and `ConstructionControllerBlock` orthogonally adjacent activates a `144x144x144` build cube centered on their midpoint. Using `BlueprintBook` anywhere inside an active cube queues multi-structure builds, renders a green/red wireframe preview, and supports Pass-2-first / Pass-1 top-down two-step deconstruction with Survival material refunds (0 drops in Creative).
- **Unified `CityPlannerBlock` (`charterwright:city_planner`)**: Combines Town-tier claim, supply inventory, and staged city generation (`medieval_market_town`, `fortified_border_keep`, `timberland_hamlet`).
- **Interactive Block GUIs (`MenuProvider` + `AbstractContainerMenu` + `Screen`)**: Right-clicking `ConstructionControllerBlock`, `CharterStoneBlock`, or `CityPlannerBlock` opens dedicated management screens displaying live build progress, Survival/Creative refund mode, tier selector & remote two-step zone destruction, city bounds toggles, and a live `ServerHealthMonitor` load badge.
- **10 Survival Regional Palettes (+ `DEFAULT`)**: Includes `Oak & Cobble`, `Spruce & Deepslate`, `Birch & Sandstone`, `Dark Oak & Stone Brick`, `Cherry & Calcite`, `Mangrove & Copper`, `Acacia & Terracotta`, `Bamboo & Purpur`, `Warped & Prismarine`, and `Crimson & Blackstone`.
- **Single-Step Commands**: `/charterwright build`, `/charterwright generate`, `/charterwright upgrade [tier]`, `/charterwright clear`, `/charterwright deconstruct [structure_id]`, and `/charterwright city <preset>` execute immediately without requiring follow-up block clicks (auto-placing a paired Civic Core or `CityPlannerBlock` when outside an active zone).
- **Tier-Scaled Settlement Guards (`GuardNpcEntity` & `SettlementGarrisonManager`)**:
  - Automatic Charter Stone garrisons scale by tier: Outpost (2 melee, Wood + Leather, 20 HP), Hamlet (4 melee, Stone + Shield + Chain/Leather, 26 HP), Village (4 melee + 2 ranged archers, Iron/Bow + Full Iron, 34 HP), Town (6 melee + 2 ranged crossbowmen, Diamond/Crossbow + Diamond/Iron, 44 HP), persisted via `GarrisonRecord` in `charterwright_zones.dat`.
  - Dedicated Creative-tab spawn eggs (`outpost_guard_spawn_egg`, `hamlet_guard_spawn_egg`, `village_guard_spawn_egg`, `town_guard_spawn_egg`) deploy manual guards immune to cap culling/downgrades, with empty-hand `Patrol Post` / `Hold Position` toggling and `0.0f` drop chances across all slots.
- **Rank-Specific Settlement Leaders (`SettlementLeaderRenderer` & `LeaderRegaliaLayer`)**:
  - Each Charter Stone maintains a persistent `SettlementLeaderEntity` (`LeaderRecord` in `charterwright_zones.dat`) syncing `leaderRank` and `leaderGender` across 10 nobility ranks (`Lord`/`Lady`, `Knight`/`Dame`, `Baron`/`Baroness`, `Viscount`/`Viscountess`, `Count`/`Earl`/`Countess`, `Marquess`/`Marchioness`, `Prince`/`Princess`, `Duke`/`Duchess`, `King`/`Queen`, `Emperor`/`Empress`) with 20 bespoke `64x64` outfit skins, custom 3D crowns/coronets/mantles/scepter/staff, gold particle pulses, and `0.0f` drop chances.
  - Configurable via the Charter Stone GUI title/gender selector or `/charterwright title <rank> [gender]`.
- **Tier-Scaled Functional Townsfolk (`SettlementCitizenEntity` & `SettlementCitizenManager`)**:
  - Automatic trading townsfolk scale per tier: Outpost (2: Woodcutter, Hunter), Hamlet (+3=5: 2 Farmers, Baker), Village (+3=8: Blacksmith, Alchemist, Innkeeper), Town (+4=12: 2 Merchants, Scribe, Stablemaster), and City Planner (14: +2 Merchants/Artisans), opening interactive `MerchantMenu` trade screens.
  - Binds NPC home/workstation waypoints to matching settlement buildings (`blacksmith_forge`, `bakery_mill`, `apothecary_shop`, `tavern_inn`, `market_hall`, `stables_yard`, `library_archive`/`grand_library`, etc.) or falls back to the Civic Core, runs on a lightweight 200-tick scan cadence, feeds `ServerHealthMonitor` telemetry, and persists via `CitizenRosterRecord` in `charterwright_zones.dat`.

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
