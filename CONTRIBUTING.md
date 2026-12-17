# 🤝 Contributing to Parison

Thank you for being here. This page is the short version: what you need installed, the one command that has to stay
green, the faster checks to run while you work, and how a change gets in.

The long form of the rules for code, JavaDoc, TSDoc, the REST API, tests and commits is
[CONVENTIONS.md](CONVENTIONS.md). A change is measured against it.

---

## 🔧 What you need

| | |
|---|---|
| JDK | **25 or newer** |
| Maven | **3.9.9 or newer** |
| Node.js | **22.18 or newer**, with npm, on the `PATH` (Maven builds the browser application and the module UIs) |
| PostgreSQL | nothing to install: the build downloads it for the PostgreSQL test run (Linux or macOS, see below) |

The enforcer stops the build on anything older, with a message that says which rule you tripped.

---

## 🚀 Getting started

```bash
git clone https://github.com/aether-framework/parison.git
cd parison
mvn -B clean verify
```

That is **the gate**. It builds the browser application, the modules and the server and runs everything: Error Prone
with Aether Style Guard and every warning an error, javac doclint over every visibility, Checkstyle, the JavaDoc tool,
the enforcer rules, every test, and for `parison-web` the license-header check, ESLint with the TSDoc rules, the type
check and the Vite build. It takes a few minutes from clean. Every pull request has to pass it.

The reactor builds on four threads (`.mvn/maven.config`). `mvn install` installs nothing on purpose (the reactor
builds every module itself); `-Dmaven.install.skip=false` installs when you need it.

