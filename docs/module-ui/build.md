# Building the UI into the jar

A module UI is built by Vite with the SDK's preset and lands inside the module's jar, beside the Java classes. The
Maven build runs the web build and then writes the module's manifest, which records the UI's files with their
hashes and the versions it was built for. The reference is `parison-core-modules/parison-module-translation`.

## The Vite preset

```ts
// src/main/web/vite.config.ts
import { parisonModule } from "@parison/module-sdk/vite";
import { defineConfig } from "vite";

export default defineConfig(async () => ({
  plugins: await parisonModule({ id: "acme.notes" }),
}));
```

`parisonModule` returns the complete plugin set: React with Fast Refresh, Tailwind, the build settings and the
guards. Its options, all but `id` optional:

| Option | Default | Meaning |
|---|---|---|
| `id` | | The module id; the same as `defineModule`'s and the Java declaration's. |
| `root` | the working directory | The directory of the web sources, for a build started elsewhere; give Vite the same `root`. |
| `entry` | `src/index.ts` | The entry module, whose default export is the `defineModule` result. |
| `outDir` | `../../../target/classes/META-INF/parison/ui` | Where the bundle goes; emptied before every build. |
| `descriptor` | `../../../target/parison-ui/bundle.json` | Where the bundle descriptor goes, outside `outDir`. |
| `api` | none | The source file of the module's extension API, for a module that opens slots; the build writes a types-only package from it (see [Extension APIs](extension-apis.md)). |
| `apiOutDir` | `../../../target/dist-api` | Where that package goes; emptied before every build. |
| `shellOrigin` | `http://localhost:5173` | The shell's development server, for Fast Refresh (see [the dev loop](dev-loop.md)). |

The defaults fit a module whose web sources are `src/main/web` of its Maven project, so most modules pass only the
id. What a build produces:

- **The bundle** in `target/classes/META-INF/parison/ui/`: `entry-<hash>.js`, the views' chunks as
  `chunks/<name>-<hash>.js`, one `style-<hash>.css` and any assets as `assets/<name>-<hash><ext>`. Every name carries
  a content hash, so browsers may cache each file for a year.
- **The descriptor** `target/parison-ui/bundle.json`: the module id, the entry, the stylesheets, the exact list of
  files, and the versions of the SDK, React, Radix UI and Tailwind CSS that were installed for the build.

The preset also keeps the shared packages out of the bundle, scopes the stylesheet to the module's elements and
fails the build on anything that would break inside the shell; [what the build enforces](rules.md) lists it.

## The Maven setup

The module's `pom.xml` runs two steps with the `exec-maven-plugin`:

1. **`npm run verify`** of the web project at `generate-resources`: license headers, ESLint with the TSDoc rules,
   the type check, the tests, and `vite build`. Inside this repository it runs from the repository root with
   `--workspace <package name>`, because the root holds the npm workspace that the shell's build has installed.
2. **The manifest writer** at `process-classes`:
   `de.splatgames.parison.module.api.manifest.ModuleManifestWriter` with the module class, the output directory and
   the descriptor's path as arguments. It hashes every file of the bundle, requires the files on disk to be exactly
   the descriptor's list ("stale file …; clean the build" otherwise), fills in the data version each document type's
   views were written for from the Java declaration, and writes `META-INF/parison/module.json` with a `ui` section.

```xml
<execution>
    <id>module-manifest</id>
    <phase>process-classes</phase>
    <goals>
        <goal>java</goal>
    </goals>
    <configuration>
        <mainClass>de.splatgames.parison.module.api.manifest.ModuleManifestWriter</mainClass>
        <arguments>
            <argument>com.acme.notes.NotesModule</argument>
            <argument>${project.build.outputDirectory}</argument>
            <argument>${project.build.directory}/parison-ui/bundle.json</argument>
        </arguments>
    </configuration>
</execution>
```

Without a descriptor, for example after a build with `-Dparison.web.skip`, the writer writes no `ui` section and the
module installs without an editor; its documents then open in the shell's read-only data view.

The Translation module's `pom.xml` also depends on `parison-web` with `provided` scope and `optional`, which only
orders the reactor: the shell's build installs the npm workspace and builds the SDK and the kit before the module's
UI is built. Building the module alone therefore needs `-am`:

```
mvn -pl parison-core-modules/parison-module-translation -am verify
```

Without the SDK's built packages the web build stops at once with that hint.

## In the jar

```
META-INF/parison/module.json      the manifest, with "ui": { entry, styles, files, sdk, react, radix, tailwindcss, documents }
META-INF/parison/ui/entry-….js
META-INF/parison/ui/chunks/….js
META-INF/parison/ui/style-….css
```

At start the server reads the UI's files into memory and checks them against the manifest and against the shell;
[versions and compatibility](versioning.md) lists the checks. It serves them below
`/modules/<module id>/<stamp>/…`, where the stamp is the module version followed by a fingerprint of the files, so
a rebuilt jar always gets new URLs. Clients use the URLs the server gives them and never build them.
