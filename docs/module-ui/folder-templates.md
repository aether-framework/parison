# Folder templates

A new project can start with folders instead of an empty tree: a folder per chapter, per region, or the layout a
team already keeps in its repository. Such a start is a **folder template**, a small YAML file. Templates come from
three places, and all three use the same format:

| Source | Who | Where |
|---|---|---|
| Uploaded | Server administrators | Server → Templates |
| Shipped | Module authors | A file in the module's jar, declared in `define` |
| Own file | Whoever creates a project | The folder step of creating a project, for that project only |

Templates hold folders only, never documents: a document's content belongs to its module and its data version, so a
template stays valid whatever modules a server runs. A folder may *name* modules whose documents usually go there;
creating a project from the template then preselects the installed ones.

## The format

```yaml
# yaml-language-server: $schema=https://parison.example.com/api/v1/schemas/folder-template.schema.json
format: 1
name: By region
description: A folder per region of the world, and one for what every region shares
translations:
  de:
    name: Nach Regionen
    description: Ein Ordner pro Region der Welt und einer für das, was alle Regionen teilen
  ja:
    name: 地域ごと
folders:
  - name: Regions
    translations: { de: Regionen, ja: 地域 }
    folders:
      - name: Harbor
        translations: { de: Hafen, ja: 港 }
        modules: [acme.cartography, core.translation]
      - name: Forest
        translations: { de: Wald, ja: 森 }
  - name: Shared
    translations: { de: Gemeinsam, ja: 共有 }
```

| Field | Required | Rules |
|---|---|---|
| `format` | no | `1`; leave it out and the file is read as format 1 |
| `name` | yes | not blank, at most 64 characters, one line |
| `description` | no | not blank, at most 200 characters, one line |
| `translations` | no | by BCP 47 language tag (`de`, `ja`, `pt-BR`): `name` and/or `description`; a translated description needs a `description` to translate |
| `folders` | yes | at least one folder |

A folder has:

| Field | Required | Rules |
|---|---|---|
| `name` | yes | the name rules of folders in a project: 1 to 100 characters, no `/` or `\`, no control characters, not only dots, no white space at either end |
| `translations` | no | the name by language tag, by the same rules |
| `modules` | no | at most 16 module ids, each once |
| `folders` | no | the folders inside it |

And for the whole template:

- Two folders in one place never share a name, ignoring upper and lower case, in the names as written or in any
  language of the template.
- At most 200 folders, at most 12 levels deep, and every folder's exported path at most 200 characters, the limits a
  new project starts with, so an export still unpacks on Windows.
- The file is UTF-8, at most 65,536 bytes. Anchors and aliases (`&`, `*`) are refused, and so is every field not
  listed here: a misspelled `folder:` is reported, never ignored.

Names are YAML text. A plain `2024` is a number in YAML, so write `name: "2024"`; the problem says so.

When a project starts from a template, Parison creates the folders from the top down in the language of the person
creating the project (`de-AT` finds `de`, and a language without a translation gets the names as written), with the
same rules as folders made by hand. A template starts a project; it is not merged into one that already holds
folders or documents.

## Checking while you write

The schema is published, without signing in, at `/api/v1/schemas/folder-template.schema.json` on every Parison
server (draft 2020-12, `$id` `urn:parison:schema:folder-template:1`). Put the comment line of the example at the top
of the file, with your server's address, and VS Code with the YAML extension, or IntelliJ IDEA, checks the file and
completes the fields as you type. Server → Templates shows the exact line for your server, ready to copy.

The schema checks the shape; Parison checks three things a schema cannot: names unique per place ignoring case in
every language, language tags as BCP 47 rather than by their shape, and the length of exported paths.

## Problems, and reading again

Every place that reads a template reports *every* problem at once, each with its line and column, the line itself
with a mark under the column, and a sentence in the reader's language that says what to write instead:

```
Line 4, column 11: "harbor" is already used here, by the folder on line 3.
      - name: harbor
              ^
```

Fix the file in your editor and choose **Read again**: Parison reads the same file anew, so nobody picks it out of a
folder twice. (Chromium-based browsers read the file from disk; others read it again where they can and otherwise
open the chooser on it.)

The API returns problems as `FolderTemplateProblem`: `line`, `column`, `path` (a JSON Pointer such as
`/folders/1/name`), a stable `kind` (`name-taken`, `wrong-type`, `unknown-field`, …) with its `arguments`, an English
`message` and the `excerpt`.

## For administrators: Server → Templates

- **Upload template** reads a YAML file. A file with problems is not stored; its problems stay on the page until you
  read it again or choose another file. A stored template is offered at once.
- **Replace** corrects an uploaded template with another file; whether it is offered stays as it was.
- **Stop offering** / **Offer** works for uploaded templates and for those modules ship. A shipped template keeps its
  switch when its module is updated or installed again.
- **Delete** removes an uploaded template. Shipped ones cannot be deleted, only turned off.
- A shipped template with problems is listed with its problems and never offered; the module itself loads, and the
  problem is also among the module's warnings on Server → Modules.

Projects that started from a template keep their folders whatever later happens to it.

## For module authors: shipping a template

Put the file into the jar at `META-INF/parison/folder-templates/<name>.yaml`, usually
`src/main/resources/META-INF/parison/folder-templates/by-region.yaml`, and declare it in `define`:

```java
module.folderTemplate("by-region");
```

The name is the file's name: lower-case letters, digits and single inner hyphens, starting with a letter, each name
once, at most 16 per module. People see the `name` the file gives, in their language.

Name your own module in the folders where its documents go, and other modules where it helps; ids of modules a server
does not have are simply not preselected.

The server reads the file when it loads the module. A template with problems is left out, and each problem is named
among the module's warnings with its line and column. Check the files in your module's tests, where a problem fails
the build instead:

```java
final Map<String, FolderTemplate> templates = ModuleTester.of(TilemapModule.class).folderTemplates();
```

`FolderTemplate.read(String)` reads a text the same way and returns a `FolderTemplateCheck` with the template or
every `TemplateProblem`; `FolderTemplate.schema()` returns the schema. The example map module in
`parison-examples` ships `by-region.yaml` and tests it in `FolderTemplateExamplesTest`.

## The person's own file

Creating a project asks which folders it starts with whenever the server offers a template: **Start empty** is
chosen, each offered template shows its first folders, and **Your own template file** reads a file. The file is
checked as soon as it is read; its problems keep the step until a fixed file is read. The file is used for that
project only and is not stored on the server. When the server offers no template, the name step has **Start from a
template file** instead.
