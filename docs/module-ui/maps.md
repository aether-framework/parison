# Extending the map

The Map module (`core.map`) is the host most game-data modules build on. A characters module places NPC spots, an
items module drops chests, a cutscene editor shows a stage, an engine module adds its collision. This page shows how
a module does that without owning the map. It covers the data side in Java and the browser side in TypeScript.

The rule behind all of it: **your module never writes a map document itself.** You describe what you add, the Map
module stores it, checks it, records the undo step and sends it to everyone live. Your own data lives in your own
documents and points at the map through references.

Read [Extension APIs](extension-apis.md) and [Provided components](provided-components.md) first if you have not
used slots before.

## Start here: an object kind in ten lines

Most modules begin with an **object kind**: a typed kind of map object, such as an NPC spot. Contribute it from your
module's integration with the Map module:

```java
// parison-examples: de.splatgames.parison.examples.characters.CharactersOnMaps
spec.contribute(MapApi.OBJECT_KINDS, ObjectKind.builder("npc-spot")
        .displayName(LocalizedText.of("NPC spot", Map.of("de", "NPC-Platz", "ja", "NPC の位置")))
        .icon("user-round")
        .shapes(ObjectShape.POINT)
        .location()
        .schema(PropertySchema.builder()
                .text("character").required()
                .enumeration("face", "down", "up", "left", "right").defaultValue("down")
                .integer("wait").unit(Unit.SECONDS).range(0, 600)
                .build())
        .build());
```

That is all a kind needs. With it, and nothing in the browser:

- the kind's id is `<your module>:npc-spot`, and an object is of the kind when its class is the kind's Tiled class
  (`tmxType`, the name by default), so maps from Tiled keep working;
- the insert tools offer "NPC spot", and its points show the kind's icon on the map and in Places;
- the inspector shows the schema's fields typed (an enum as a choice, `wait` with its unit and range) before the
  object's other properties;
- `.location()` makes its objects **locations**: other documents can point at them, they appear in location pickers,
  and a spot that is used cannot be deleted by accident.

The kind is described to the browser by the server (`GET …/extensions/core.map/object-kinds@1`), so you declare it
once, in Java.

## Property schemas

`PropertySchema` (package `de.splatgames.parison.map.api.schema`) types properties: text, multiline text, integers
and numbers with units, ranges and steps, booleans, colors, enums (single or flags, stored as names or indexes),
vectors, lists, nested classes, files, objects, locations, maps and references of any kind.

```java
// parison-examples: de.splatgames.parison.examples.maps.MapSchemaExamples
final PropertySchema spot = PropertySchema.builder()
        .enumeration("face", "down", "up", "left", "right").defaultValue("down")
        .label(LocalizedText.of("Facing", Map.of("de", "Blickrichtung", "ja", "向き")))
        .number("radius").unit(Unit.PIXELS).range(0, 1024)
        .location("home").kinds("acme.npc:npc-spot")
        .build();
```

A value whose text follows a grammar of its own gets a `ValueCodec`:

```java
final ValueCodec range = ValueCodec.of("acme.weather:range", text ->
        text.matches("\\d+-\\d+") ? Optional.empty()
                : Optional.of(LocalizedText.of("Write a range such as 2-5")));
final PropertySchema schema = PropertySchema.builder()
        .text("rain").codec(range)
        .build();
```

What to know:

- **Values stay Tiled's text.** A schema says what a property means; the stored value is the text Tiled writes, so a
  map round-trips through Tiled unchanged. `SchemaField.tiledType()` says how each type is written.
- **Schemas never refuse an edit.** Tiled allows any property, and so does a live edit. The inspector keeps values
  typed and refuses to send a value that does not fit; values that came from elsewhere are reported as problems.
- **The project's own types are schemas too.** `PropertySchema.of(projectTypes, "Light")` reads a Tiled class of the
  project's types document; the inspector uses the classes the same way. A module kind wins over a project class of
  the same name.
- **Unknown properties are allowed** unless the schema is `closed()`.

## Contracts, roles, tile data, checks and walkability

The other extension points follow the same pattern: contribute a value from your integration.

**Property contracts** type the properties of maps, layers (by role or kind), tilesets and tiles:

