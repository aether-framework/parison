# Tile data and the tileset editor

People edit a tileset in the Map module's tileset editor: each tile's class, probability and properties, its
animation and collision shapes, and the tileset's terrain sets. A module that keeps data of its own on tiles, such as an
engine's collision mask, does not write a tileset itself. It declares the data on the server and shows it in the editor
through a panel; the Map module stores every change, makes it one step of the person's undo, saves it and sends it to
everyone who has the tileset open.

Read [Extending the map](maps.md) first; this page builds on its tile data and property contracts.

## What the editor does on its own

Without any code of yours:

- **Classes and properties** are typed. A tile's class is chosen from the project's classes that Tiled allows on tiles
  (`useAs` with `tile`, or no use named), and the class's members become typed fields. Property contracts for tiles
  (`PropertyContract.forTiles`) and tile data kinds of form PROPERTIES add their fields to every tile, each under its
  own heading.
- **Animations** are frames with a tile and a duration, added after the last frame or picked from the sheet, played
  in a preview that starts paused when the person asks for reduced motion.
- **Collision shapes** are Tiled's object group of a tile: rectangles and ellipses drawn over the enlarged tile or
  sized in fields; shapes drawn in Tiled (points, polygons) are kept.
- **Terrain sets** (Tiled's wang sets) of corners, edges or both are marked by clicking or dragging over the sheet, or
  place by place in the panel, and the patterns view lists the combinations that still have no tile.
- **Several tiles at once**: Shift and a click, Ctrl and a click, a drag over the sheet or Shift and the arrows choose
  tiles, and the class, probability and properties are then set for all of them in one step. Your panel is shown for
  one tile only; with several chosen the panel says so.
- **Undo and feedback**: the view has its own undo and redo and takes Ctrl+Z where nothing else has the focus, and
  every removal says what it removed with an Undo beside it. Escape withdraws a drag, Alt takes away, Shift adds.
- **The way in**: the map's tileset dock opens a tileset of its own in the editor, on the tile the person points at.

The TSX file stays Tiled's: a tile that carries nothing is left out, tiles, terrain tiles and frames are written in
Tiled's order, and new collision groups are written as Tiled's collision editor writes them. The module's tests edit
two of Starely's tilesets and compare the files with expected files written by hand in the order of Tiled 1.11.2's
writer (`EditedTilesetsTest`, `edited/cases.json`); Tiled itself does not run in the build. One known difference:
Parison keeps every digit of a probability, where Tiled rounds to six significant digits.

## Declaring data on tiles

Tile data is a payload of your module, declared once in Java. The Glazz2D module's collision mask:

```java
// parison-core-modules/parison-module-glazz2d: de.splatgames.parison.glazz2d.Glazz2dModule and Glazz2dOnMaps
module.payload(MASK, MaskData.CURRENT, new MaskData());

spec.contribute(MapApi.TILE_DATA, TileDataKind.builder("mask")
        .displayName(Glazz2dRoles.text("Collision mask", "Kollisionsmaske", "当たり判定マスク"))
        .payload(Glazz2dModule.MASK)
        .build());
```

The payload is stored on the tile as `{"$payload": "core.glazz2d:mask", "version": 1, "data": {...}}`. The server checks
it with your payload's codec when the tileset is saved, migrates it with your fixes when it is read, and keeps it
untouched while your module is off. Tiled's files never carry payloads; write them beside the TSX file with a
contributed tileset format, as the Glazz2D module's `glazz2d-masks` does.

A kind of form PROPERTIES (`TileDataKind.builder("walk-cost").schema(...)` without a payload) needs no panel: its
fields appear in the editor as typed tile properties.

## Showing and editing the data: `core.map/tileset-panels@1`

A panel is shown below the chosen tile's properties, to everyone who opens the tileset; viewers see it without
changing anything. It names the payload type it edits and the data version it writes:

```ts
// parison-core-modules/parison-module-glazz2d/src/main/web/src/index.ts
contribute("core.map/tileset-panels@1", "mask", {
  title: "mask.title",
  payload: MASK_PAYLOAD,
  version: MASK_VERSION,
  load: async () => (await import("./MaskPanel.tsx")).MaskPanel,
}),
```

The panel receives `TilesetPanelProps`:

| Prop | What it is |
|---|---|
| `tileset` | the tileset's document id, name and tile size |
| `tile` | the chosen tile: id, class, properties as Tiled's text, its size in pixels |
| `payload` | `{ version, data }` of the tile's payload of your type, or `null` |
| `canEdit` | whether the person may change the tileset now |
| `drawTile(context, x, y, width, height)` | draws the tile's pixels; `false` while the image is still loading |
| `setPayload(data, label)` | stores new data, or `null` to remove it, as one labeled undo step; answers `applied`, `unchanged`, `locked` or `readOnly` |
| `changePayload(update, label)` | computes the new data from the payload as it is stored at that moment (`undefined` leaves it, `null` removes it); use it for everything built from the payload, so another person's save since your last render stays |
| `keepDraft({ message, text })` | keeps a typed text that could not be stored in the editor's list of such texts, where it stays until the person copies or dismisses it |

A small panel that shows the mask and fills it:

```tsx
// parison-core-modules/parison-module-map/src/main/web/src/tileset/editor.test.tsx
function MaskPanel(props: TilesetPanelProps): ReactElement {
  const rows = (props.payload?.data as { rows?: string[] } | undefined)?.rows ?? [];
  return (
    <div>
      <p>{`mask of tile ${String(props.tile.id)}: ${rows.join("/") || "none"}`}</p>
      <button type="button" disabled={!props.canEdit} onClick={() => props.setPayload({ kind: "solid", rows: ["#."] }, `Masked tile ${String(props.tile.id)}`)}>
        Mask it
      </button>
    </div>
  );
}
```

What to know:

- **One step per gesture.** Keep a drag's changes in your component's state and call `setPayload` once when it ends,
  as the Glazz2D mask editor does; every call is a step of the person's undo, labeled with your words.
- **Write what your codec reads.** The data is stored in the contribution's `version`. A save the server refuses (your
  codec rejects the data) is held for review in the document's header, so check values before you store them.
