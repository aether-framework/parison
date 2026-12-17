# A first module UI

This walks through a small editor for a module `acme.notes` whose documents of type `note` hold a title and a body.
The Java side declares the module and the document type; the UI below edits that document type. Each step names the
place in the Translation module where the same thing is done at full size.

## 1. The web project

The UI's sources live in `src/main/web` of the module's Maven project:

```
acme-notes/
  pom.xml
  src/main/java/…              the module's Java side
  src/main/web/
    package.json
    vite.config.ts
    tsconfig.json
    src/
      index.ts                 the entry: defineModule
      document.ts              the document type
      messages.ts              the strings
      NoteEditor.tsx           the view
      NoteEditor.test.tsx      its tests
      module.css               the module's styles, if it needs Tailwind or CSS of its own
```

`package.json` depends on `@parison/module-sdk` and `@parison/ui`, and lists React, Vite, `@vitejs/plugin-react`,
Tailwind and its Vite plugin as development dependencies, in the versions the SDK names as peers. Inside this
repository, a module is a member of the npm workspace at the root (see `package.json` there) and gets the packages
from it. `tsconfig.json` extends the SDK's settings:

```json
{
  "extends": "@parison/module-sdk/tsconfig.module.json",
  "include": ["src", "vite.config.ts"]
}
```

## 2. The document type

A document type names a type the Java side declares, by the module's id and the type's name, and says how the
browser reads, checks and describes its content. It lives in a file of its own that imports neither React nor the
kit, so the entry and tests under plain Node can load it.

```ts
// src/document.ts
import { documentType } from "@parison/module-sdk";

/** A note as it is stored. */
export interface Note {
  readonly title: string;
  readonly body: string;
}

/** The note document type, with its rules. */
export const NOTE = documentType<Note>("acme.notes", "note", {
  // Narrow the server's JSON. Keep properties you do not know: a newer module's data must survive an older editor.
  parse: (content) => {
    const value = content as Partial<Note> & Record<string, unknown>;
    return { ...value, title: String(value.title ?? ""), body: String(value.body ?? "") };
  },
  // The module's own rules, checked after Parison merged your changes with someone else's.
  validate: (note) => (note.title.trim() === "" ? [{ path: ["title"], message: "A note needs a title." }] : []),
});
```

All three options are optional and must be pure functions. `parse` runs on every content that comes from the
server. `validate` runs after every merge: problems hold the document in review instead of saving content the
server would refuse. `describe` names a place, such as `menu.start · German`, wherever a conflict or a notice names
it; without it the place is named by its path. The Translation module's
`src/editor/document.ts` shows all three, with the messages in the reader's language.

## 3. The strings

Every text a user sees comes from the module's catalogs. English is required; every other language the module
lists must have every key, which the compiler checks. A language the module does not list falls back to English.

```ts
// src/messages.ts
import { defineMessages } from "@parison/module-sdk";

export const messages = defineMessages({
  en: {
    title: "Title",
    body: "Text",
    words_one: "{{count}} word",
    words_other: "{{count}} words",
    renameTitle: "Rename the note",
  },
  de: {
    title: "Titel",
    body: "Text",
    words_one: "{{count}} Wort",
    words_other: "{{count}} Wörter",
    renameTitle: "Notiz umbenennen",
  },
  ja: {
    title: "タイトル",
    body: "本文",
    words_one: "{{count}} 語",
    words_other: "{{count}} 語",
    renameTitle: "ノートの名前を変更",
  },
});
```

Placeholders are written `{{name}}`. Keys ending in `_one`, `_other` and the other CLDR suffixes are plural forms
chosen by `count`; Japanese needs only `_other`, but keeps the shape of the English catalog. In a component,
`messages.useT()` returns the translate function in the user's language; outside React,
`messages.translate(key, values, language)` does the same for a given language. Parison's own modules ship English,
German and Japanese.

## 4. The view

A view is a React component without properties. The shell mounts it in the document's pane, below its own header,
inside an error boundary, and the view fills the pane and scrolls itself.

