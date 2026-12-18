# Parison conventions

The contract every implementation, review and fix is measured against. It follows the Aether conventions and adapts
them where Parison is an application on Spring Boot rather than a framework library. Contributors start with
[CONTRIBUTING.md](CONTRIBUTING.md); this file is the standard a change is reviewed against.

**Documentation is part of "done".** Code without complete documentation is unfinished, whatever its visibility, in
Java and in TypeScript alike.

---

## 1. Hard rules

Each rule is a build failure or a RULE finding in review.

1. **Code stands on its own.** Code, JavaDoc, TSDoc, comments, resources, test names, POMs, `package.json`, READMEs
   of artifacts and commit messages never cite design notes or other material outside the repository. They say
   what the code does and why, in full; a reader needs nothing else to follow them.
2. **No JPMS.** No `module-info.java`, no module-path launch, no `--add-opens`/`--add-exports` required from users.
   Every jar carries an `Automatic-Module-Name`; package sets are disjoint across artifacts.
3. **No preview or incubator features** in any class file.
4. **Dependencies.** Allowed: Spring Boot and its managed dependencies in the server core, Jackson, SLF4J (Logback in
   the server only), PF4J, Aether Datafixers, `org.jetbrains:annotations`, JUnit 6, AssertJ, Jazzer, and Mockito in
   the server core's tests only. Banned everywhere: Lombok, Guava, ASM, Javassist, Byte Buddy, cglib (directly), and
   any library the author has not approved. Guava and the bytecode libraries are banned as direct dependencies; they
   may arrive transitively through approved libraries (Aether Datafixers uses Guava), but Parison code never imports
   them. **Every new dependency, in any scope, needs the author's approval.**
5. **The module API stays free of Spring.** `parison-module-api`, the module test kit and the TypeScript module SDK
   never expose Spring, servlet or Spring-managed types. Modules use fakes, never mocks.
6. **Every production package has a `package-info.java`** with a package comment, a new package from its first
   commit (section 8).
7. **JavaDoc examples are compiled.** Every example lives in the examples module as a compiled region
   (`// @start region="name"` ... `// @end`) and appears in the JavaDoc as an inline snippet
   `{@snippet lang=java id=name : ...}` with the same code. Region and id names are camelCase. A consistency test
   fails when the inline code and the region differ.
8. **Never** `git stash`, `git reset --hard` or `--force`; never delete, disable or weaken a test to make a gate pass.
9. **Spelling: American English** (color, behavior, -ize, catalog) in code, comments, docs, commits and English
   user-facing text. German and Japanese text keep their own language.

## 2. Java code style

Enforced by Error Prone with Aether Style Guard (main and test sources) and Checkstyle. The compiler runs with
`-Werror`, so every warning fails the build, and on production sources with `-Xdoclint:all/private`, so a missing or
incomplete comment on any member of any visibility fails it too.

- `this.` on every instance field access (fields only, never methods).
- `final` on every parameter and every local variable; parameters are never reassigned.
- `@NotNull` or `@Nullable` (`org.jetbrains.annotations`) on every reference parameter and every non-void,
  non-primitive return, in main and test sources.
- Line length 120, JavaDoc included (a line containing a URL is exempt). Spaces, 4-space indentation, LF line endings,
  final newline.
- A parameter list that does not fit on one line keeps its first parameter on the line of the opening parenthesis;
  every further parameter gets a line of its own, and the closing parenthesis follows the last parameter. The same
  holds for record components.
- No star imports, no unused or redundant imports.
- `@Override` always; braces always; modifier order per the JLS.
- Bytes become text only with an explicit charset. Line splitting never uses `\R`; split on `\n`, `\r\n` and `\r`.
- The Apache-2.0 license header on every `.java`, `.ts` and `.tsx` file:

  ```
  /*
   * Copyright (c) 2026 Splatgames.de Software and Contributors
   *
   * Licensed under the Apache License, Version 2.0 (the "License");
   * you may not use this file except in compliance with the License.
   * You may obtain a copy of the License at
   *
   *     http://www.apache.org/licenses/LICENSE-2.0
   *
   * Unless required by applicable law or agreed to in writing, software
   * distributed under the License is distributed on an "AS IS" BASIS,
   * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   * See the License for the specific language governing permissions and
   * limitations under the License.
   */
  ```

### Annotation placement

- Methods and fields: nullness and other declaration annotations on their own lines directly above the declaration.
- Parameters inline, the annotation before `final`: `void add(@NotNull final Label label)`.
- Record components inline: `record Span(@NotNull String key, int start, int end)`.
- `@Unmodifiable`, `@UnmodifiableView` and `@Range` are TYPE_USE-only and attach to the type.
- Spring annotations (`@Component`, `@Bean`, `@Transactional` ...) stand on their own lines above the declaration,
  after the JavaDoc and before nullness annotations.

