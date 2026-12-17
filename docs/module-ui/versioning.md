# Versions and compatibility

A module UI is built once and then runs on whatever Parison its users install, possibly a newer one, and an open
browser tab can outlive an upgrade of the server. Parison therefore records what each bundle was built for and
checks it at three points: when the server scans the module, when the shell loads the bundle, and when the shell
mounts a view.

## What a bundle declares

The build writes it into the manifest's `ui` section; you declare nothing by hand.

| Field | Comes from | Meaning |
|---|---|---|
| `sdk` | the installed `@parison/module-sdk` | the SDK the bundle was compiled against |
| `react`, `radix`, `tailwindcss` | the installed packages | the versions the bundle and its styles were built for |
| `documents` | the Java declaration | per document type, the data version its views were written for |

The SDK's version is Parison's version. The Java side's `requiresHost` and the UI's `sdk` must agree; the manifest
writer checks it.

## What the server refuses, and what it warns about

At scan time a module whose UI does not fit is marked failed, with the reason on the module's page:

- the SDK is newer than the server's;
- React is newer than the shell's at minor level, or of another major;
- Radix UI or Tailwind CSS is of another major than the shell's;
- the files do not match the manifest's hashes, a file has an extension outside the served set, a limit is
  exceeded, or a script carries its own React.

A different Tailwind CSS minor is a warning: the module still loads, and its page suggests rebuilding it against
the server's Parison. Utilities can change slightly between minors, and a module's copy of a utility applies only
inside the module, so the effect stays within the module.

## What the shell checks at load

A tab that was opened before the server changed still has the old shell. Before it imports a bundle, the shell
checks the SDK version again, and after the import it checks the probe the preset put into the entry: the bundle
must run on the shell's own React, and its document view contract must be one the shell mounts. A bundle that needs
a newer Parison shows a message saying so instead of the editor.

## The view contract

Each bundle records the version of every contribution point it was written against; for views that is the document
view contract, version 1 today. The contract is what the shell gives a view: the scope it mounts in, the hooks, the
handle. An incompatible change of the contract adds a new version; the shell keeps mounting views of the previous
version through an adapter for at least one minor release, so a module keeps working while its author rebuilds it.

## Data versions

Every read and save of a document carries its data version, the version of the stored shape that the module's Java
side defines and migrates with its fixes.

- **The view and the document agree**: the view is mounted.
- **They do not**: the shell shows the document's data, read only, and offers a reload. This happens when a module
  was upgraded while a tab was open; after the reload the new editor loads.
- **Unsaved changes across an upgrade** are not lost. When a save is refused because the document moved to a new
  data version, the store backs the changes up and turns read-only. After the reload the server migrates the
  backed-up content with the module's fixes and the shell merges it into the current document, as for any other
  backup. Nothing is ever merged across data versions without that migration.

A view never has to handle an older shape of its document: the server migrates documents on read. It must, however,
keep properties it does not know when it parses content, so that an older editor does not drop what a newer one
wrote.

## The shared set

The packages the shell shares with bundles (see [what the build enforces](rules.md)) are part of Parison's public
contract. The list only grows; a removal, or a new major of a shared package, is a major Parison release. The
SDK's and the kit's exports follow the same rule: additions in minor releases, removals and breaking changes only
in major ones.