```tsx
// src/NoteEditor.tsx
import { useDocument, useViewState } from "@parison/module-sdk";
import { Input, Label, Textarea } from "@parison/ui";
import { useId, type ReactElement } from "react";

import { NOTE } from "./document.ts";
import { messages } from "./messages.ts";

/** The editor of a note: its title and its text. */
export function NoteEditor(): ReactElement {
  const document = useDocument(NOTE);
  const t = messages.useT();
  const [wrap, setWrap] = useViewState("wrap", true);
  const titleId = useId();
  const bodyId = useId();
  const words = document.content.body.split(/\s+/).filter(Boolean).length;
  return (
    <div className="flex min-h-0 flex-1 flex-col gap-3 overflow-auto p-4">
      <Label htmlFor={titleId}>{t("title")}</Label>
      <Input
        id={titleId}
        value={document.content.title}
        readOnly={!document.canEdit}
        onChange={(event) => {
          const title = event.target.value;
          document.change((note) => ({ ...note, title }), { label: t("renameTitle"), coalesce: "title" });
        }}
      />
      <Label htmlFor={bodyId}>{t("body")}</Label>
      <Textarea
        id={bodyId}
        value={document.content.body}
        readOnly={!document.canEdit}
        wrap={wrap ? "soft" : "off"}
        onChange={(event) => {
          const body = event.target.value;
          document.change((note) => ({ ...note, body }), { coalesce: "body" });
        }}
      />
      <p className="figures text-xs text-muted-foreground">{t("words", { count: words })}</p>
    </div>
  );
}
```

What happens around it:

- **`useDocument(NOTE)`** returns the document's handle: `content`, `canEdit`, `dirty`, `saveState`, `conflicts`,
  `change`, `flush`, `revert` and `history`. The content belongs to a store the shell owns and every view of the document
  shares, so unmounting the view loses nothing.
- **`change(update, options)`** applies an update to the current content and records one undo entry. Return a new
  object; never modify the content. `label` names the entry in the undo history; `coalesce` joins the keystrokes
  of one field into one entry while the user types.
- **Saving is automatic.** The store saves after a short pause, when the view unmounts and when the page is
  hidden. When someone else saved in the meantime, it merges per property, and arrays element by element by their
  `id` (a string or a number), else as one value; two people adding to a set both keep theirs. All of that is saved
  without a word. Where both changed the same place differently, the person saving decides: the content keeps what
  is saved, and theirs waits in `document.conflicts`, each a `DocumentConflict` with `mine`, `theirs`, who saved it,
  the place's name, and `keepMine()` and `takeTheirs()`. Everything else is saved as usual, and nobody is told
  afterwards. Changes held back (the document in review, read-only, signed out, or saves failing) meet newer saves
  the same way. Show a conflict where the person works on its place; `conflictsAt(document.conflicts, path)` finds
  those of a place. A conflict locks the element it is in until the person decides it: the smallest thing with a key
  of its own around the place (the string, the tile, the shape), or the whole array where the way to the place passes
  through one matched by position. A `change`, undo or redo that would leave a locked element different is refused
  whole: `change` returns `"locked"` (otherwise `"applied"`, `"unchanged"` or `"readOnly"`), and the shell says why.
  Changes elsewhere go on. `change` hands your update the content, which holds the other person's value at a
  conflict: build what you write from it, not from `document.held`, or a list you write back carries the held value
  into the locked element and is refused. Only `keepMine()` and `takeTheirs()` end a conflict. `document.held` is the
  content with the person's values at every open conflict: show it where their work would otherwise vanish while they
  decide, with a mark that it is unsaved, and let a field at exactly a conflict's place change the held value with
  `setMine()`. When the other person removed what the place was in, the conflict is about the removed thing (`theirs`
  is `undefined`): "Keep mine" brings it back. A view that keeps a draft of its own (a field being typed in, a text an input method
  composes) and finds the value moved under it calls `document.hold(path, draft)` instead of `change`: the draft
  becomes a conflict like any other, and nothing the person never saw is written over. The shell's header counts them and lists every one with both choices, so a conflict your view
  does not show is still decided, and leaving the page or closing the document with one open warns as for unsaved
  changes. Name the key of other arrays, or merge them by position or whole, with the document type's `matchArray`
  option, say with `isOneValue` which objects only make sense as a whole, such as a point with an x and a y, name places for people with `describe`, and say what a choice does to a place that is one value as a
  whole with `describeChange`.