## 3. JavaDoc

### 3.1 Never missing

- Every type (top-level and nested, any visibility) has JavaDoc with `@author Erik Pförtner` and `@since` (the version
  that introduced the type, `@since 0.1.0` for everything in the first release).
- `@since` appears only on types. A member introduced with its type carries none; a member added later carries that
  version.
- Every field, constant, constructor and method has JavaDoc, in every visibility, including `@Override` methods and
  private members.
- Every method and constructor comment has `@param` for each type parameter and formal parameter in declaration order,
  `@return` for non-void methods, and `@throws` for every exception thrown on purpose, checked or unchecked, including
  `NullPointerException` for rejected nulls and `IllegalArgumentException`/`IllegalStateException` for contract
  violations.
- Records document their components with `@param` on the record type. A compact canonical constructor carries no
  `@param` tags; its comment states the validation and its `@throws`.
- `@see` names the closely related type or member where one exists.
- Every production `package-info.java` has a package comment.

### 3.2 Depth by audience

- **Public API is documented as a specification.** This means above all `parison-module-api`, the test kit and every
  extension point. A reader who has only the generated page must be able to use the element correctly and predict
  what happens: every constraint, every failure, null behavior, defaults, ordering, side effects, interactions with
  other features, thread safety, lifecycle, and cost where it matters. Type comments use `<h2>` sections as needed
  ("Usage", "Contract", "Thread safety", "Performance") and contain at least one complete, compiled example for
  anything whose correct use is not obvious.
- **REST endpoints** are documented for OpenAPI as carefully as Java API: summary, description, every parameter,
  every response status and its body.
- **Internals** explain what the code does that the signature cannot show and why it has this shape: the constraint,
  the measured fact, the trap it avoids. Never empty, never a restatement of the identifier, not padded.
- **Examples are not mechanical.** None on trivial accessors; always where a caller could get the shape wrong.

### 3.3 Form

- A JavaDoc comment is never written on one line: `/**` stands alone, the text follows on its own lines, and ` */`
  closes on its own line.
- The first sentence is a standalone summary ending in a period.
- Third person, declarative: `Returns the span`, never `Return the span` or `This method returns`.
- `@param`, `@return` and `@throws` are phrases: lower-case start, no closing period.
- Tag order: `@param` (type parameters, then formal parameters), `@return`, `@throws`; on types `@author`, `@since`,
  `@see`.
- `{@code}` and `{@link}`, never `<code>` or a raw `<a href>`. `<p>` opens a paragraph and is not closed.
- No emoji, no first person, no self-reference ("this class"), no history ("previously", "the old"), no hedging
  ("probably", "should work"), no TODO, FIXME or XXX.
- Numbers (timings, sizes) only when measured on the current code, with units and conditions.

### 3.4 Tests

Test classes get a short class comment with `@author` and `@since`. Test methods get no JavaDoc; `@DisplayName` states
the behavior in plain English. A helper whose logic is not obvious gets a comment.

## 4. API design

- **Progressive disclosure:** a thin facade for the first steps, building blocks for real modules, SPIs for
  extension, `internal` packages that module authors never need.
- **Records** only for small, stable values. Values that will grow are final classes with builders or `with*` copies.
  (Module *data models* are records by design; their evolution is handled by data versions and fixes.)
- **Sealed types** only for a small closed sum whose cases are nested in the sealed type's own file: about eight
  cases at most, each a record of a few lines, all one concept (`Result = Ok | Refused | Conflict`). Leave out
  `permits`; the cases are then exactly the nested ones and the whole sum reads on one screen. Never a sealed type
  with a `permits` list of top-level classes: on the class path its subtypes must share its package, which pins a
  growing set of classes into one flat package. Larger or growing sets use an `enum` of kinds plus a record or final
  class (`LayerKind` and `Layer`), or a public interface marked `@ApiStatus.NonExtendable` with its implementation in
  `internal`. A public interface closed by a private nested implementation is the same trap; the implementation moves
  to `internal` as a public class of its own file. `final` stays the default for classes not designed for extension;
  it does not tie a class to a package.
- **Interfaces users consume but must not implement:** `@ApiStatus.NonExtendable`. Callback SPIs that users implement
  but never call: `@ApiStatus.OverrideOnly`. A method added to a user-implemented interface is a `default` method.
- **Experimental API:** `@ApiStatus.Experimental`. **Internal types:** in `<feature>.internal` packages and annotated
  `@ApiStatus.Internal`. Only the artifact that owns them and its hosts import them (section 8.2); the source layout
  report names every other import, and no public signature of a non-internal type names them.
