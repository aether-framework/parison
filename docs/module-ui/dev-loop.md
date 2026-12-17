# The dev loop

There are two ways to see a change in the running shell without rebuilding the jar. Both need the module installed
and active on the server: its Java side always comes from the jar, so a change to the Java code still means
building the jar and restarting the server.

| | Tier A: Fast Refresh | Tier B: dev mode on a server |
|---|---|---|
| For | core developers with this repository checked out | anyone with a Parison server they may configure |
| Runs | the shell's Vite dev server and the module's Vite dev server | `vite build --watch` against a server in dev mode |
| After a save | components update in place and keep their state | the module's view remounts and loses its state; the shell keeps its own |
| Server settings | none | the Spring profile `dev`, `parison.dev-mode=true`, and one setting per module |

## Tier A: Fast Refresh inside the shell

Three terminals:

```
mvn -pl parison-server -am spring-boot:run
cd parison-web && PARISON_DEV_MODULES=acme.notes=http://localhost:5174 npm run dev
cd <module>/src/main/web && npm run dev
```

- The shell's dev server runs on `http://localhost:5173` and forwards `/api`, `/modules` and `/dev` to the server
  on port 8080. Open the shell there.
- `PARISON_DEV_MODULES` lists `<module id>=<origin>` pairs, separated by commas; it may also stand in the shell's
  `.env` file. For each listed module the shell asks the module's dev server what to load, on every page load, so
  either server may start first. A module whose server does not answer is loaded from its jar as usual, and the
  shell's terminal says why.
- The module's dev server runs on port 5174 unless its configuration names another. The preset rewrites the shared
  packages to the shell's own copies and registers the module's components with the shell's React Refresh runtime
  (`shellOrigin`), so there is one React and one refresh runtime.

An edit to a component updates it in place with its state kept; CSS updates too. An edit to the entry or to a file
that exports anything but components reloads the module.

## Tier B: dev mode on any server

Dev mode makes the server serve a module's UI from a local build folder and announce every rebuild to the open
shells, which remount the module's view.

1. Start the server with both switches and a folder per module:

   ```
   --spring.profiles.active=dev
   --parison.dev-mode=true
   --parison.modules.dev-ui[acme.notes]=/work/acme-notes/target/classes/META-INF/parison/ui
   ```

   Without both switches, `parison.modules.dev-ui` is ignored with a warning; no single setting can turn dev mode
   on by mistake. The folder must be the UI build output, ending in `classes/META-INF/parison/ui`, because the
   server finds the bundle descriptor beside it in `target/parison-ui/bundle.json`. A folder inside the modules
   directory stops the start.

2. Build continuously: `npx vite build --watch` in `src/main/web`.

Each successful rebuild gets a new stamp `dev-<millis>` in the UI's URLs, served without caching, and the server
announces it on `GET /dev/modules/events`; the shell remounts the module's view. The server serves exactly the files
the descriptor lists, so a stale file in the folder is never served, and runs the same checks as for a jar. A
rebuild that fails those checks keeps the previous files and shows the problem among the module's warnings.

While any module is served this way, every user sees a banner naming it: dev mode is for development servers, not
for a server people work on.

## Backend changes

A change to the Java side, its document types, codecs, fixes or formats, needs a new jar and a server restart. The
manifest of the new jar records the data version each document type's views were written for. Open shells notice
the restart and offer a reload; unsaved changes are backed up first and, after the reload, restored into the
document, migrated to the new data version when it moved.