```java
spec.contribute(MapApi.PROPERTY_CONTRACTS, PropertyContract.forLayers(PropertySchema.builder()
                .bool("sort-by-y").defaultValue(true)
                .build())
        .roles("acme.engine:ysort")
        .group(LocalizedText.of("Sorting"))
        .build());
```

**Layer roles** say what a layer means to an engine, how it is recognized on import, and how many a map may have.
The Map module has one built in, `core.map:collision`, recognized by the layer name `collision`; a contributed
role that recognizes the same name takes the layer over, so an engine module decides what its collision means.

```java
spec.contribute(MapApi.LAYER_ROLES, LayerRole.builder("ysort")
        .displayName(LocalizedText.of("Sorted by y", Map.of("de", "Nach y sortiert")))
        .layerKinds(LayerKind.OBJECTS)
        .maxPerMap(1)
        .names("YSort")
        .figures(FigureDepth.SORTED)
        .build());
```

`figures(FigureDepth.SORTED)` says that your engine sorts its characters among the objects of such a layer, so a map
shown with figures draws them there and not above the roofs. It takes effect on object layers only, so the role must
allow them.

**Tile data** adds typed data to the tiles of a tileset, such as a collision mask. Its data is a payload of your
module (`module.payload(type, version, fixes)`), versioned and migrated by your fixes, and kept untouched while your
module is absent. Tiled's files never carry payloads. People see and edit it in the tileset editor through a panel your
module adds; [Tile data and the tileset editor](tilesets.md) shows how.

```java
spec.contribute(MapApi.TILE_DATA, TileDataKind.builder("mask")
        .displayName(LocalizedText.of("Collision mask"))
        .payload(MASK)
        .build());
```

**Checks** report problems with a severity, a place and words:

```java
spec.contribute(MapApi.CHECKS, context -> context.map().head().layers().isEmpty()
        ? List.of(MapProblem.of(MapProblem.Severity.WARNING, "no-layers",
                LocalizedText.of("The map is empty")))
        : List.of());
```

**Walkability** sources mark the cells a walker cannot enter. The built-in source blocks tiles with collision shapes
and everything on layers with the collision role; yours adds what only your engine knows:

```java
spec.contribute(MapApi.WALKABILITY, (context, walker, cells) -> {
    if (!walker.kind().equals("boat")) {
        cells.block(cells.area().x(), cells.area().y());
    }
});
```

Checks and walkability run on the server only. An object kind can also carry its own check and a payload of its own.

## Reading maps: the `Maps` service

Other modules read maps through the service `core.map/maps@1`, never through the map's documents. Every answer is
filtered by what the person may see.

In Java, from any context that has services, such as a format:

```java
// parison-examples: de.splatgames.parison.examples.characters.CharacterPlaces
final Optional<Maps> maps = context.services().find(MapApi.MAPS, "^1.1");
final List<String> spots = maps.map(service -> service.locations(LocationQuery.all()
                .withKinds("acme.npc:npc-spot")).stream().map(Location::name).toList())
        .orElse(List.of());
```

| Method | Answers |
|---|---|
| `maps()`, `map(id)` | summaries: size, orientation, cell size, layers |
| `locations(query)`, `location(ref)` | named or kinded objects by kind, map and name |
| `region(map, area)`, `cell(map, layer, x, y)` | cells of tile and data layers and the objects of an area |
| `walkability(map, walker)` | blocked cells, from the built-in and contributed sources |
| `route(map, from, to, walker)` | an A* route over the cells, on every orientation; empty when there is none |
| `problems(map)` | schema, contract and check problems |
| `tmx(map)` | the map's TMX file as the format `tmx` writes it (1.2), for a format that builds on it |

Questions too large to answer (more than about a million cells) answer empty instead of failing.

A check reaches tilesets the map does not use, by the file name a property gives, with
`MapCheckContext.tilesetAt(path)`. The [Glazz2D module](glazz2d.md) shows these at work.

In the browser, `useService("core.map/maps@1", "^1.1")` gives `maps`, `map`, `cell` and `region`, read from the
map's head and the parts in question. Locations, walkability, routes and problems need whole maps or other modules'
Java code, so they stay on the server.

## Locations and `LocationRef`

A record of your module points at a location with `LocationRef`, a map and an object's stable id:

