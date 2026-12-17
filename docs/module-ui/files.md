# Files: images and other files in a module

Everything in a project's tree that is not a document is a **file**: a tileset sheet, a portrait, a sound, an Aseprite
source. Files have revisions; replacing one adds a revision and keeps the earlier ones. A module never fetches a
file's address and never lists folders itself. It keeps a **reference** in its records and asks the SDK for what it
needs, which goes through the shell, so access, caching and the person's view of the tree stay the shell's.

## A reference in your records

```ts
import type { AssetRef } from "@parison/module-sdk";

interface Tileset {
  readonly name: string;
  readonly image: AssetRef | null; // { asset: "<file id>" }, or { asset, revision } to pin one revision
}
```

The shape `{ "asset": "<id>" }` is the one the server reads in your content (`AssetRef` in the module API on the Java
side), so the server lists your document under the file's "used in", refuses to delete a file it still uses, and
warns when a replacement changes the size of an image it shows. A reference points at the file, not at its bytes:
when someone replaces the sheet, every map that uses it shows the new one. Pin a `revision` only where a document must
keep showing one revision whatever happens to the file.

## Reading a file

| Hook | What it returns |
|---|---|
| `useAsset(ref)` | `loading`, `available` with the file (name, folder path, media type, size, width and height, revision) and the revision the reference shows, or `not-available` |
| `useAssetBitmap(ref, { preview })` | the decoded `ImageBitmap`, ready for a canvas, or why there is none |
| `useAssetBitmaps(refs, { preview })` | the bitmaps of many references at once, read in as few requests as possible |
| `useAssetSound(ref)` | the sound's address and length, or why it cannot be heard; see [Sounds](#sounds) |
| `useAssetUses(ref)` | the documents the person sees that use the file, and whether others they cannot see use it |

**`not-available` is one state on purpose.** A file that does not exist, one in a folder the person does not see, and
a reference pinned to a revision the file does not have read the same. A reference never grants access, and it never
tells whether a hidden file exists. Show a placeholder that says the image is not available; never treat it as an
error of your view. A `null` reference reads as `not-available` too, so an empty field needs no branch of its own.

```tsx
const sheet = useAssetBitmap(tileset.image);
useEffect(() => {
  const context = canvas.current?.getContext("2d");
  if (context !== null && context !== undefined && sheet.status === "available") {
    context.drawImage(sheet.bitmap, 0, 0);
  }
}, [sheet]);
if (sheet.status === "not-available") return <p>{t("sheetMissing")}</p>;
```

### Many images

A map draws hundreds of tiles from dozens of sheets. `useAssetBitmaps` reads every reference made in the same render,
and by every other component in the same task, together, up to 500 per request. Each image is decoded once per
revision and page and shared by every component that asks for it. A preview the server has not made yet, or an
original too large for a batch, is read on its own once, which makes it for everyone after.

```tsx
const refs = useMemo(() => tilesets.map((tileset) => tileset.image), [tilesets]);
const sheets = useAssetBitmaps(refs);
// sheets.status is "ready" once every reference has its final state; sheets.get(ref) gives each one's state.
```

The returned object keeps its identity until a state changes, so it can be a dependency of the effect that draws.

### Sounds

The server recognizes WAV, Ogg (Vorbis and Opus) and MP3 by their bytes and measures their length; the name of a file
decides nothing. Such a file has `sound: true` and a `durationMs`. Any other file, also a damaged recording, stays a
file to download. A sound longer than an hour is refused with `sound-too-long`.

`AssetField` and `SoundPlayer` of `@parison/ui` are the ready parts. The field shows the file, opens the picker,
empties itself, and plays the sound in place:

```tsx
<AssetField kind="sound" label={t("music")} value={step.file} onChange={(file) => change({ ...step, file })} />
<SoundPlayer sound={useAssetSound(step.file)} />
```