- **The shell's header** shows the save state and offers Save now and Revert; Ctrl/⌘+S saves, and Ctrl/⌘+Z and
  Ctrl/⌘+Y (or Shift+Ctrl/⌘+Z) undo and redo while the focus is not in a text field. A view that edits text in
  cells and wants its own undo keys calls `document.history.undo()` and `redo()` and calls `preventDefault()` on
  the key event; the shell then leaves it alone.
- **`canEdit`** is `false` for a viewer, while another tab owns the document, and whenever the store refuses
  changes. `change` does nothing then; show the content read-only.
- **`useViewState(key, initial)`** keeps state such as a filter, a scroll position or a toggle per document and
  view while the browser tab lives, so it survives switching to another document and back.

More hooks: `useEditorContext()` names the project and the document, `usePermissions()` gives the role,
`useCurrentUser()` the signed-in user, `useLanguage()` and `useTheme()` the interface language and theme.
`useToast()` shows a toast, and `useConfirm()` asks a yes-or-no question in the shell's dialog and resolves with the
answer. `stableId()` makes a UUIDv7 for new list elements, which the merge matches by their `id`.

## 5. The entry

The entry is the only default export of the bundle. It names the module, its strings and its views; each view's
code is loaded when a document of its type is first opened.

```ts
// src/index.ts
import { defineModule, type DocumentViewDefinition } from "@parison/module-sdk";

import { NOTE, type Note } from "./document.ts";
import { messages } from "./messages.ts";

/** The note editor as a view definition, exported so that tests can render it. */
export const noteEditor: DocumentViewDefinition<Note> = {
  id: "note-editor",
  documentType: NOTE,
  load: async () => (await import("./NoteEditor.tsx")).NoteEditor,
};

export default defineModule({
  id: "acme.notes",
  messages,
  views: [noteEditor as DocumentViewDefinition<unknown>],
});
```

`defineModule` checks the definition and reports every problem at once: a module id such as `acme.notes`, view ids
of lowercase letters, digits and hyphens, and document types that belong to the module. The module id must equal
the id the Java side declares.

## 6. The kit and styling

Build the view from `@parison/ui` wherever it has the part: `Button`, `IconButton` (its label is required),
`Input`, `Textarea`, `Label`, `Select`, `Checkbox`, `Combobox`, `Dialog`, `ConfirmDialog`, `DropdownMenu`,
`ContextMenu`, `Popover`, `Tooltip`, `Tabs`, `PrismPane`, `Loading`, `ErrorMessage`, and the class constants for
glass panes and menus. They follow the user's theme, language and contrast settings and look like the rest of
Parison. Radix primitives the kit does not wrap are available as `primitives`. Overlays such as menus and dialogs
open inside the module's own overlay container, which the shell provides; there is nothing to set up.

Style with Tailwind's utilities and Parison's theme colors (`bg-primary`, `text-muted-foreground`,
`border-border`, `bg-glass-hover` and the rest of the shell's palette). Set counts, row numbers and other figures
that should line up with the kit's `figures` utility. Icons come from `lucide-react`, which each module bundles.

A stylesheet of the module's own, `src/module.css`, starts with `@import "tailwindcss";`; the preset turns that into
the utilities your sources use, compiled against the shell's theme, without Tailwind's base styles or variables.
Any class name of your own carries the prefix `pm-<module id with dots as -->-`, for `acme.notes` that is
`pm-acme--notes-`. Import the stylesheet from the entry or a view. [What the build enforces](rules.md) explains why
the rules are what they are.

## Next

[Build the module into its jar](build.md), then [set up the dev loop](dev-loop.md).