To run what you built, see [Running](README.md#-running) in the README: the server jar is in
`parison-server/target`, one jar per module in `parison-core-modules/parison-module-<name>/target`.

---

## ⚡ While you work

Run less than the gate after every change:

```bash
node scripts/check-changed.mjs --base develop
```

It finds the files you changed against `develop` (committed, staged, unstaged and untracked), maps them to the Maven
modules and web packages they belong to and to those that depend on them, and runs only their checks and tests. A
change in `@parison/module-sdk` or `@parison/ui` reaches the shell and every module UI; the server's tests run when
the server, the module API or a module they load changed. `--list` prints the plan without running it.

| What you want | What to run |
|---|---|
| The checks of what changed | `node scripts/check-changed.mjs --base develop` |
| One module and what it needs | `mvn -B verify -pl parison-module-api -am` |
| One server test class, on H2 | `mvn -B verify -pl parison-server-tests/h2 -am -Dtest=SomeTest -Dsurefire.failIfNoSpecifiedTests=false` |
| A backend-only build | add `-Dparison.web.skip=true` |
| The browser application with hot reload | start the server, then `npm run dev` in `parison-web` (Vite on port 5173, `/api` forwarded to 8080) |
| The long run before a release | `mvn -B clean verify -Dparison.seeds=all -Dparison.test.h2.full=true` |

### How the server's tests run

The server's tests are written in `parison-server` and run in `parison-server-tests`, once the module jars they load
are built, in two runs side by side:

- **PostgreSQL** (`parison-server-tests/postgresql`): the SQL-heavy tests run on a real PostgreSQL 18. Nothing is
  installed: the build downloads the binaries for your platform from Maven Central, checks their pinned SHA-256 and
  unpacks them under `target`. Every test JVM starts its own server on a random loopback port, every test context gets
  a fresh database, and everything is removed when the JVM ends. This run needs Linux or macOS on amd64 or arm64,
  `tar` with `xz`, `/bin/sh`, and a build that does not run as root.
- **H2** (`parison-server-tests/h2`): all other tests. Where the PostgreSQL run cannot run (a native Windows checkout,
  for one), the build says so (`PostgreSQL tests skipped: <reason>`) and the H2 run runs those tests as well. No test
  goes unrun anywhere.

On macOS the PostgreSQL servers need more System V semaphores than the stock limits allow; raise them (for example
`sudo sysctl kern.sysv.semmni=512 kern.sysv.semmns=8192`) or skip the run.

| Switch | Effect |
|---|---|
| `-Dparison.test.postgres.skip=true` | skips the PostgreSQL run; the H2 run then runs every test |
| `-Dparison.test.h2.full=true` | runs every server test on H2 as well |
| `-Dparison.test.h2.skip=true` | skips the H2 run |
| `-Dparison.test.forks=N`, `-Dparison.test.postgres.forks=N` | the number of test JVMs of the two runs |
| `-Dparison.web.skip=true` | skips every web build; `-Dparison.web.<ui>.skip=true` skips one UI (`shell`, `map`, `translation`, `glazz2d`) |
| `-DskipTests` | skips both runs and the tests of `scripts/` |

### Seeded tests

The chaos and property tests run a fixed share of their seeds, the same on every run. `-Dparison.seeds=all` runs every
seed (part of the long run). The web checks read the same switch as the environment variable `PARISON_SEEDS`, for
example `PARISON_SEEDS=all npx vitest run <file>`. A failing seed is printed with the test and fails the same way on
every run.

---

## 📝 Documentation is part of the change

Code without complete documentation is unfinished, whatever its visibility:

- every Java type, field, constructor and method carries complete JavaDoc (CONVENTIONS.md section 3);
- every TypeScript export carries TSDoc (section 6);
- every REST endpoint is fully described for OpenAPI;
- a change people notice gets an entry under `Unreleased` in [CHANGELOG.md](CHANGELOG.md).

The build checks most of it. A reviewer checks the rest.

### Changes to the browser application

Keep a change consistent with the screens around it and with the components of `@parison/ui`. Check it with the
keyboard, at narrow widths and in both color schemes, and attach a screenshot to the pull request.

---

## 🌿 Branching

Parison follows the Aether family's Git Flow model.

| Branch | What it is |
|---|---|
| `main` | Released code. Protected; only release and hotfix branches merge into it |
| `develop` | The integration branch. **Open your pull request against this one** |
| `feature/<name>` | A new capability |
| `bugfix/<name>` | A fix for something on `develop` |
| `release/<version>` | Stabilizing a release |
| `hotfix/<version>` | An urgent fix on top of a release |

If you open a pull request against `main` by mistake (GitHub offers it as the default base, so it is an easy one to
make), it is moved to `develop` automatically and told why. Nothing is wrong with your change when that happens.

### Versions

Parison uses [Semantic Versioning](https://semver.org/). While the version starts with `0.`:

- a **minor** release (0.2.0) may change the module API, the REST API or the stored data format;
- a **patch** release (0.1.1) only fixes and never breaks anything;
- a pre-release is named like `0.2.0-rc.1`.

Stored data is always migrated forward: a newer server reads what an older one wrote. The server and all its modules
share one version.

---

## 🔁 How a change gets in

1. **Open an issue first** for anything larger than a fix. It is much cheaper to agree on the shape before the code
   exists.
2. **Fork and branch** from `develop`.
3. **Write the change, and the test that fails without it.** A test that passes both before and after a fix protects
   nothing. Where data can be lost, test the invariant (nothing a person stored disappears), not only the happy path.
4. **Document it** (see above).
5. **Run the gate.** `mvn -B clean verify`.
6. **Sign off your commits**: `git commit -s`, certifying the [DCO](DCO).
7. **Open the pull request** against `develop` and fill in the template.

### Commit messages

The subject says what the change does, in the imperative, as a sentence with a closing period. The body explains
*why*; the diff already shows what. If a commit fixes an issue, name it.

```
Keep a dialog line's speaker when its character is renamed.

Renaming a character rewrote the references in stories and cutscenes
but not in dialogs, so the line showed an unknown speaker until reload.

Fixes #123.

Signed-off-by: Your Name <you@example.com>
```

---

## 🧩 Writing a module

You do not need to change Parison to add a content area: a module is its own jar. Start with the
[module UI guide](docs/module-ui/README.md) and copy from the Translation module
(`parison-core-modules/parison-module-translation`). If the module API lacks something your module needs, open a
**module API request** issue: the API is the product, and a gap in it is a bug.

---

## 🤖 AI-assisted contributions

Parison is developed with AI assistance and says so. There are rules about it, and they are about accountability
rather than about the tool: see [AI_USAGE.md](AI_USAGE.md). The pull request template has a disclosure checkbox;
checking it tells a reviewer where to look hardest, and is never held against a change.

---

## 🚫 What a change never does

- Deletes, skips or weakens a test to make a gate pass. If a gate fails for a reason that is not your change, say so
  and stop.
- Changes code to make a comment or a documentation page correct.
- Adds a dependency, in any scope, without a reason the pull request states. Every new dependency needs a maintainer's
  approval before it is merged.
- Changes the stored data format without a migration.

---

## 📢 Need help?

- The guides in [docs/](docs/): running a server, configuration, agents, importing files and writing modules.
- [Open a question issue](https://github.com/aether-framework/parison/issues/new/choose).
- Security problems go to `security@splatgames.de`, never to a public issue. See [SECURITY.md](SECURITY.md).

Everyone taking part is expected to follow the [Code of Conduct](CODE_OF_CONDUCT.md).

🎮 **Happy building!**
