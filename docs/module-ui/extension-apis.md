# Extension APIs: sharing types between modules

A module can open **slots**: places in its UI that other modules fill (`defineSlot`, `useSlot`, `ContributionOutlet`).
The modules that fill them are written separately, often by other people, so they need the slot's types: what a
contribution must give, what its components receive. This page is how a host publishes those types and how a
contributor uses them.

The rule behind it is the one that governs every bundle: **nothing crosses module bundles at run time except through
the SDK.** Types do not exist at run time, so they can be shared freely; code cannot. A host therefore publishes a
**types-only npm package**, and a contributor installs it as a development dependency. The package has no run-time
part to import, and the preset refuses an import of it that would need one.

## The host: one file of types

Keep the slot types in one source file, by convention `src/api.ts`. It may hold interfaces, type aliases and one
module augmentation, and nothing else.

```ts
// src/main/web/src/api.ts of the module "acme.tilemap"
import type { ComponentType } from "react";

/** What an object type's component receives. */
export interface ObjectProps {
  readonly objectId: string;
}

/** What a contributor gives the object types slot. */
export interface ObjectType {
  /** The type's name, a key in the contributor's messages. */
  readonly title: string;
  /** Loads the component that edits an object of this type. */
  readonly load: () => Promise<ComponentType<ObjectProps>>;
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    "acme.tilemap/object-types@1": ObjectType;
  }
}
```

The `declare module` block adds the slot to the SDK's `SlotTypes`. From then on `defineSlot`, `contribute` and `useSlot`
check the slot id and the value's type, in the host and, once the package is installed, in every contributor.

Tell the build where the file is:

```ts
// vite.config.ts
export default defineConfig(async () => ({
  plugins: await parisonModule({ id: "acme.tilemap", api: "src/api.ts" }),
}));
```

| Option | Default | Meaning |
|---|---|---|
| `api` | none | The API source file. Without it, no package is written. |
| `apiOutDir` | `../../../target/dist-api` | Where the package goes; emptied before every build, so it must lie outside the sources and the bundle's output directory. |

Every `vite build` (and every start of the development server, and every change to a file beside `api.ts` while it
runs) checks the file and writes the package:

```
target/dist-api/
  index.d.ts      the declarations of src/api.ts
  package.json    @parison-api/acme.tilemap, version of the module's package.json, peer dependency on the SDK
```

The package is named `@parison-api/<module id>`. Its version is the `version` of the module's `package.json`: keep
that in step with the module's own version, and a contributor can say which host it was written against. It has no
`main`; its only export condition is `types`, so an import that needs code fails everywhere, not only in the preset.

### What "types only" means

The build parses `api.ts` and every file it imports by a relative path, and fails on anything that would put code into
the package:

| Allowed | Refused |
|---|---|
| `interface`, `type` | `const`, `let`, `var`, `function`, `class`, `enum` |
| `import type { … }`, `import { type … }` | `import { … }` of a value, `import "./x"` |
| `export type { … }`, `export type * from` | `export { … }` of values, `export * from`, `export default` |
| `declare module "…" { … }` holding the above | |

The message names the file, the line and the statement, then the reason:

```
The extension API of acme.tilemap cannot be published:
- src/api.ts:27 declares a value (const DEFAULT_LIMIT); an extension API package carries types only, because no code
  of one module may run inside another's bundle. Keep the value in the module and describe its type here.
```

The compiler then checks the types with `verbatimModuleSyntax`, so a type that is written as a value import is an
error too. The file must have an import or an export (`export {};` will do); without one, `declare module` would
declare a new module instead of extending the SDK's.

What belongs in the file: the shape of a contribution, the props of the components it loads, small view types such as
a three-field `EntryView` (give contributors the least they need, not your whole document model), and nothing else.
What belongs in the host module instead: defaults, validation, helpers. A contributor never imports those; if it needs
behavior from the host, the host passes it through the slot, for example as a callback in the props.

## The contributor: install, then import types

In this repository a contributor names the package as a development dependency on a `file:` path to the host's
`target/dist-api`, here for Translation:

```json
"devDependencies": {
  "@parison-api/core.translation": "file:../../../../../parison-core-modules/parison-module-translation/target/dist-api"
}
```

npm links the path whether or not the host has been built, so `npm ci` works on a clean checkout and after a
`mvn clean`; the link resolves once the host's web build has written the package, and the reactor builds the host
first when the contributor's POM depends on it. A workspace glob over `target/` would not do: on a clean checkout it
matches nothing, and `npm ci` then refuses the lockfile. A module outside the repository installs the published
package, or a tarball of `npm pack` run in the host's `target/dist-api`:

```
npm install --save-dev @parison-api/acme.tilemap
```

