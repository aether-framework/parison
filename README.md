<div align="center">

<img src="parison-web/src/assets/brand/parison-mark.svg" width="88" alt="Parison">

<h1>Parison</h1>

<p><strong>A self-hosted workshop for the raw data of game projects, built for small teams.</strong></p>

<p>
  <a href="https://central.sonatype.com/artifact/de.splatgames.parison/parison-module-api"><img src="https://img.shields.io/maven-central/v/de.splatgames.parison/parison-module-api?label=Maven%20Central&color=3685FF" alt="Maven Central"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue.svg" alt="License: Apache 2.0"></a>
  <a href="https://openjdk.org/projects/jdk/25/"><img src="https://img.shields.io/badge/Java-25%2B-orange" alt="Java 25+"></a>
  <a href="https://github.com/aether-framework/parison/actions/workflows/build.yml"><img src="https://github.com/aether-framework/parison/actions/workflows/build.yml/badge.svg" alt="Build"></a>
  <a href="https://github.com/aether-framework/parison/releases/latest"><img src="https://img.shields.io/github/v/release/aether-framework/parison?include_prereleases&label=release&color=3685FF" alt="Latest release"></a>
</p>

</div>

## Overview

Parison is a self-hosted workshop for the raw data of game projects: the texts, maps, characters, story, dialogs and
cutscenes a game is made of before they go into an engine. A small team runs it on its own server, works on the same
project at the same time in the browser, and exports the content in the formats its engine reads. Parison does not
depend on any engine.

It is made for indie game teams and solo developers, and for the writers, level designers and translators who work
with them. Every content area is a module, and anyone can write one.

## 📋 Table of Contents