- **Naming:** record-style accessors without `get`; factories `of`, `from`, `parse`, `builder`; `with*` copies, `as*`
  views, `to*` conversions; `try*`/`find*` return `@Nullable` or empty results; `require*` throws. No `Impl`,
  `Manager`, `Util` or `Helper` in public names.
- **Null:** public methods reject `null` for `@NotNull` parameters with `Objects.requireNonNull(param, "param")`,
  documented as `@throws NullPointerException if {@code param} is {@code null}`.
- **Collections:** returned collections are unmodifiable and annotated `@Unmodifiable`/`@UnmodifiableView`; incoming
  collections are copied defensively.
- **Contracts as annotations:** `@Contract`, `@Range`, `@CheckReturnValue`, `@Blocking`/`@NonBlocking`. A wrong
  annotation is a bug.
- **Thread safety** is stated in every public type comment.
- **Resources** implement `AutoCloseable` with an idempotent `close()`; use after close throws
  `IllegalStateException`.
- **Exceptions** are unchecked and actionable (what, where, how to fix). Invalid user data is reported as validation
  results, not thrown.
- **Determinism:** identical inputs produce identical exports, byte for byte. No iteration over `HashMap`/`HashSet`
  into outputs, no identity hash codes, no timestamps or locale in export data unless the format asks for them.
- **`toString`** is meaningful and bounded.

## 5. Tests

- JUnit 6, AssertJ and Jazzer. Mockito only in the server core's tests; everything a module author touches is tested
  with fakes and in-memory implementations.
- A test class per production type (`FooTest`), plus scenario tests for behavior that spans types.
- **No test waits without a bound.** Every join, await, latch, future and poll takes a timeout and fails when it
  passes. No sleeping for timing: latches, fake clocks or deterministic executors. The limit goes through `Patience`
  in Java and `patience` in TypeScript: on CI it only ever ends a test that hangs, never a slow one.
- Every documented contract has a test: null rejection, each exception and its trigger, defaults, ordering, idempotent
  `close()`, limits (at the limit and one over), empty and maximal input, and text edge cases (surrogate pairs,
  combining marks, CR/LF/CRLF, BOM, invalid UTF-8).
- Expected values are literal, never computed the way the implementation computes them.
- Every parser, decoder and format adapter has Jazzer `@FuzzTest`s with invariant oracles and a round-trip test.
  Crashing inputs are committed and replay on every build.
- Every module keeps a golden fixture per released data version; a test migrates each to the current version.
- Server tests run on H2, except the SQL-heavy packages, which run on PostgreSQL, started by the build from binaries
  below `target`, and on H2 as well in the long run; every test context gets a fresh database of its own. Code that
  reads or writes the database is tested in a package of that selection, or the selection (`parison.test.sql.tests`
  in `parison-server-tests/pom.xml`) grows to include it. A test that only holds on one database says so with
  `@DisabledIfSystemProperty(named = "parison.test.database", matches = "postgresql")` or `@EnabledIf` on
  `TestPostgres#available`. Where PostgreSQL cannot run, its run is skipped with the reason, never passed, and the H2
  run runs the selection instead.
- Tests that need another external service (S3) guard themselves and carry a tag that CI selects.

## 6. TypeScript and React

- **TSDoc on every export**: components, hooks, functions, types and their properties. The first sentence is a
  summary; `@param`, `@returns`, `@throws`, `@example` and `@see` follow the same rules as in JavaDoc (phrases,
  lower-case, no closing period). `@parison/module-sdk` and `@parison/ui` are documented as a specification, with
  examples wherever the shape is easy to get wrong.
- Checked by ESLint in the build (TSDoc syntax and required comments on exports); TypeDoc builds the reference.
- `strict` TypeScript, no `any` in exported signatures, no default exports except module entry points.
- Same form rules as section 3.3: no emoji, no first person, no history, no hedging, no TODO.

## 7. Commits

- Subject in the imperative with a closing period; the body says what changed and why.
- No references to material outside the repository (rule 1.1). Sign off every commit (`git commit -s`, see
  [DCO](DCO)).

## 8. Source layout

A person must be able to find a class or a component without a search: the tree reads like the product. The
source layout report, `node scripts/structure.mjs`, runs in the gate and with `scripts/check-changed.mjs` (for the
changed files). It names packages and directories over 25 files, files over 1,500 lines, deep imports into another
package's `src`, and imports of `internal` packages from outside their artifact. It reports and never fails the
build; a finding is a prompt to look, and the reason to keep the shape goes into the package comment.

### 8.1 How to cut

1. **Concept first.** A package or directory is a concept a reader can name in two to four words: `release`,
   `media`, `tiled.xml`, `view/inspector`. A layer (`web.v1`, `dto`, `service`, `persistence`, `internal`, `bake`)
   comes second, and only where the concept has that layer.