Then contribute, with types from the package:

```ts
// the contributor's src/index.ts
import { contribute, defineModule } from "@parison/module-sdk";
import type { ObjectType } from "@parison-api/acme.tilemap";

const TREE: ObjectType = {
  title: "objectTypes.tree",
  load: async () => (await import("./TreeEditor.tsx")).TreeEditor,
};

export default defineModule({
  id: "acme.forest",
  views: [],
  contributions: [contribute("acme.tilemap/object-types@1", "tree", TREE)],
});
```

Two things make the editor and `tsc` know the slot:

- **The package must be part of the TypeScript program.** An `import type` from it does that. If a file only calls
  `contribute("acme.tilemap/object-types@1", …)` and imports nothing from the package, `tsc` reports the slot id as not
  assignable to `never`, because nothing loaded the augmentation. List the package in `types` of the module's
  `tsconfig.json`, which also covers that case:

  ```json
  {
    "extends": "@parison/module-sdk/tsconfig.module.json",
    "compilerOptions": { "types": ["vite/client", "@parison-api/acme.tilemap"] }
  }
  ```

- **Always `import type`.** A value import of the package cannot work and fails the build (see below).

A contribution of the wrong shape is a compile error where it is written:

```
error TS2322: Type 'number' is not assignable to type 'string'.
```

The slot's major version is the run-time check: the host loads only contributions to the major it declares, so a host
that changes a slot incompatibly opens `@2` and keeps `@1` for a while. Types cannot break a bundle at run time; a
major bump is how an incompatible change announces itself.

### Words a contribution names

A contribution that the host shows in its own chrome, such as a column title in the host's header, names it by a key of
the contributor's strings, so the contribution's value stays plain data:

```ts
// in api.ts
export interface ObjectType {
  /** The type's name, a key in the contributor's messages. */
  readonly title: string;
  readonly load: () => Promise<ComponentType<ObjectProps>>;
}
```

The host translates such keys with `useContributionT()`, which looks a key up in the contributing module's catalogs,
in the interface language, with the rules of `useT`; a key the catalogs do not have comes back as it is. One function
serves every contribution of the slot:

```tsx
const t = useContributionT();
const types = useSlot("acme.tilemap/object-types@1");
return types.map((type) => <MenuItem key={type.key}>{t(type, type.value.title)}</MenuItem>);
```

### Contributed code with a type of its own

Some slots take code whose parts share a type only the contributor knows, such as a column that gathers data once and
hands it to each cell. Type the component with the SDK's `SlotComponent<P>` rather than `ComponentType<P>`:

```ts
// in api.ts
import type { SlotComponent } from "@parison/module-sdk";

export interface PaletteEntry<D> {
  readonly useData: () => D;
  readonly Preview: SlotComponent<{ readonly tile: TileView; readonly data: D }>;
}
export interface ObjectType {
  readonly title: string;
  readonly load: () => Promise<PaletteEntry<unknown>>;
}
```

With `ComponentType`, a contributor's `PaletteEntry<ReadonlyMap<string, Npc>>` would not fit `PaletteEntry<unknown>`,
because a component that needs a map cannot take any value, and every contributor would need a cast. A `SlotComponent`
is compared the way TypeScript compares methods, so it fits; the host keeps the promise that makes this safe by
handing the component exactly what the contributor's own `useData` returned. Translation's `EntryColumnImplementation`
does this for its cells.

## The contributor's own data

A contributed component runs as the contributor: its strings, its preferences and its documents are the contributor's,
even though it is shown in the host's view. It has no document of its own, and it never writes the host's: it keeps
what it knows in its own documents and refers to the host's items by their ids. Two hooks reach them:

| Hook | What it gives |
|---|---|
| `useModuleDocuments(type)` | Every document of one of the module's own types in the project, read only, read again when one changes. |
| `useModuleDocument(type, id)` | One document, read and changed: the same handle a view gets from `useDocument`, with undo, automatic saving, merging and backups. |

Both refuse another module's type; another module's data reaches a contribution only through what the slot passes.
Both find the project themselves: the surrounding view's, else the surrounding place's, else the project the shell has
open, which is where every contribution renders. A tab of the same document shares the store with
`useModuleDocument`, so both show a change at once; closing that tab only saves while the hook still uses the
document, and the last user that unmounts saves and closes it.

A module never decides where its documents live: teams arrange documents of every module in folders of their own,
so two casts may both be called "Sonnenbach" in different folders, and the server may leave out documents in folders
the person may not see. Each document `useModuleDocuments` returns carries a `location`, the folders it sits in for
people (`Chapters › 01 Harbor`, empty at the top), and so does every summary of `useProjectWork`. Show it beside a
name that repeats; never parse it, store it or decide anything by it, since it changes whenever someone renames or
moves a folder.

