# Module UIs: the author's guide

A Parison module can bring its own editor into the browser. The editor is a small React bundle that lives in the
module's jar, next to its Java code. Parison's shell loads it when someone opens a document of the module, mounts it
in the document's pane, and gives it everything it needs through one package: the document's content, saving, undo,
the user's permissions, strings in the user's language, toasts and questions. The editor never fetches its document,
never talks to `/api` and never sees the shell's internals.

This guide is for people who write such an editor. It assumes you know TypeScript and React, and that you have a
module with a Java side (see the module API's documentation for `ParisonModule` and `ModuleSpec`).

## What you work with

| Package | What it gives you |
|---|---|
| `@parison/module-sdk` | `defineModule`, `documentType`, `useDocument`, `defineMessages`, the context hooks (`useEditorContext`, `usePermissions`, `useCurrentUser`, `useLanguage`, `useTheme`), `useToast`, `useConfirm`, `useViewState`, `useWorkingLanguage`, `useProjectWork`, `languageProgress`, `stableId`; your module's own documents from anywhere (`useModuleDocuments`, `useModuleDocument`); slots (`defineSlot`, `contribute`, `useSlot`, `ContributionOutlet`, `useContributionT`); the content history (`useDocumentHistory`, `useHistoryRetention`); files (`useAsset`, `useAssetBitmap`, `useAssetBitmaps`, `useAssetSound`, `useAssetUses`, `useAssetActions`); provided components (`defineProvidedComponent`, `provideComponent`, `ProvidedOutlet`); comments (`useComments`) |
| `@parison/module-sdk/vite` | `parisonModule`, the Vite preset that builds your bundle into the jar and guards it |
| `@parison/module-sdk/testing` | `renderView`, `renderContribution`, `renderOnboarding` and `createFakeHost`, to test a view, a contribution or a module's part of onboarding without a server |
| `@parison/ui` | The shell's components (buttons, fields, dialogs, menus, popovers, tooltips, tabs, glass panes); the state and progress parts (`StateIcon`, `StateLabel`, `StateMarker`, `StateEdge`, `ProgressStack`, `ProgressMini`); `SideChevron` for a chevron that points where its content opens; the `figures` utility and a curated set of Radix primitives |

The SDK and the kit are shared with the shell at run time: your bundle does not contain them, it uses the shell's
copies. So do React and React DOM.

## Reading order

1. [A first module UI](first-module.md): from `defineModule` to a working view, step by step.
2. [Building it into the jar](build.md): the Vite preset and the Maven setup.
3. [The dev loop](dev-loop.md): Fast Refresh inside the shell, or a remount on every build against any server.
4. [Testing views](testing.md): `renderView`, `renderContribution` and the fake host.
5. [What the build enforces](rules.md): shared packages, scoped CSS, forbidden imports.
6. [Versions and compatibility](versioning.md): what your bundle declares, and what Parison checks.
7. [The trust model](trust.md): what installing a module means.
8. [Extension APIs](extension-apis.md): publishing the types of your slots, and contributing to another module's.
9. [States and progress](states.md): the shared states, their icons, colors and words, and the progress bars.
10. [Onboarding](onboarding.md): activities, illustrations and scenes, and the questions, pages and setups a module
    adds to a person's first minutes in a project.
11. [What's new](whats-new.md): release notes in Java, whom each change concerns, screenshots and links, and what
    people and administrators see after an update.
12. [Folder templates](folder-templates.md): the YAML format and its schema, shipping a template in a module, and
    where administrators and people creating a project use templates.
13. [Files](files.md): references to images and other files in your records, decoded bitmaps for a canvas, the
    shell's picker, uploads and replacements, and testing them with the fake host.
14. [Provided components and undo labels](provided-components.md): offering a component for other modules to embed,
    embedding one, and undo steps that say what they undo.
15. [Extending the map](maps.md): object kinds and property schemas, contracts, roles, tile data, checks and
    walkability, the `Maps` service, locations, and the map's overlays, tools, inspector sections, stage and location
    field.
16. [Comments](comments.md): letting people pin comments to your documents' places, showing and writing them with
    `useComments`, comments on maps, the REST API for tools, and testing with the fake host.
17. [Worked example: the Glazz2D module](glazz2d.md): an engine module built on all of it, with roles, pixel
    collision, tile masks, a world export of another module's type, checks and a shader preview.
18. [Tile data and the tileset editor](tilesets.md): what the tileset editor does, declaring data on tiles, and
    showing and editing it in a panel of `core.map/tileset-panels@1`.
19. [Working in the background](background.md): work that goes on whatever page the person is on, with
    `shell/background@1`.
20. [Showing characters](characters.md): the characters' figures, portraits and names in other modules' views, the field
    that picks a character, and what to show for one that is gone, damaged or out of reach.
21. [Graphs](graph.md): a picture of what hangs together, derived from your documents, with the same in words.
22. [The story module](story.md): reading the project's story from your module, its agent tools, and its status,
    example and release notes as worked examples.
23. [Conversations for your game](dialogs.md): the open JSON and screenplay exports of a conversation, and
    the examples it starts from.
24. [The cutscene module](cutscene.md): reading scenes from your module, adding step kinds, exporting scenes in an
    engine's format, and the module's agent tools.
25. [The open format of scenes](cutscene-format.md): what an exported scene contains, its JSON Schemas, and what the
    editor says when an export is refused, flashes or misses something.

## The reference module

The Translation module is written exactly as this guide describes and is the code to read next to it:

- `parison-core-modules/parison-module-translation/pom.xml`: the Maven setup.
- `parison-core-modules/parison-module-translation/src/main/web/`: the web sources, with
  - `src/index.ts`, the entry with `defineModule`;
  - `src/editor/document.ts`, the document type with `parse`, `validate` and `describe`;
  - `src/messages.ts`, the strings in English, German and Japanese;
  - `src/editor/TableEditor.tsx`, the view;
  - `src/editor/TableEditor.test.tsx`, the view's tests with `renderView`;
  - `vite.config.ts`, `vitest.config.ts`, `tsconfig.json` and `eslint.config.js`.

The API reference is the TSDoc of the two packages, in `parison-web/packages/module-sdk/src` and
`parison-web/packages/ui/src`. Every export is documented there as a specification, with examples where the shape
is easy to get wrong; your editor shows it on hover.

The same TSDoc is also generated as a browsable reference. `mvn -B verify` (or `npm run docs` in `parison-web`)
writes it to `parison-web/target/typedoc`; open `parison-web/target/typedoc/index.html`. It covers `@parison/module-sdk`
(`.`, `/testing` and `/vite`), `@parison/ui`, and `/host`, the shell's side of the SDK, which module code never imports.
