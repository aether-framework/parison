# Worked example: the Glazz2D module

The Glazz2D module (`core.glazz2d`, `parison-core-modules/parison-module-glazz2d`) adds what the Glazz2D engine needs
to the map, and nothing of it lives in the Map module. It is the first real module built on
[Extending the map](maps.md), so it shows every extension point at work on a large map: Starely's master, 720 by 480
tiles with 186,065 objects. Read it next to that page.

What it adds:

| Need of the engine | Extension point | Class or file |
|---|---|---|
| What each layer means (collision, sorting, lights, ambient life, seasons) | `LAYER_ROLES` | `Glazz2dRoles` |
| Pixel-exact collision from rectangles and painted data layers | the roles, read by `CollisionPixels` | `CollisionPixels` |
| Routes that follow the player's feet | `WALKABILITY` | `FootWalkability` |
| A collision mask per tile | `TILE_DATA`, a payload | `TileMask` |
| The masks as a file beside each TSX | a contributed tileset format | `MaskSidecar` |
| The world of 64-tile chunks with collision bitfields | a contributed map format | `WorldExport`, `ChunkSplit`, `Bitfields` |
| The map contract's rules | `CHECKS` | `ContractChecks`, `contract.json` |
| The game's light and weather over the map | `core.map/view-settings@1`, `core.map/overlays@1` | `src/main/web/src/` |
| Editing a tile's mask in the tileset editor | `core.map/tileset-panels@1` | `src/main/web/src/MaskPanel.tsx` |

## Roles instead of names

The engine finds its layers by name: `Collision`, `YSort`, `Lights`. The module contributes a role per meaning and
lets the role recognize those names, so the files keep the names Tiled shows and no code compares strings:

```java
spec.contribute(MapApi.LAYER_ROLES, LayerRole.builder("collision")
        .displayName(LocalizedText.of("Collision", Map.of("de", "Kollision", "ja", "当たり判定")))
        .layerKinds(LayerKind.OBJECTS, LayerKind.DATA)
        .names("Collision")
        .build());
```

A contributed role that recognizes a layer's name takes the layer over from the Map module's built-in
`core.map:collision`, but only for the layer kinds it allows and on the maps it accepts. The Glazz2D roles accept the
engine's maps, finite and orthogonal with the contract's `env.tod.stops` or the map class `core.glazz2d:map`:

```java
LayerRole.builder("collision")
        .onMaps(Glazz2dRoles::isEngineMap)
        .layerKinds(LayerKind.OBJECTS, LayerKind.DATA)
        .names("Collision")
        .build();
```

So Starely's `Collision` layer no longer blocks every cell a one-pixel rectangle touches, while the project's other
maps, an isometric test map or a tile layer named `Collision`, keep the built-in collision.

## Collision as pixels

Starely's collision is 156,362 rectangles of a few pixels each, the row runs of per-tile masks. The module reads them
as pixels: a rectangle makes every pixel it touches solid, from `floor(x)` to `ceil(x + w)`, and a data layer with the
collision role adds its non-zero cells at its subdivision (16 cells per tile of 16 pixels is one cell per pixel). A
season adds the layer of the season collision role whose `season` property names it.

Walkability blocks a cell where the player's foot box, 10 by 4 pixels centered on the cell, touches a solid pixel. On
Starely's master that blocks 99,795 of 345,600 cells, in about 0.2 s, and the `Maps` service's routes follow it:

```java
final Optional<Route> route = maps.route(mapId, from, to, Walker.PERSON);
```

The rectangles stay the stored form, so Tiled and the TMX file see exactly what they saw before.

## Tile data: the collision mask

A mask is the module's payload `core.glazz2d:mask`, version 1:

```json
{"kind": "water", "rows": ["................", "..############..", "..."]}
```

One row per pixel row from the top, `#` solid and `.` free; `water` is cancelled by a `deck` on the same cell. The
payload lives on the tileset's tiles and passes untouched while the module is absent. A tile that is in a tileset only
for its payload is not written to the TSX file, so Tiled's file stays byte for byte what it was.

People edit a tile's mask in the tileset editor, in the panel the module adds through
`core.map/tileset-panels@1` (`MaskPanel.tsx`): the tile enlarged with its solid pixels over it, painted by dragging (a
drag that starts on a solid pixel frees pixels) or with a pixel cursor at the keyboard, the kind of ground, and fill,
clear, invert and remove. A drag is one undo step. See [Tile data and the tileset editor](tilesets.md).

The tileset format "Glazz2D collision masks" (`glazz2d-masks`) writes a tileset's masks beside its TSX file as
`<tileset>.json`, in the layout of the engine's mask file, and reads such a file back. Choose it in the project's
export settings for tilesets next to `tsx`.

## A format of another module's type

The world export is a format for the Map module's map type, contributed from the integration:

```java
spec.contributeFormat(MapApi.MAP, new DataVersion(1), new WorldExport());
```

It does not write Tiled's XML a second time. It asks the `Maps` service, version 1.2, for the bytes the Map module's
own `tmx` format writes, and splits those:

```java
final Maps maps = context.services().find(MapApi.MAPS, "^1.2").orElseThrow();
final byte[] tmx = maps.tmx(content).orElseThrow();
```