The shell names a document's place wherever its name repeats among the documents the person sees in the project. A
view does the same with the kit's `useDocumentLabel`, which gives "Sonnenbach (Regions › Sonnenbach)" for a repeated
name, "Sonnenbach (at the top)" at the top and the plain name otherwise, in the interface language; the SDK's
`useDocumentPlaces` gives the place alone for a layout of its own.

```tsx
const casts = useModuleDocuments(CAST);
const label = useDocumentLabel();
return <p>{t("context.inCast", { cast: label(cast) })}</p>; // "In Sonnenbach (Regions › Sonnenbach)"
```

```tsx
// a column of acme.npc in Translation's grid: the title is a key of NPC's strings
export const npcColumn: EntryColumn = {
  title: "column.title",
  width: "narrow",
  load: async () => (await import("./translation/NpcColumn.tsx")).npcColumn,
};

// ./translation/NpcColumn.tsx
export const npcColumn: EntryColumnImplementation<SpeakerIndex> = {
  useData: () => {
    const casts = useModuleDocuments(CAST);
    return useMemo(() => indexBySpeaker(casts.documents), [casts.documents]);
  },
  Cell: NpcCell,
};
```

Changing one of its own documents from inside the host's view, such as adding the line's speaker to a cast from a
popover in a cell:

```tsx
function AddSpeaker({ entry, castId }: { readonly entry: EntryView; readonly castId: string }): ReactElement | null {
  const t = messages.useT();
  const cast = useModuleDocument(CAST, castId);
  if (cast.status !== "ready" || entry.speaker === null) {
    return null;
  }
  return (
    <Button
      disabled={!cast.document.canEdit}
      onClick={() => cast.document.change((current) => addCharacter(current, entry.speaker), { label: t("cast.add") })}
    >
      {t("cast.addSpeaker", { speaker: entry.speaker })}
    </Button>
  );
}
```

`status` is `loading`, `ready` (with `document`, `id` and `name`), `missing` (no document of the type with that id) or
`failed` (it could not be read, with `retry`). The person's role and the document's state apply as in a view:
`document.canEdit` is `false` for a viewer, and a document whose module is turned off in the project can be read, but
its saves are refused and it turns read only (`moduleUnavailable`) with the change kept in the backup.

### Overlays

Menus, popovers, dialogs and tooltips leave the component's subtree. Inside a contribution they are portalled into an
element at the end of the page that carries the contributor's CSS scope, one per contributing module, so they are
styled by the contributor's utilities and not by the host's. The kit's overlays do this by themselves; a Radix portal
a contributor renders itself passes `usePortalContainer()` as its `container`, as everywhere.

Translation's own tests show the host's side of the whole case: `src/main/web/src/editor/TableEditor.test.tsx` and
`src/main/web/src/editor/work/WorkView.test.tsx` render columns and context blocks of fake contributor modules,
including one that fails, and `ExportColumnsTest` adds columns to its CSV export from contributor modules that load
with Translation present and without it.

## What the preset refuses

A module bundle imports the shared specifiers and its own files, and nothing of another module. An import of
`@parison-api/…` that survives type erasure, so a value import, fails the build, and the development server, with:

```
"@parison-api/acme.tilemap" cannot be imported at run time (imported by …/src/index.ts); it is another module's types
package, and nothing of another module is shared between bundles except through @parison/module-sdk. Write
`import type` for its types, and reach the module's behavior through a slot (`useSlot`, `contribute`).
```

The bundle guard checks the finished chunks for the same thing, for what an alias or a plugin slipped past the
resolver. [What the build enforces](rules.md) lists the other checks.

## Consuming the package

Both ways are exercised by the preset's tests, with fixture modules that are not the Translation module (a host that
declares a slot, a contributor that fills it):

- **In the repository**, the package is linked into the contributor's `node_modules`, and `tsc` and `vite build` use it
  from there.
- **From a tarball**, `npm pack` in `target/dist-api` gives a tarball (`parison-api-acme.tilemap-<version>.tgz`) that installs offline; the
  contributor then type-checks, rejects a wrong shape and builds with its own tools.

## Checklist

- `src/api.ts` has interfaces, type aliases and the `declare module` block, and `export {};` or other exports.
- The slot ids in it are `<module id>/<name>@<major>`.
- `parisonModule({ id, api: "src/api.ts" })`, and the package's version follows the module's.
- Contributors list the package in `types`, or import a type from it, and never import it as a value.
- Words the host shows for a contribution are keys of the contributor's strings, translated with `useContributionT`.
- Components whose properties carry a type the contributor chooses are `SlotComponent`s.
