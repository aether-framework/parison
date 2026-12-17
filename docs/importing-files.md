# Bringing files into a project

A team rarely starts from nothing. Its texts, casts and maps already lie in a repository, as `localization/ui.csv`,
`Sonnenbach/Dialogue/en.yaml` or `levels/harbor.txt`. Parison can bring such a directory layout into a new project:
the directories become folders, every file a module recognizes becomes one of its documents, and files no module
reads can be kept as they are.

This page is for the people who bring files in and for module authors who want their files recognized.

## For the person bringing files in

Start from **New project → Bring in files from a folder** (`/new-project/files`). Choose a folder (the browser packs it
into a ZIP itself) or a ZIP file, or drop one. Nothing is created yet; Parison shows what would happen:

- **Who takes these?** Files several areas can read, such as a CSV with `key`, `name` and `speaker` columns that both
  Translation and the cast can read. Choose one for each, keep the file as it is, or leave it out. The project cannot
  be created while a choice is open.
- **Comes in.** Every file or directory that becomes a document, grouped by the folder it lands in, with the area and
  format that read it. You can switch to another area that also recognizes it, keep it as a plain file, or leave it
  out. A directory a module reads as one document (a table with one YAML file per language) can also be made a
  folder, whose files are then looked at one by one. A file its module cannot read shows the module's message.
- **No area reads these.** Left out unless you tick them. A kept file becomes a file of the project: stored byte for
  byte in its folder, shown in the tree with a preview if it is an image, and it can be downloaded, replaced with a
  new revision, renamed, moved and deleted; every export gives it back unchanged at its place.
- **Folders that appear**, and how many files your system added on its own (`.DS_Store`, `__MACOSX`, `.git` and the
  like), which are always left out.

When everything lies in one folder, as when a folder was zipped, that folder is not repeated in the project; its name
is suggested as the project's name. The project gets the languages its documents work in. A ZIP that is a Parison
export is recognized and offered to the archive import, which restores the project with everything Parison keeps;
the archive import in turn hands a ZIP of other files on to this screen.

### Limits

At most 1 GiB per upload, 10,000 entries, each file as large as the server's file limit allows (64 MiB unless an
administrator changes it in the server settings), and 2 GiB for all files after unpacking. Entry names that
point outside the upload (`..`, an absolute path, a backslash, a colon) refuse the whole upload. Symbolic links are
listed as left out and never read. The project's path limits apply (12 folder levels, 200 characters per path); a
layout beyond them is shown with the reason and cannot be imported.

### API

`POST /api/v1/projects/import-files/preview` and `POST /api/v1/projects/import-files`, both `multipart/form-data` with
the ZIP as `files` and the choices as `choices`, a JSON object from paths to a claim's key
(`<module>:<type>:<format>`), `keep`, `skip`, or `folder` for a recognized directory; the import also takes `name`.
The files are at `/api/v1/projects/{id}/assets`. The OpenAPI description has the details.

## For module authors: recognizing your files

Recognition is part of a format, the same public module API for every module; Translation uses nothing else. A
format that can read files back (`canRead()` and `read`) declares what it recognizes with `recognition()`, of the kind
that fits its `shape()`:

```java
@NotNull
@Override
public ExportShape shape() {
    return ExportShape.file("spawns.txt");
}

@NotNull
@Override
public Optional<FileRecognition> recognition() {
    return Optional.of(FileRecognition.extensions("txt")
            .sniff(head -> head.firstLine().matches("\\S+ \\S+( .*)?")));
}
```

- **One-file formats** recognize single files by extension (`csv`, or a multi-part one such as `cast.json`), compared
  without regard to case. Parison hands the file to `readNew` at the path `shape()` declares, whatever it was called,
  and names the document after the file without the extension.
- **Directory formats** recognize directories with `FileRecognition.directoryOf(path -> ...)`: a directory is yours
  when it holds at least one file and every path below it passes. Directories are tried from the top down; the files
  of a recognized directory are not tried on their own. The document is named after the directory.
- **A sniff** looks at a `FileHead`: the name, the size and at most the first bytes you ask for (4 KB by default,
  64 KB at most), with `text()` and `firstLine()` decoded leniently. Sniff to tell your files from others with the
  same extension: Translation takes a CSV only if its first cell is `key`; the cast only if its header has `name` and
  `speaker`. A file both claim is the person's choice, which is fine: do not try to win, try to be right.
- **Predicates** must be quick and stateless. One that throws counts as "not recognized".
- **Reading decides.** Parison calls `readNew(files, initialContent)`, which calls `read` by default. Override it where
  a new document should take something from the files that `read` keeps from the current content: Translation's
  tables take their languages from the CSV header or the YAML file names instead of refusing an unknown column.
  Return an error naming the file and the problem; the person sees it before anything is created.

The declaration check refuses a recognition on a format that cannot read, and one whose kind does not fit the shape.

### Testing

`ModuleTester` does what the server does:

```java
final ModuleTester tester = ModuleTester.of(MapsModule.class);
final List<ModuleTester.Recognized> claims = tester.recognize("Harbor.txt",
        "s1 villager\n".getBytes(StandardCharsets.UTF_8));
final SpawnMap harbor = tester.importFile(MapsModule.MAP, "Harbor.txt",
        "s1 villager\n".getBytes(StandardCharsets.UTF_8));
```

`recognizeDirectory(files)` and `importDirectory(type, files)` do the same for directory formats, and
`export(type, format, content)` checks that a format writes what its shape declares.