```java
public record Schedule(String character, LocationRef morning, LocationRef evening) {
    public static final Codec<Schedule> CODEC = RecordCodecs.derive(Schedule.class);
}
```

Its codec is marked with the reference kind `core.map/location`, so the reference index knows about it:

- the map's inspector lists your document under "Used in" for that object;
- deleting the object live is refused (`in-use`) while a document the person sees uses it, and the editor says why;
- deleting the layer that holds the object is refused (`edit-refused`) by the same rule, and the editor names the
  documents before anything is deleted; references inside the layer itself do not count. If the question came too
  early, as when someone picks the place meanwhile, only that layer comes back and every other change is kept;
- archive imports point the reference at the new map id.

Deleting a whole map goes ahead (to the trash, where it can be undone); your references then point at nothing, as
references to any deleted document do.

### References in properties

A field of your object kind's schema, of a property contract or of a layer role that is a reference
(`FieldType.reference(...)`) is indexed as one, although a map stores it as plain text. You do nothing for it:
the person deleting your document sees the maps that use it, a map that names a missing document reports a problem, and
an archive import points the property at the copy. Maps saved before your schema said so are indexed when the server
starts. A document type of your own whose content has no codec for its references does the same with
`DocumentSpec.findsReferences(ReferenceFinder)`.

In the browser a location is `{ map: { document: "<map id>" }, object: "<object id>" }`; `useReferenceUses(
"core.map/location", mapId + "#" + objectId)` reads where one is used.

## The map's UI: slots

The Map module publishes the types of its slots as the types-only package `@parison-api/core.map` (see
[Extension APIs](extension-apis.md) for installing one). Every contribution runs in your module's scope and is
contained: one that throws is switched off with a note, reported against your module, and the map goes on. A
contribution changes the map only through the actions the host hands it.

### Overlays

An overlay draws on the map through the painter, never on a canvas. Static drawing is baked per image tile and costs
nothing per frame; `drawLive` is for the few things that move.

```ts
const spotsOverlay: MapOverlayImplementation<{ readonly night: boolean }> = {
  useData: (map) => {
    const night = map.settings.night === true;
    return useMemo(() => ({ night }), [night]);
  },
  drawChunk(painter, _chunk, data) {
    painter.rect({ x: 32, y: 32, width: 16, height: 16 }, { fill: "progress", opacity: 0.3, description: data.night ? "Spot at night" : "Spot by day" });
  },
  hit(at, data) {
    return at.x >= 32 && at.x < 48 && at.y >= 32 && at.y < 48 ? { label: data.night ? "Baker sleeps here" : "Baker works here" } : null;
  },
};

contribute("core.map/overlays@1", "spots", { title: "overlay.spots", group: "gameplay", load: async () => spotsOverlay });
```

Everything drawn has words (`description`), and `hit` gives the words the keyboard cursor reads and the status bar
shows. People switch overlays on and off in the view bar's menu; the choice is kept per person and project.

### Tools

A tool turns input into host actions. It receives input already in object space and snapped as the person set it,
by pointer or keyboard alike; it never sees the right mouse button, which always moves the map.

```ts
const placeSpot: MapToolImplementation<WorldPoint | null> = {
  init: () => null,
  onInput(event, hover, actions) {
    if ((event.kind === "apply" || (event.kind === "release" && !event.moved)) && event.point !== null) {
      const placed = actions.createObject("acme.npc:npc-spot", { shape: "point", at: event.point }, { name: "Baker", fields: { face: "up" } });
      actions.setStatus(placed.ok ? "Placed" : placed.refusal);
      return hover;
    }
    return event.kind === "hover" ? event.point : event.kind === "leave" ? null : hover;
  },
  drawPreview(painter, hover) {
    if (hover !== null) {
      painter.circle(hover, 6, { stroke: "accent", description: "New NPC spot" });
    }
  },
  describe: (hover) => (hover === null ? null : `New NPC spot at ${String(hover.x)}, ${String(hover.y)}`),
};

contribute("core.map/tools@1", "place", { title: "tool.place", icon: "user-round", key: "n", kinds: ["acme.npc:npc-spot"], load: async () => placeSpot });
```

- `createObject`, `setProperty` and `updateObject` check values against the kind's schema, make one labeled live
  step with undo, and answer `{ ok: true, value }` or `{ ok: false, refusal }` with words to show.