- **Every action has a keyboard form.** The mask editor moves a pixel cursor with the arrow keys and switches a pixel
  with Space, beside dragging.
- **Contained.** A panel that throws is replaced by a note and reported against your module; the editor goes on.

## Live editing of tilesets

A tileset is a document saved whole. Changes are saved a moment after the person stops, and every save tells everyone
who has the tileset open to read it again, so they see it within a second or two; announcements close together are
read once. A re-read never overwrites what the person is doing: unsaved edits are merged, a field being typed in keeps
its draft and says when the stored value moved under it, and a drag goes on. Where two people changed the same place
differently, the person saving decides: the tileset keeps the version already saved, theirs waits as a conflict, and
the editor shows it where they work. A probability shows the person's value in its field with "Changed to … meanwhile"
(Enter keeps it, Escape takes the other). Everywhere else the editor shows the person's own, unsaved version while the
conflict waits, so their marks, frames, shapes and pixels stay in sight; what the conflict is in (the tile's field or
collision shape, its whole animation, or, for terrain marks and sets, all terrain sets) is locked until they decide,
and a change of it says so with a button to the conflicts. A dashed frame on the
tile (or around the sheet, for terrain sets), a note under every field at a conflict's place (Enter keeps yours,
Escape takes theirs) and a notice in the panel beside the tile or the terrains say so, with "Keep mine" and "Take …'s", and what keeping theirs brings in or removes.
The document header counts open conflicts and lists every one. Nobody is told afterwards that a choice wrote over their
value. Undo is each person's own and leaves others' changes alone.

A payload your panel writes is part of the tile. When two people change the same payload, the conflict is about the
whole payload; your panel needs nothing for it, since the tile's notice shows it.

While a conflict is open in your payload, your panel's `setPayload` is refused like any other change of what the
conflict locks; the person decides the conflict first. Your panel receives the newest payload on every re-read. Keep a drag or a draft in your own state and apply it over
the payload you are given when it ends, as the Glazz2D mask editor does, rather than over the payload the drag began
with.

## Testing

- **Browser:** render the Map module's `TilesetView` with your module in the fake host's `modules` and check that your
  panel shows and stores its payload (`editor.test.tsx` in the Map module), or render your panel alone with
  `renderContribution(definition, "core.map/tileset-panels@1", "mask", …)` and props of your own
  (`MaskPanel.test.tsx` in the Glazz2D module).
- **Server:** test your payload's codec and fixes with the module tester, and your sidecar format with a tileset that
  carries payloads.
