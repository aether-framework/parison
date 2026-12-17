# Provided components and undo labels

Two patterns for modules other modules build on: a component one module offers for others to embed, and undo steps
that say what they undo.

## Provided components

Some modules are hosts for others. A map module offers a **stage** another module embeds to show a scene on the map,
and a **location field** a character module puts in its form to pick a spot. These are *provided components*: one
module fills a slot of its own with exactly one component, and other modules render it.

It is built on slots (see [Extension APIs](extension-apis.md)), with a slot that only its owner may fill and that
takes one contribution. The SDK names the pattern so you do not have to assemble it from `defineSlot`'s options.

### The owner

Declare the component's properties in your types-only `api.ts`, wrapped in `ProvidedComponent`:

```ts
// core.map: src/api.ts
import type { ProvidedComponent } from "@parison/module-sdk";

export interface LocationFieldProps {
  readonly value: LocationRef | null;
  readonly onChange: (value: LocationRef | null) => void;
  readonly label: string;
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    "core.map/location-field@1": ProvidedComponent<LocationFieldProps>;
  }
}
```

Declare the slot and fill it in your module:

```ts
import { defineModule, defineProvidedComponent, provideComponent } from "@parison/module-sdk";

export default defineModule({
  id: "core.map",
  slots: [defineProvidedComponent("core.map/location-field@1")],
  contributions: [
    provideComponent("core.map/location-field@1", async () => (await import("./embed/LocationField.tsx")).LocationField),
  ],
  views: [/* … */],
});
```

`defineProvidedComponent` declares the slot as internal with one contribution, so another module's attempt to fill it
is refused with a reason on the Modules page. Keep the component behind the dynamic import: its code loads only when
someone embeds it.

### The embedder

```tsx
import { ProvidedOutlet } from "@parison/module-sdk";

function SpotField({ value, onChange }: SpotFieldProps) {
  return (
    <ProvidedOutlet
      slot="core.map/location-field@1"
      props={{ value, onChange, label: t("spot") }}
      absent={<p>{t("needsMap")}</p>}
      fallback={t("mapUnavailable")}
    />
  );
}
```

`props` is checked against the type the owner declared. `absent` is shown while the owner is not present in the
project (not installed, not loaded, or turned off); `loading` while its component loads; `fallback` when it fails. To
decide before rendering, `useModule("core.map")` tells whether the owner is there.

### Whose code runs where

- **The component is the owner's.** It runs in the owner's scope: it reads the owner's documents with the owner's
  hooks, uses the owner's strings and styles, and fails inside its own boundary, showing `fallback`. The embedder
  never touches the owner's documents; it only passes properties.
- **Callbacks stay the embedder's.** Every function among the properties, such as `onChange` or a painter that draws
  the embedder's actors, is wrapped: an error it throws is reported against the embedding module, and the call
  returns `undefined`, instead of tripping the owner's boundary and switching the owner's component off. The wrapper
  keeps its identity while the function does, so memoized callbacks stay memoized.

### When someone else deletes what the person types in

A colleague can delete an entry while a person types in it. The entry must then stay on the page with the text and ask
"Keep it with my text" or "Leave it deleted". Who does this depends on who draws the fields, not on who stores them:

- **A component that gets its list as a value** uses `useKeptItems(items, { restore })` and draws each row with
  `KeptEntryItem` from `@parison/ui`. It needs no document path: `restore` puts the entry back through the same
  `onChange` as every other edit, so each embedder gets the question without doing anything for it. While the question
  is open, changes of the row go to `row.change`.
- **An editor that knows the place in its own document** uses `useKeptEntries(handle, list)`, or `KeptEntries` for a
  whole list.
- **An entry that contains an embedded component** goes through the same hooks: put the `ProvidedOutlet` inside the
  row, and typing in it keeps the entry.

The World module's condition field (`core.world/condition-field@1`) is the example: cutscenes, dialogs and schedules
embed it, and a test someone else deletes stays in each of them. What the embedder does is hand over the value of its
document, store what `onChange` gives it, and give each condition a field of its own:

```tsx
<ProvidedOutlet
  key={scene.id}
  slot="core.world/condition-field@1"
  props={{ value: scene.when, onChange: storeWhen, place: `when:${scene.id}` }}
/>
```

`place` is optional. With it, a test that waits for an answer is still there when the person comes back from another
tab. Where places belong to things that can go, let `useDraftPlaces` drop those of the ones that are gone.

### Testing

Add the owner's module to the fake host, and render the embedder's view:

```tsx
const host = createFakeHost({ modules: [mapModule] });
const view = await renderView(npcView, { content, host, module: npcModule });
await view.user.click(await view.findByRole("button", { name: "Pick the bakery door" }));
```

To test the embedder alone, give the fake host a small owner module that provides a stand-in component through the
same slot.

## Undo labels

Every change a view makes can carry a label: `document.change(update, { label: t("strokePainted") })`. The document's
history exposes the label of the step an undo or a redo would act on, as `history.undoLabel` and `history.redoLabel`
(`null` when there is none, or the change had no label). When the person presses Ctrl/⌘+Z, the shell says what was
undone to assistive technology ("Undone: Paint stroke"), and the same for a redo.

Label every change a person would want to recognize: a stroke, a moved object, a renamed key. Keep labels short and
in your module's own words, translated like every other string. A run of typing joined into one step (`coalesce`)
takes the label of its last change.

A view that keeps its own history, such as the strokes of a live canvas, registers it with `useHistorySource` and gives
it the same two optional properties, `undoLabel` and `redoLabel`, so the shell says what its steps undo as well:

```tsx
useHistorySource({
  canUndo: strokes.canUndo,
  canRedo: strokes.canRedo,
  undoLabel: strokes.canUndo ? t("strokePainted") : null,
  redoLabel: strokes.canRedo ? t("strokePainted") : null,
  undo: strokes.undo,
  redo: strokes.redo,
});
```