2. **As deep as the content needs.** There is no "one level at most" rule and no minimum size. A single-file package
   is fine when the concept is a real peer of its siblings. A concept moves into a sub-package of its own once it has
   a name and four or more files.
3. **The root of a public API package is its front door.** It holds the entry points a newcomer starts from
   (`ParisonModule`, `ModuleSpec`, `ModuleDefinition`, `ModuleId`) and nothing that belongs to a narrower concept. Its
   package comment lists the sub-packages.
4. **Size.** Aim for 5 to 15 main files per package or directory. One that keeps more than 25 says why in its
   package comment. Tests do not count toward a TypeScript directory: they sit next to their sources.
5. **Large files are fine while their purpose is clear.** One module's definition is one file. A file is not split
   to make it smaller; at most a large nested type moves into a file of its own, without reshaping the logic.
6. **Names.** Java: lower case, one word per segment (`tileset.terrain`, not `tilesetTerrain`). TypeScript
   directories: lower-case words, kebab-case where two words are unavoidable. Never `util`, `helpers`, `misc` or a
   numbered name. The helper directory of `@parison/ui` is `lib/`; shared server code stays in `common`.
7. **The server groups its features by area:** `identity` (accounts and sign-in, profiles, second factors,
   providers, the security log), `workspace` (organizations, projects, people, onboarding, activity), `content`
   (documents and everything kept with them) and `platform` (modules, releases, system, mail, hosting, the shell,
   settings). Inside a feature, the layers `dto`, `service`, `persistence` and `web.v1` stay the last segment of
   their package. `ParisonServerApplication` stays in the root package, so component and entity scanning reach every
   package below it.

### 8.2 Visibility and `internal`

- **Package-private hides inside a package; it is never the reason to keep a package flat.** When a split needs
  access across packages, decide in this order:
  1. Move the classes together if they are one concept.
  2. **Application modules** (`parison-server`, `parison-module-map`, `parison-module-glazz2d`,
     `parison-module-translation`, `parison-examples`) make the class public. No other artifact compiles against
     them, so a public class there widens no contract.
  3. **API modules** (`parison-module-api` and every `*-api`) move the helper to `<feature>.internal`, make it public
     there and annotate it `@ApiStatus.Internal`. The package comment says that the package is internal and not for
     modules.
  4. A value whose constructor must stay package-private, because only a spec builds it, keeps its builder in its
     own package. When code in another package must reach that builder, the builder becomes a public final class
     annotated `@ApiStatus.Internal`. Prefer a public, fully validating constructor wherever that does no harm.
- **Who imports `internal`:** the artifact that owns it, and its hosts: the server for every artifact, and an API's
  own implementation (`parison-module-map` for `parison-module-map-api`, `parison-module-translation` for
  `parison-module-translation-api`). No other module and no example imports them.
- **No public signature exposes `internal`.** No `public` or `protected` member of a non-internal type names an
  `internal` type or one annotated `@ApiStatus.Internal` in a parameter, a return value, a `throws` clause, a type
  bound or a supertype.
- **A module's API package covers its sub-packages.** The API of `com.example.maps.api` may be sorted into
  `com.example.maps.api.tileset` and further down; the server refuses another module's jar that holds classes of any
  of them.

### 8.3 Tests

- Java tests mirror the package of the type they test. A scenario test that spans types goes to the package of the
  feature it exercises. Test helpers shared across packages go to `<base>.fixture` in an API module and to
  `server.testing` in the server.
- TypeScript tests sit next to their source (`foo.ts`, `foo.test.ts`, `foo.chaos.test-support.ts`) and move with it.
- Jazzer inputs (`src/test/resources/<package path>/<TestClass>Inputs/`) move with their test class, and a resource a
  class loads by a relative name moves with that class.

### 8.4 TypeScript packages

- **The `exports` map is the public surface.** Every path in it is a promise to module authors; every other path is
  private and may be cut freely. `@parison/module-sdk` keeps `.` as the one entry for module authors, with `./host`,
  `./testing` and `./vite` beside it, and sorts its sources by topic inside. The `parison-source` condition comes
  first in each entry on purpose: Vite, Vitest and `tsc` read the sources inside the repository, not the built
  declarations.
- **No deep imports.** Nothing outside a package imports `@parison/<package>/src/...`; the build scripts of
  `parison-web/build/` and `parison-web/scripts/` are the exception, because they build the packages.
- **No barrel files inside a package.** Only the entry points the `exports` map names re-export; inside a package,
  import the file itself.
- **Features do not reach into each other.** The shell composes its features at the app level; one feature
  directory never imports the insides of another.