What it writes, in a directory named after the map:

- `<stem>.world`: Tiled's world file with every chunk;
- `world/<stem>_<cx>_<cy>.tmx`: the chunks of 64 by 64 tiles. Tile objects go to the chunk of their foot pixel,
  rectangles of the collision and ambient layers are cut at chunk lines (further pieces get ids from 1,000,000), every
  other object goes whole to the chunk of its center, and every chunk carries `chunk_x`, `chunk_y`, `master`,
  `master_width`, `master_height`, `split_id_base` and the map's own properties;
- `world/collision/<cx>_<cy>.png` and `world/collision/<season>/<cx>_<cy>.png`: 1-bit bitfields, black where solid.

The files are laid out as they lie beside the map's TMX file in the engine's project: copy the directory's content
next to the map. Exported from Starely's master, all 325 files are byte for byte Starely's own, and every other
Starely map the export takes matches what Starely's `chunk.py` splits from it; the module's tests compare both
whenever Starely's checkout is present. The export finds the collision and ambient layers by name on every map, as
`chunk.py` does, whether or not the map carries the contract's marker: choosing the engine's world says the map is the
engine's.

An infinite map's world covers the smallest rectangle of tiles that holds a painted tile, a painted cell or a placed
object, as Tiled does when it writes an infinite map to a format of fixed size. The chunks are cut from that
rectangle's first tile, `master_width` and `master_height` are its size, and the rectangle's offset is kept twice, so
everything stays where it was drawn: the world file places each chunk at its first tile's position in the map's own
pixels (negative left of and above the map's origin), and each chunk carries the rectangle's first column and row as
the `int` properties `origin_x` and `origin_y`, after `split_id_base`. A tile at column `c` of chunk `cx` lies at
column `origin_x + 64 cx + c` of the map. An empty infinite map gives a world file without maps. Finite maps carry
neither property, so their files stay byte for byte as before.

A map that is not orthogonal is refused before anyone exports: `WorldExport.refusal` returns a `FormatRefusal` that
says so in English, German and Japanese and names `tmx` instead, and the export settings show it beside the format.

To export both at once, give the map type two formats in the export settings: `tmx` and `glazz2d-world`.

## Checks with a place

The contract of Starely's maps (221 map properties, the layers' properties, the kinds of lights, forage, ambient life
and activities with their shapes and required properties) is the data file `contract.json`. `ContractChecks` reads it
and reports, for maps that carry `env.tod.stops`:

```java
spec.contribute(MapApi.CHECKS, new ContractChecks(MapContract.SHIPPED));
```

Every problem names its layer, its object and the cell the object lies on, so the map's problem list can show it.
Some rules name tilesets the map does not use, such as the birds' tileset; a check finds those by file name with
`MapCheckContext.tilesetAt(path)`.

## Project types instead of a game module

Starely's game kinds (lamps, windows, forage spots, bird perches, critter homes, activities and the rest of the
contract) are not code. They are project types, `starely.tiled-project` in the module's test resources, generated once
from Starely's contract: import it into the Starely project and the inspector and Tiled show typed fields. The test
`StarelyTypesTest` writes it again with `-Dglazz2d.regenerate=true` when the contract changes.

## The browser: view settings and an overlay

The module's UI contributes three view settings and one overlay, and nothing else:

```ts
contribute("core.map/view-settings@1", "time", {
  kind: "choice",
  title: "preview.time",
  choices: TIMES.map((value) => ({ value, title: `preview.${value}` })),
  initial: "off",
});
contribute("core.map/overlays@1", "light", { title: "preview.overlay", group: "view", initiallyOn: true, load: async () => (await import("./overlay.ts")).preview });
```

The overlay reads the settings from `map.settings` and the map's `env.*` and `weather.*` properties from
`map.properties`, and turns the game's shader formulas into veils of color. Veils are static per image tile, so the
map draws them once: the preview costs nothing per frame, also where the browser draws in software. Night is capped so
the map stays readable. Rain and snow fall in `drawLive`, at most 140 particles in view, their streaks and flakes
growing as the map is zoomed out so the weather stays visible, and not at all when the person asks for reduced motion.

## A document type for the engine's files

The engine reads `seasons.json` and `weather.json` beside its maps. The module keeps them as its one document type,
`core.glazz2d:data-file`: brought in with the game's folder, files of those names become documents whose text is kept
exactly, and the format "JSON, as read" writes each back byte for byte in its folder when the project is exported. A
file is claimed only when it starts as the engine's do (UTF-8, a JSON object with the engine's keys), so another
engine's `seasons.json` stays what it was.
An editor comes later; until then the documents open in a short note.

## Testing

- `WorldExportCorpusTest`, `MaskSidecarTest`, `ContractChecksCorpusTest` and `StarelyTypesTest` compare with Starely's
  own files and are skipped, with a message, when Starely's checkout is not there (`-Dstarely.map` names its `map`
  folder).
- `FootWalkabilityTest` asks the real `Maps` service with the module's contributions, as another module would.
- The web tests run the overlay against a painter that refuses words-less items, as the map's painter does.