- A suggested `key` is taken only when it is free and is listed in the shortcut sheet.
- `apply` is Enter at the keyboard cursor: every tool works without a pointer.

### Inspector sections, commands, view settings and status items

```ts
function Schedule(props: ObjectInspectorProps): ReactElement {
  return (
    <button type="button" onClick={() => props.actions.setProperty(props.object.ref, "face", "left")}>
      Face left
    </button>
  );
}

contribute("core.map/inspectors@1", "schedule", { kinds: ["acme.npc:npc-spot"], title: "section.schedule", load: async () => Schedule });
contribute("core.map/commands@1", "face-up", { title: "command.faceUp", needs: "selection", kinds: ["acme.npc:npc-spot"], load: async () => faceUp });
contribute("core.map/view-settings@1", "night", { kind: "switch", title: "setting.night", initial: false });
contribute("core.map/status@1", "biome", { load: async () => Biome });
```

- An **inspector section** shows for objects of its kinds, after the kind's typed fields. It gets the object, the map
  and the same actions a tool has (no direct access to the map).
- A **command** appears in the map's Actions menu, for a selection of its kinds or always.
- A **view setting** is a switch or a choice beside the view's own; its value reaches overlays as `map.settings`,
  and the map's own properties reach them as `map.properties`.
- A **status item** shows a short fact for the cell under the cursor.
- A **tileset panel** (`core.map/tileset-panels@1`) shows and edits your data of the chosen tile in the tileset
  editor; see [Tile data and the tileset editor](tilesets.md).

## Embedding the map: stage and location field

Two provided components let your own views show the map without owning it.

```tsx
<ProvidedOutlet
  slot="core.map/stage@1"
  props={{ map: mapId, label: "Harbor stage", interactive: "pick", onPick: (pick) => setPicked(pick.cell) }}
  absent={<p>No map module</p>}
  fallback={<p>The stage failed</p>}
/>
<ProvidedOutlet slot="core.map/location-field@1" props={{ value: home, onChange: setHome, label: "Home", accepts: ["acme.npc:npc-spot"] }} absent={<p>No map module</p>} />
```

- **`core.map/stage@1`** is a read-only stage: the map with chosen layers and overlays, a camera you set (fit the map,
  fit an area, center a point), `interactive` none, pan or pick (by pointer and keyboard), and `drawLive` for your
  own actors, such as a cutscene's. It stops drawing when it is off screen. With `playing: false` its time stands still
  and it draws only when something changes. It shows every variant dimension at its base unless `state` says otherwise. When the map is saved, the
  stage keeps its picture until the changed parts are read and then changes in one step; the camera stays. The stages
  of a page share the memory for images: up to four in view use no more than one, so show fewer moving stages or plain
  pictures in a long list. A `drawLive` that throws is reported against your module and the stage stays.
  - **A playing scene leads the camera** with `shot`: it returns for each frame the `center` to show and, if you give
    the game's picture size as `frame`, the stage fits that picture and dims the rest. The person may always drag the
    map, also with the right button; from then on the view is theirs, the shot is not asked any more, and the stage
    shows the button back to the scene (`shotLabel`, or `returnToShot()` of the handle). For a person who asked for less
    motion, the stage turns camera moves into cuts, leaves out `shake` and offers a remembered switch that plays the
    moves. Build neither the button nor the switch yourself.
  - **`onStage`** hands over the handle: `pin(element, at)` keeps a speech bubble at a point of the map without
    rendering React, `toScreen`, `toWorld` and `footOf` translate points, `redraw()` draws one frame while `playing` is
    `false`. It hands over `null` when the stage ends or shows another map. `onCamera` tells where the camera is and
    who leads it.
  - **`figures`** stands actors in the map: it returns for each frame the figures with their `foot`, `image` and `frame`.
    A figure is covered by the objects whose lower edge is further down than its feet, with their transparency, and by every layer above the one it stands on. Draw actors this way and not with `drawLive`, which draws
    above the whole map. Which object layers count follows from the layers' roles; name them with `depth` when your maps
    have none, or give a figure a `layer` on a map with several levels. The handle's `depth` tells what was found: with
    `"none"` nothing covers figures, which is worth a hint to the person. It is `null` until it is known, as the layers'
    roles are read after `onStage` is called, so show no hint for `null` and hear of changes with **`onDepth`**. Trees that are tiles in the same layer as the
    ground cannot be told apart from it, so put tree tops in a layer above, or place trees as objects. When nothing
    plays (`playing` is `false`), pass a new function when the figures change. A `figures` that throws is reported and not asked again until you
    pass another one.
  - **`marks`** puts handles on the map: where a step goes, a point on the way, a starting place. `onMark` hears
    `select`, `move`, `drop` and `cancel`. Show a `move`, store a `drop` as one undo step, and put the mark back on
    `cancel`; after the first `move` exactly one of the two last always comes. With `snap: "place"` a mark settles on a
    named place close by (`places` says which kinds) and `to.place` is then worth storing: it follows when the map is
    edited. The person holds Ctrl while dragging, or Alt with the arrow keys, to move freely. Arrows, Shift, Enter and
    Escape do the same without a mouse, and each step is said to screen readers. The right button always moves the map.
    A mark with the id of a figure is also taken by the figure's picture, the one in front first; the mark stays visible
    when a roof hides the figure. A press counts the picture's whole box, its clear corners too, and a drag measures from
    the figure's foot. A figure with opacity 0 is not shown and lets the press through to the one behind it; so does a
    figure in front that has no mark, and with none behind it the press goes to the map.
  - **`state`** shows the map as a scene needs it, for this stage only: a `variant` per dimension (winter), layers to
    `show` or hide, overlay `settings` and the game `moment` overlays see. Nothing of it is stored and nobody else sees
    it. `layers` and `overlays` choose what is read at all, so a stage reads only what its state shows; going back to an
    earlier state shows the same picture without reading again. What the map does not have, such as a deleted layer, is
    said once in the console and left out. `onShown` hears once the newest state is drawn, for a scene that waits for
    its first picture.