`useAssetSound` answers with a `Loadable`: `ready` with `url`, `durationMs`, `asset` and `revision`, or `loading`,
`missing` (deleted, or in a folder the person does not see), `unreadable` (not a sound), or `failed` with `retry`.
Never clear a reference because it is `missing` or `failed`: the file may come back. Play the `url` with an `<audio>`
element. It names one revision, so a replaced file has another one. `durationMs` is `null` for a reference pinned to an
earlier revision; the element knows the length once it has read the beginning.

### Outside a component

A module's service reads files with `context.assets`. `bitmap(ref)` and `sound(ref)` answer at once with a `Loadable`,
the same object until something changes, and `subscribe(listener)` tells when to read again.

### Previews

Pass `{ preview: 64 }` for icons and rows, `{ preview: 256 }` for thumbnails and pickers. A preview is a PNG whose
longest side fits the size, or the original where that is no larger, so a 16-pixel tile is never blurred. Enlarge
pixel art with `imageSmoothingEnabled = false` on the canvas, or `image-rendering: pixelated` on an element.

### Memory

The SDK owns every bitmap. It keeps those in use, and those no component uses any more up to a budget of decoded
bytes, closing the oldest first. **Never close a bitmap you were given, and never keep one beyond the component that
asked for it.** When a file gets a new revision, its references follow it and the new image loads; the old one is
closed when the room is needed.

## Picking, uploading, replacing

`useAssetActions()` gives the shell's own picker, upload and replacement. Each shows the shell's dialogs and progress
and tells the person about a refusal, naming the file; your module only receives the outcome.

```tsx
const { pickAsset } = useAssetActions();
const choose = async () => {
  const picked = await pickAsset({ kind: "image", title: t("chooseSheet"), current: tileset.image });
  if (picked !== null) {
    document.change((current) => ({ ...current, image: picked }), { label: t("sheetChosen") });
  }
};
```

| Action | What it does |
|---|---|
| `pickAsset(options)` | The shell's picker: the person's visible files folder by folder, with previews, a search across the project, and "Upload…" into the folder it shows. `kind: "image"` (the default), `"sound"` or `"any"`, `mediaTypes` to narrow it, `title`, the starting `folder`, the `current` choice. Files the field does not take stay visible, dimmed, with the reason. Answers `null` when the person cancels. |
| `uploadAsset(file, { folder, name })` | Uploads one file, such as one dropped on your view, and returns a reference to it. |
| `uploadAssets(files, { folder })` | Uploads several files into one folder, all of them or none. |
| `replaceAsset(ref, file, { warnOnSizeChange })` | Adds a revision with new content. When the image's size changes while documents use it, the shell lists them and offers to take the replacement back; the answer says whether the person did. |

An upload or a replacement the server refuses rejects with an `AssetError` whose `reason` says why (`too-large`,
`image-invalid`, `name-taken`, `forbidden`, …) and whose `file` names the file. The person has been told already;
catch it only to change your own state.

The person's role and folder access apply as everywhere: a viewer can pick but not upload, and the picker shows only
what the person sees.

## Testing

The fake host keeps files in memory, so a view that picks and draws an image is tested without a server:

```tsx
const host = createFakeHost({
  assets: [{ id: "sheet", name: "forest.png", width: 256, height: 128 }],
  pickAsset: { asset: "sheet" },
});
const view = await renderView(tilesetView, { content: { name: "Forest", image: null }, host });
await view.user.click(view.getByRole("button", { name: "Choose image" }));
await waitFor(() => expect(view.content().image).toEqual({ asset: "sheet" }));
expect(host.assets.picks[0]?.options.kind).toBe("image");
```

The fake's bitmaps are stand-ins with the file's width and height, so code that draws them runs unchanged. On
`host.assets` a test adds, replaces and removes files as someone else would, sets their uses, scripts the picker and
refusals (`answerPicks`, `refuseNext`, `answerSizeWarnings`), makes reads fail (`failReads`), and reads what the view
did (`picks`, `uploads`, `batches`, `sizeWarnings`, `closedBitmaps`). `imageFile(name, width, height)` makes a file
the fake reads as an image of that size, for a replacement that changes it. `soundFile(name, durationMs)` does the same
for a sound, and a seeded file with `durationMs` is one.