- [What Ships in 0.1.0](#-what-ships-in-010)
- [Requirements](#-requirements)
- [Download](#-download)
- [Running](#-running)
- [First Start](#-first-start)
- [AI Agents](#-ai-agents)
- [Writing a Module](#-writing-a-module)
- [Building from Source](#-building-from-source)
- [Repository Layout](#-repository-layout)
- [Project Status](#-project-status)
- [Contributing](#-contributing)
- [Security](#-security)
- [License](#-license)

## 📦 What Ships in 0.1.0

The server brings accounts, projects with roles, a shared folder tree, live editing with presence, comments, history
and undo, problem lists, project archives (export and import), bringing in an existing folder of files, and the
interface in English, German and Japanese. These modules ship with it:

| Module | Id | What it holds |
|---|---|---|
| Translation | `core.translation` | The texts of your game in every language, and what is left to translate. CSV and YAML per locale |
| Maps | `core.map` | Tile maps, tilesets and worlds, read from and written to Tiled's files |
| World | `core.world` | The game calendar, flags and variables, and the conditions that read them |
| Characters | `core.npc` | The characters of a game: who they are, how they look, where they live |
| Story | `core.story` | The story of a game: what it is about, what happens and who changes |
| Dialogs | `core.dialog` | The conversations of a game: who says what, and what the player can answer |
| Cutscenes | `core.cutscene` | The scenes of a game: who walks where, who says what, and what changes |
| Glazz2D | `core.glazz2d` | An add-on for the Glazz2D engine: collision, world export and map contract |

Modules build on each other (Dialogs use Characters, World and Translation, for example); turning one on in a project
turns on what it needs and tells you so.

## 🧰 Requirements

- **Java 25** to run the server, or Docker, whose image brings its own.
- Nothing else for a first try: data lives in a built-in H2 database file. For a team, PostgreSQL is recommended.
- To build from source: Maven 3.9.9 or newer and Node.js 22.18 or newer with npm.

## 📥 Download

Every [release](https://github.com/aether-framework/parison/releases) carries the server jar
(`parison-server-<version>-exec.jar`), one jar per module, `SHA256SUMS`, a CycloneDX bill of materials, and a
signature (`.asc`) beside every file. Check what you downloaded before you run it:

```bash
sha256sum --check --ignore-missing SHA256SUMS
gh attestation verify parison-server-0.1.0-exec.jar --repo aether-framework/parison
gpg --import KEYS && gpg --verify parison-server-0.1.0-exec.jar.asc parison-server-0.1.0-exec.jar
```

The attestation proves the jar was built by this repository's release workflow from the tagged commit.

## 🚀 Running

The server is one executable jar; modules are separate jars in a `modules` directory next to where you start it.

```
mkdir -p modules
cp parison-module-translation-0.1.0.jar parison-module-map-0.1.0.jar modules/   # the modules you want
java -jar parison-server-0.1.0-exec.jar
```

The `parison-module-<name>-api` jars are libraries for module authors; they do not belong in `modules`.

Open `http://localhost:8080/`. Data is kept below `./data` (the H2 database, stored files and the key that encrypts
stored secrets); back that directory up. Stop the server with Ctrl+C or SIGTERM; it finishes running requests and
closes the database cleanly.

For PostgreSQL, set the database before the start; Parison creates and updates the schema itself:

```
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/parison \
SPRING_DATASOURCE_USERNAME=parison SPRING_DATASOURCE_PASSWORD=secret \
java -jar parison-server-0.1.0-exec.jar
```

Every setting, its default and how to set it is in [docs/configuration.md](docs/configuration.md).

### 🐳 With Docker

The image `ghcr.io/aether-framework/parison` holds the server, every module above and Java. With
[compose.yaml](compose.yaml) it runs together with PostgreSQL:

```bash
curl -fsSLO https://raw.githubusercontent.com/aether-framework/parison/v0.1.0/compose.yaml
curl -fsSL https://raw.githubusercontent.com/aether-framework/parison/v0.1.0/.env.example -o .env
# set POSTGRES_PASSWORD in .env, then
docker compose up -d --wait
```

Parison then answers on `http://localhost:8080/`, from this machine only, so that nobody else can set it up before you.
[docs/docker.md](docs/docker.md) covers HTTPS, upgrades, backups and modules of your own.

## 🏁 First Start

A fresh server has no accounts. The browser opens **Set up Parison**: you create the first administrator and enter
the address your team reaches the server at. Parison then shows a recovery command; keep it. If you ever cannot sign
in, it prints a one-time link to choose a new password:

```
java -jar parison-server-0.1.0-exec.jar admin reset-link <login name>
```

With the built-in database, stop the server before you run it. `admin help` lists the other recovery commands.

There is no self-registration: an administrator adds people under **Server → People** and passes on their invitation
link (or has it emailed, once an email server is set up). [docs/getting-started.md](docs/getting-started.md) walks
through the first project, inviting the team and bringing in existing files such as Tiled maps.

## 🤖 AI Agents

Parison is an MCP server. Each person connects their own AI program (Claude Code, Cursor, claude.ai, ChatGPT and
others) at `<server address>/mcp` and chooses in the browser what it may read and change; its edits can be stored
at once or wait as suggestions for someone to accept. Agents are off after installation; an administrator switches
them on under **Server → Server settings → Agents**. See [docs/agents.md](docs/agents.md).

## 🧩 Writing a Module

A module is a jar with a Java side written against `parison-module-api` (no Spring needed) and, if it brings its own
editor, a React bundle built with `@parison/module-sdk` and `@parison/ui`. Start with the
[module UI guide](docs/module-ui/README.md); [docs/importing-files.md](docs/importing-files.md) shows how a module
recognizes existing files, and the Translation module (`parison-core-modules/parison-module-translation`) is the
reference to copy from.

The artifacts a module compiles against are on Maven Central. Import the BOM and leave the versions to it:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>de.splatgames.parison</groupId>
            <artifactId>parison-bom</artifactId>
            <version>0.1.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>de.splatgames.parison</groupId>
        <artifactId>parison-module-api</artifactId>
    </dependency>
</dependencies>
```

A module that builds on a shipped one adds its `-api` artifact as well, such as `parison-module-dialog-api`. Missing
something in the API? [Tell us](https://github.com/aether-framework/parison/issues/new?template=module_api_request.yml):
a module that has to work around the API is a gap in the API.

## 🔨 Building from Source

```
mvn -B clean verify
```

This builds the browser application, the modules and the server and runs every check and test (a few minutes; the
PostgreSQL tests start their own database). The results:

- `parison-server/target/parison-server-<version>-exec.jar`, the server;
- `parison-core-modules/parison-module-<name>/target/parison-module-<name>-<version>.jar`, one per module.

`-Dparison.web.skip` leaves out the browser build for quick backend-only runs. For work on the browser application,
start the server and then `npm run dev` in `parison-web` (Vite on `http://localhost:5173`, forwarding `/api` to port
8080). While working, `node scripts/check-changed.mjs` runs only the checks of what changed.

## 📁 Repository Layout

| Path | Contents |
|---|---|
| `parison-module-api` | The API every module is written against |
| `parison-core-modules` | The modules that ship with Parison; a module others extend has a `-api` child with its extension points |
| `parison-web` | The browser application and the npm packages for module authors (`packages/module-sdk`, `packages/ui`) |
| `parison-server` | The Spring Boot server: REST API, OpenAPI description, MCP endpoint, the browser application |
| `parison-server-tests` | Runs the server's tests on H2 and on PostgreSQL |
| `parison-bom` | Versions of the Parison artifacts and of the libraries the server shares with modules |
| `parison-examples` | The compiled originals of the code examples in the API documentation |
| `build-config` | Checkstyle, the license header and the license policy for third-party components |
| `docs` | Guides for people who run Parison and for module authors |

The REST API is described at `/v3/api-docs` and browsable at `/swagger-ui.html` on every server.

## 🧭 Project Status

Parison is at 0.1.0: complete for the content areas above and in use, and young. Semantic versioning applies from
0.1.0 onward; until 1.0 a minor release may change the module API, and [CHANGELOG.md](CHANGELOG.md) names every such
change with the step a module author has to take. Stored data is always carried forward: a new version migrates
your projects when it starts.

## 🤝 Contributing

Contributions are welcome: code, tests, documentation, a module, or a reproducer that turns a vague report into a
fixable one.

Start with **[CONTRIBUTING.md](CONTRIBUTING.md)**: what to install, the one command that has to stay green, and how
a change gets reviewed. Commits are signed off under the [DCO](DCO), and AI-assisted work is welcome under
[AI_USAGE.md](AI_USAGE.md). Everyone taking part follows the [Code of Conduct](CODE_OF_CONDUCT.md).

## 🔒 Security

Parison holds your team's work and their accounts, and it runs module jars with the server's rights. The
[security policy](SECURITY.md) says what is in scope, how fast we answer, and what stays the administrator's
responsibility.

Report vulnerabilities **privately**:
[GitHub Security Advisories](https://github.com/aether-framework/parison/security/advisories/new) or
`security@splatgames.de`. Never in a public issue.

Release files are GPG signed. The public key is in [`KEYS`](KEYS), and its fingerprint is
`C6BE 25BF 2A46 39A6 7A49  1EBD 37B5 9B93 DC75 6EE8`.

## 📄 License

Released under the [Apache License 2.0](LICENSE); see [NOTICE](NOTICE). The licenses of the third-party components
Parison ships are listed in every running server under **Legal information**.

Copyright 2026 [Splatgames.de Software](https://software.splatgames.de) and Contributors.