- **`core.map/location-field@1`** is a form field for a `LocationRef`. Closed, it names the place and its map with
  "Show on map", "Change" and where the place is used. "Change" opens a dialog with a search list (type, arrows,
  Enter) beside a stage that shows only the places the field accepts.

### A worked example: a guard on patrol

The scene below puts all of it together. A guard walks between two points, covered by the trees and roofs in front
of him; the camera follows him with a game picture of 320 by 180 until the person moves the map; a pause stops time on
the stage; a switch shows the map in winter; and a handle sets where he turns, kept only on `drop`. It writes nothing:
everything it changes is its own state. The example is compiled and tested with the Map module
(`parison-module-map/src/main/web/src/embed/stage/PatrolScene.example.tsx`), and its test checks that this page shows
its code word for word.

<!-- patrol-scene -->
```tsx
import { defineMessages, ProvidedOutlet, useAssetBitmap } from "@parison/module-sdk";
import type { AssetRef } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { useCallback, useRef, useState } from "react";
import type { ReactElement } from "react";
import type { StageFigure, StageFrame, StageMark, StageMarkEvent, StageShot, WorldPoint } from "@parison-api/core.map";

/** The example's words; a real module keeps them with its other messages. */
const patrolMessages = defineMessages(
  {
    en: { stage: "Patrol of {{name}}", turn: "{{name}} turns here", follow: "Follow {{name}}", pause: "Pause", play: "Play", winter: "Winter" },
    de: { stage: "Runde von {{name}}", turn: "{{name}} kehrt hier um", follow: "{{name}} folgen", pause: "Anhalten", play: "Abspielen", winter: "Winter" },
    ja: { stage: "{{name}}の巡回", turn: "{{name}}はここで引き返す", follow: "{{name}}を追う", pause: "一時停止", play: "再生", winter: "冬" },
  },
  { namespace: "acme.guards/patrol" },
);

/** How long the guard takes from one end of his patrol to the other, in milliseconds. */
const LEG_MS = 4000;

/** Properties of {@link PatrolScene}. */
export interface PatrolSceneProps {
  /** The map's document id. */
  readonly map: string;
  /** The guard's name, such as "Bram". */
  readonly name: string;
  /** His picture, one frame of 16 by 32 pixels, or `null` for a dot with his name. */
  readonly sheet: AssetRef | null;
  /** Where he starts, in world pixels. */
  readonly from: WorldPoint;
  /** Where he turns at first, in world pixels. */
  readonly to: WorldPoint;
}

/**
 * Shows a guard walking between two points: covered by what stands in front of him, followed by the camera until the
 * person moves the map, and turning where the person drags the handle. Nothing of it is written to the map.
 *
 * @param props - the scene's properties
 * @returns the scene
 */
export function PatrolScene(props: PatrolSceneProps): ReactElement {
  const { map, name, from } = props;
  const t = patrolMessages.useT();
  const bitmap = useAssetBitmap(props.sheet);
  const [to, setTo] = useState(props.to);
  const [playing, setPlaying] = useState(true);
  const [winter, setWinter] = useState(false);
  // The scene's own clock: it starts with the first frame and stands still while paused, so the guard stands where he was.
  const clock = useRef<{ start: number | null; stopped: number | null }>({ start: null, stopped: null });

  const togglePlaying = (): void => {
    const now = performance.now();
    const { stopped } = clock.current;
    const start = clock.current.start ?? now;
    clock.current = stopped === null ? { start, stopped: now } : { start: start + now - stopped, stopped: null };
    setPlaying(stopped !== null);
  };

  /** Where his feet are at a wall time: there and back again, one leg after the other. */
  const footAt = useCallback(
    (wall: number): WorldPoint => {
      clock.current.start ??= wall;
      const leg = ((clock.current.stopped ?? wall) - clock.current.start) / LEG_MS;
      const along = leg % 2 < 1 ? leg % 1 : 1 - (leg % 1);
      return { x: from.x + (to.x - from.x) * along, y: from.y + (to.y - from.y) * along };
    },
    [from, to],
  );
  const figures = useCallback(
    ({ time }: StageFrame): readonly StageFigure[] => [{ id: "guard", name, foot: footAt(time), image: bitmap, frame: { x: 0, y: 0, width: 16, height: 32 } }],
    [footAt, name, bitmap],
  );
  const shot = useCallback(({ time }: StageFrame): StageShot => ({ center: footAt(time), frame: { width: 320, height: 180 } }), [footAt]);
  const marks: readonly StageMark[] = [{ id: "turn", at: to, label: t("turn", { name }), movable: true, snap: "cell" }];
  const onMark = (event: StageMarkEvent): void => {
    // Only a drop is kept; a move shows on the stage by itself, and a cancel leaves the handle where it was.
    if (event.type === "drop") setTo(event.to.at);
  };

  return (
    <section className="flex flex-col gap-2">
      <div className="flex gap-2">
        <Button variant="secondary" size="sm" onClick={togglePlaying}>
          {playing ? t("pause") : t("play")}
        </Button>
        <Button variant="secondary" size="sm" aria-pressed={winter} onClick={() => setWinter(!winter)}>
          {t("winter")}
        </Button>
      </div>
      <ProvidedOutlet
        slot="core.map/stage@1"
        props={{
          map,
          label: t("stage", { name }),
          interactive: "pan",
          height: 240,
          playing,
          figures,
          shot,
          shotLabel: t("follow", { name }),
          state: { variant: { season: winter ? "winter" : "summer" } },
          marks,
          onMark,
        }}
      />
    </section>
  );
}
```

What to notice:

- `figures` and `shot` read the moment from the frame, so playing, pausing and a redraw all show the same picture. The
  scene keeps its own clock that stands still while paused; the stage's `playing: false` then costs no frames.
- The functions are made with `useCallback` and change only when what they read changes: while nothing plays, a new
  function is how the stage learns that the picture changed.
- The stage owns the camera's way back, its words come from `shotLabel`, and the right button always moves the map,
  also on the handle and on the guard.
- A real module would take the guard's picture from its own data, such as a character's figure, and store the
  turning point on `drop` as one undo step.

## Testing

- **Server:** contribute in a module's integration and test it with the server's module tests; the Map module's own
  tests show a kind, the described endpoint, "used in", a blocked delete, a format using the service and payload
  migration.
- **Browser:** install the Map module and your module in the SDK's fake host. Give the fake host your kinds'
  descriptions with the `extensions` option and the uses of a location with `references`; script a refusal with
  `host.live.rejectNext("in-use")`.
