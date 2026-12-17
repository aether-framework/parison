# Project archives

A project can be downloaded as a ZIP archive at any time (`POST /api/v1/projects/{id}/export`) and read back in as a
new project (`POST /api/v1/projects/import`). The archive mirrors the project's folder tree, so it can be unpacked into
a repository and committed: the files your pipeline reads sit where the team put the documents.

This page is for people who run Parison or script its exports, and for module authors who want to know where their
format's files end up.

## What an archive holds

```
project.json                           the project, its modules, its folders and its documents, each list by id
.parison/documents/<id>.json           Parison's own data of each document; this is what an import reads
.parison/folders/<id>.json             who may see and change a restricted folder (owner and administrator exports only)
Sonnenbach/                            a folder of the tree
  Signposts.csv                        a document whose format declares one file: <name>.<extension>
  Dialogue/en.yaml                     a document whose format declares a directory: <name>/
  Dialogue/de.yaml
  logo.png                             a file, byte for byte as it was uploaded or brought in
Chapters/02 The Coast/                 an empty folder, kept as an empty directory entry
```

- **Format per document type.** The export request picks one format per type, keyed `<module>:<type>`; a type
  without a choice gets its first format, and `none` writes only Parison's own data for it.
- **One file or a directory, as the format declares.** A format declares its shape. One that always writes one file
  gives `<name>.<extension>`, with the extension of its declared file; one that writes a directory gives `<name>/` with
  the format's own paths below it, even when a document has only one file there, and an empty directory entry when it
  has none. So a document keeps its path whatever its content becomes. A format that writes other files than it
  declares fails the export with a message that names it; export that type with another format or as `none` until
  the module is fixed. A document exported as `none` has no files, only its data under `.parison/`.
- **Files come back unchanged.** A project's files (everything in its tree that is not a document) lie in their folder
  under their own name, at the revision they show; `project.json` lists them under `keptFiles`, and an import stores
  them again.
- **Names are escaped for every system.** Folder and document names stay as people typed them in Parison. In the
  archive, `< > : " | ? *` and control characters become `_`, trailing dots and spaces are dropped, and the names
  Windows reserves (`CON`, `PRN`, `AUX`, `NUL`, `COM1`–`COM9`, `LPT1`–`LPT9`, also with an extension) get a trailing
  `_`. So `Fragen?` is written as `Fragen_`, and `CON` as `CON_`.
- **Clashes get a number.** Two entries of one folder that would end up with the same path, compared without regard
  to letter case so that Windows and macOS cannot merge them, are kept apart: the entry created first keeps the plain
  path, the next gets ` (2)`, then ` (3)`, before the extension. This happens when escaping makes two names equal
  (`A?` and `A_`), and in an owner's export when two people named entries the same while one of them could not see
  the other's. At the top of the archive, `project.json` and `.parison` are Parison's own: an entry of that name is
  numbered the same way. `project.json` records the real path of every folder and file.
- **Only what the exporting person sees.** Folders hidden from the person, and the documents in them, are not in the
  archive at all, and nothing about them shows: no entry in `project.json`, no number added to a path. Access rules
  are written only when an owner or administrator exports, since only they may read them; teams are written by name
  and people by username.
- **The same project gives the same bytes.** Entries have a fixed time and order, `project.json` has no timestamp,
  and its lists are ordered by id, which is creation order. Renaming or moving a document changes its own files and
  its own lines in `project.json`, and nothing else; renaming or moving a folder also changes the paths below it.
  Parison's data under `.parison/` is keyed by id, so a rename or a move never touches it.
- **Path limits.** While a project keeps its limits (12 folder levels, 200 characters per exported path), everything
  in it keeps them, and an export is refused with the list of what does not, should anything break them. A project
  that lifted its limits exports regardless, and its archive says so.

## Importing

An import creates a new project owned by the importer. It reads only `project.json` and `.parison/`; the format files
are for your own tools.

- Every module the archive needs must be installed. Documents are migrated to their module's current data version and
  checked by the module. Any problem aborts the whole import, so no half-imported project remains.
- **Folders come back** with their names, and every document lands in its folder. Names that clash in a folder, as an
  archive put together by hand may hold, get ` (2)`, ` (3)`; the import's `notes` say which.
- **Ids are kept where that is safe**: an id this server does not know yet, as when an archive is restored on another
  server, is kept, so links and the `.parison/` file names stay the same. An id the server knows, as when the same
  archive is imported twice, is replaced by a new one.
- **Access comes back where it can.** A restricted folder stays restricted. Of the teams and people it admits, those
  with a role in the new project are kept; the others are left out, and the import's `notes` name them. Until someone
  names them again, only those still named and the project's owners and administrators have the restricted access, so
  an import never opens a folder to more people than the archive allowed. A fresh project has only its importer, so
  in practice you give the team its roles after the import and set the folder's access again.
- **Path limits.** If the exported project had lifted its limits, the new one lifts them too (recorded in the security
  log). Otherwise an archive with anything nested too deep or with too long a path is refused with the list.
- **Older archives.** An archive of format version 1, written before folders, is upgraded on import: each document
  lands in a folder named after its module, and in a subfolder named after its type where the module has several
  types, which is how the project tree showed them then.

## For module authors: where your files land

A format returns a `FileSet` with paths relative to a place Parison chooses. In an archive that place is the
document's folder:

- If your format declares `ExportShape.file("translations.csv")` in `shape()`, its one file becomes
  `<folders>/<document name>.<extension>`: Parison keeps the extension of the declared file name and replaces the rest
  with the document's name. `Signposts` gives `Sonnenbach/Signposts.csv`. Every export checks that the format wrote
  exactly that one file.
- Otherwise, by default `ExportShape.directory()`, its files land below `<folders>/<document name>/` exactly as you
  named them, however many there are. A format with one file per language is a directory: `Dialogue/en.yaml` for a
  document in English alone, `Dialogue/en.yaml` and `Dialogue/de.yaml` once German is added, and the path of the
  English file never changes.

`ModuleTester.export(type, format, content)` writes a document and fails if the files do not match the shape, as an
export would. Your format never sees the folder, the escaped name or the number added to a clash, and it needs
nothing from them; documents are always addressed by id. To let people bring existing files into a project as your
documents, see [Bringing files into a project](importing-files.md).
