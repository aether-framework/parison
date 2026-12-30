# Changelog

All notable changes to Parison are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and Parison adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.1] - 2026-12-30

### 🔒 Security

- Aether Datafixers 1.0.0-rc.2, which fixes the security advisories
  [GHSA-gx87-5wwq-25c4](https://github.com/aether-framework/aether-datafixers/security/advisories/GHSA-gx87-5wwq-25c4) and
  [GHSA-hr4x-mqh2-ggcv](https://github.com/aether-framework/aether-datafixers/security/advisories/GHSA-hr4x-mqh2-ggcv):
  data whose lists and maps occur in many places or are nested very deeply could exhaust the memory or the stack of
  the server. Everyone running 0.1.0 should update. Stored documents load exactly as before.

### ✨ Added

- A Docker image, `ghcr.io/aether-framework/parison`, for amd64 and arm64 with every module, and a `compose.yaml` that
  runs it with PostgreSQL ([docs/docker.md](https://github.com/aether-framework/parison/blob/main/docs/docker.md)).
  The file names Compose format 2.4, so Portainer and older versions of Compose load it as well.

### 🔄 Changed

- Spring Boot 4.2.1, springdoc 3.3.0, SnakeYAML Engine 3.2 and the MCP SDK 2.2.1.

### 🐛 Fixed

- A recovery command on the host no longer removes the temporary files of a server running beside it.
- Stored files and previews are replaced in one step on Windows as well.

## [0.1.0] - 2026-12-18

The first public release.

### ✨ Added

🖥️ **Server and installation**

- One executable jar that serves the browser application, the REST API and the MCP endpoint; Java 25.
- Built-in H2 database for a start without any service; PostgreSQL for production. The schema is created and updated
  at start-up.
- One-time setup of the first administrator in the browser, and recovery commands on the host
  (`admin reset-link`, `admin enable-local-login`, `admin grant-admin`).
- Modules as jars in a `modules` directory, loaded at start-up; failed modules are listed with their reason.
- OpenAPI description of the whole REST API and a Swagger UI.
- `/.well-known/security.txt`, a security log of sign-ins, account changes, access and settings, and a Legal
  information page with the licenses of every shipped component and module.
- The interface in English, German and Japanese; Japanese is machine-translated and marked so in the language menu.

🔐 **Accounts and access**

- Accounts by invitation only, with invitation and reset links that are copied or emailed.
- Passkeys, authenticator-app second factors with recovery codes, and sign-in through OpenID Connect providers,
  Microsoft Entra ID or Discord.
- Organizations and teams; projects with the roles Viewer, Commenter, Editor, Admin and Owner; per-module narrowing
  of a role, down to single languages; memberships that end on a date.
- Personal API tokens for build pipelines and scripts.
- Legal documents (such as a privacy policy) that a server shows its people, with versions and agreements.

📁 **Projects and content**

- Projects with a folder tree of documents and files from any module, folder templates, and a trash that keeps
  deleted documents for a day. A restored item whose name is taken gets a number, so names stay unique.
- Live editing: everyone sees who else is in a document and every change as it happens.
- Comments with replies and images, the content history of every property, undo that survives reloading the page,
  and a list of problems the modules find in the documents.
- Saving that keeps every word: where your changes met someone else's, Parison lists each place to decide, with
  "Keep mine"; changes still held in the browser after a crash are offered back.
- References between documents across modules; deleting something still referenced is blocked with the list of
  references.
- Files with revisions and previews for images and sounds.
- Project archives: export as a ZIP with a format per document type, and import of such an archive as a new project on any
  Parison server.
- Bringing an existing folder of files into a new project, with every module recognizing its own files.
- An onboarding that asks each person what they do in a project and sets up their start page and explorer for it,
  and a per-module "what's new" after updates.

🧩 **Modules**

- **Translation**: translation tables with stable entry ids, renamable keys, notes and progress per language; a Work
  view with queues for translating, reviewing and writing the source; texts that other modules own, such as
  character names and dialog lines, with their speakers; CSV and one YAML file per locale, both read back.
- **Maps**: a tile map editor that reads and writes Tiled's maps, tilesets, worlds and projects, with layers and layer
  groups, objects, painting tools with a stroke history, animated tiles, collision shapes, tilesets cut from an image
  and map checks; other modules extend it with object kinds, tile data and layer roles.
- **World**: the game calendar, flags and variables, and the conditions that read them.
- **Characters**: the characters of a game with their looks, homes and schedules.
- **Story**: guides a person to their game's story one question at a time (premise, structure, moments, character
  arcs, threads) and keeps what they write; it never writes the story itself.
- **Dialogs**: conversations with lines, player answers and conditions, playable and checked in the editor, exported
  as open JSON or as a screenplay; examples to start from.
- **Cutscenes**: scenes as lists of steps (who walks where, who says what, what changes) on the map's stage, with
  their texts in the Translation module.
- **Glazz2D**: an add-on for the Glazz2D engine with collision masks per tile, layer roles, the map contract, light and
  weather previews, the engine's calendar, and exports of the world, characters and scenes.

🤖 **AI agents**

- An MCP endpoint at `/mcp` with OAuth sign-in in the browser and connection keys for scripts.
- Per-agent rights by project and module, never more than the person's own, and four modes from storing every
  change to suggesting everything; project owners can make agents stricter for their project.
- Suggestions that wait for a person to accept or reject them; undo of an agent's work; revoking an agent.
- A document's summary names the agent behind its latest change, along with the person it works for.
- Tools for reading projects, documents, history and problems and changing document values, plus tools of the
  Translation, Maps, World, Characters, Story, Dialogs, Cutscenes and Glazz2D modules.
- Agents can build a dialog node by node: add, move and remove lines, choices, answers, conditions, jumps and ends
  by the same rules as the editor, so the dialog stays sound.
- Agents can create documents such as characters, dialogs and scenes, and write their texts (names, lines,
  answers) in every language, all changes of one call together or none.
- Agents can work on the project's folder tree as people do in the explorer: list folders, create, rename and
  move folders, move, rename and trash documents and files, and bring them back from the trash with their texts.
- Agents can read and write comments, shown as written by the agent for its person, resolve and delete their own,
  and undo their own work as the account page does.
- Agents can add steps of any kind to a scene, at a place and with a start as the scene editor sets them, add story
  points and put them in order as the story board does, and begin or change a character's arc. An agent moves points
  and changes an arc only on the version it read, so a person's change in between is never overwritten, and an arc in
  the trash or one the agent may not open is never begun a second time.
- Agents can add, change, move and remove map layers as the layers panel does; a removed layer takes its cells and
  objects along, and undoing the change brings them back. Locked layers keep what a person set against every change
  an agent makes, and an agent's value changes can neither drop a layer nor change its kind.

🛠️ **For module authors**

- `parison-module-api`, the Java API every module is written against, free of Spring, with data versioning and
  migration built on Aether Datafixers.
- `@parison/module-sdk` and `@parison/ui` for module editors in React, with a Vite preset, a dev loop with Fast
  Refresh inside the shell, and a fake host for tests.
- Extension APIs of the shipped modules (`parison-module-<name>-api`) to build on maps, characters, the world, the
  story, dialogs and cutscenes.
- `DocumentParts.withLayers` names a document's layers by id and kind, so a layer that is removed takes its content
  along, an undo brings it back, and an agent's generic value change can never drop a layer or change its kind.
- In `@parison/module-sdk`, cells and object edits the server refuses because their layer was locked are kept for the
  person to decide (`useCoveredPaintings`, `ObjectConflict.locked`); a refused undo or redo changes nothing and stays
  in its history, and `LiveRefusal.kept` tells a refusal listener that nothing was lost and the person was told.

### ⚠️ Known limitations

- A deletion made in a browser tab that never loaded the deleted content can come back when another tab saves.
  Nothing is lost; delete it again.
- On a map, an undo followed very quickly by a redo can be refused without a message. Do the redo again.
- When a second tab of the same person stores exactly the same content as this tab's unanswered save, the two are
  treated as one save.

[0.1.1]: https://github.com/aether-framework/parison/compare/v0.1.0...v0.1.1
[0.1.0]: https://github.com/aether-framework/parison/releases/tag/v0.1.0
