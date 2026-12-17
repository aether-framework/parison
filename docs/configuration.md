# Configuration

Parison is a Spring Boot application. Every property below can be set

- as an environment variable: upper case, dots and hyphens become underscores (`parison.data-directory` becomes
  `PARISON_DATA_DIRECTORY`, `server.port` becomes `SERVER_PORT`);
- as a command-line argument: `java -jar parison-server-0.1.0-exec.jar --server.port=9090`;
- in an `application.properties` file in the directory you start the server from, or in `config/` below it.

Most of what an administrator changes day to day (the server's address, the email server, sign-in providers, agents,
legal documents) is not configuration but lives in the database and is changed in the browser under **Server**.

Durations are written as `30s`, `10m`, `8h` or `365d`; sizes as `8MB` or `1GB`. A cron expression has six fields
(second, minute, hour, day, month, weekday); `-` switches the job off.

## Server

| Property | Default | What it does |
|---|---|---|
| `server.port` | `8080` | The HTTP port |
| `server.servlet.session.timeout` | `8h` | How long a browser session lasts without activity |
| `parison.session.max-lifetime` | `30d` | However busy a session is, it ends this long after it began |
| `parison.http.max-body-bytes` | `16777216` (16 MiB) | The largest request body; larger ones are answered with 413. Archive imports and file uploads have their own limits below |
| `spring.servlet.multipart.max-file-size` | `1GB` | The largest single file in an upload, such as the ZIP when bringing in a folder |
| `spring.servlet.multipart.max-request-size` | `1025MB` | The largest upload request as a whole |

The OpenAPI description (`/v3/api-docs`) and the Swagger UI (`/swagger-ui.html`) are part of the product and on by
default.

## Database

| Property | Default | What it does |
|---|---|---|
| `spring.datasource.url` | `jdbc:h2:async:./data/parison;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_ON_EXIT=FALSE` | The database. The default is an H2 file below `./data` |
| `spring.datasource.username` | `parison` | The database user |
| `spring.datasource.password` | empty | The database password |

For PostgreSQL:

```
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/parison
SPRING_DATASOURCE_USERNAME=parison
SPRING_DATASOURCE_PASSWORD=...
```

The schema is created and updated at start-up; the database user needs the rights to do that.

When you point the URL at another H2 file, keep `async:` at its start and `;DB_CLOSE_ON_EXIT=FALSE` at its end: the
first keeps one interrupted request from breaking the file for everyone, the second lets the server close the file
itself after running requests finished on a stop. A hard kill (`kill -9`, a crash, power loss) can lose what was
written in the last half second.

## Files and secrets

| Property | Default | What it does |
|---|---|---|
| `parison.data-directory` | `data` | Where stored file contents (`blobs/`) and temporary files of uploads and exports (`tmp/`) live. Keep it on a disk with room for the projects' files and back it up together with the database |
| `parison.secret-key` | empty | The key that encrypts secrets kept in the database, such as the email server's password: 32 random bytes in Base64, or a passphrase of 16 characters or more. Set it as `PARISON_SECRET_KEY` |
| `parison.secret-key-file` | `data/secret.key` | Without `parison.secret-key`, a random key is created in this file on first use |
| `parison.blobs.grace` | `1d` | How long stored file contents nothing uses any more are kept before they are removed |
| `parison.blobs.collect-cron` | `0 15 4 * * *` | When unused file contents are removed |

Back the secret key up apart from the database: without it, stored secrets have to be entered again.

## Modules

| Property | Default | What it does |
|---|---|---|
| `parison.modules.directory` | `modules` | The directory module jars are loaded from at start-up, relative to the working directory |
| `parison.modules.disabled` | empty | Module ids to keep installed but not load, comma-separated, for example `core.glazz2d` |

To install or update a module, put its jar in the directory and restart the server.

## History and logs

| Property | Default | What it does |
|---|---|---|
| `parison.history.retention` | `365d` | How long the content history (who changed what, from what to what) is kept |
| `parison.history.max-per-path` | `200` | The most history entries kept per document and property; the newest stay |
| `parison.history.prune-cron` | `0 30 3 * * *` | When the history is pruned |
| `parison.security-log.retention` | `730d` | How long the security log (sign-ins, account changes, access, server settings) is kept |
| `parison.security-log.prune-cron` | `0 45 3 * * *` | When the security log is pruned |

## Limits

| Property | Default | What it does |
|---|---|---|
| `parison.comments.max-per-document` | `20000` | The most comments one document keeps |
| `parison.comments.max-text-per-document` | `16000000` | The most characters all comments of one document hold together |
| `parison.comments.max-attachment-size` | `8MB` | The largest image attached to a comment |
| `parison.documents.parts.max-whole-size` | `48MB` | The most content a document handled as a whole may hold |
| `parison.actions.budget` | `5s` | How long one module action may take |
| `parison.actions.max-body-bytes` | `1048576` | The largest request body of a module action |
| `parison.actions.busy-per-person`, `-per-project`, `-total` | `16`, `32`, `64` | How many module actions may run at once per person, per project and in all |

## Agents

The switches and limits for agents are set in the browser (**Server → Server settings → Agents**); see
[agents.md](agents.md). Configuration only holds:

| Property | Default | What it does |
|---|---|---|
| `parison.agents.registrations-per-hour` | `30` | How many programs one network address may register per hour |
| `parison.agents.pending-sign-ins-per-person` | `10` | How many unanswered agent sign-ins one person may have |
| `parison.agents.pending-sign-in-age` | `1h` | How long an unanswered agent sign-in stays open |

## Sign-in providers

| Property | Default | What it does |
|---|---|---|
| `parison.providers.allow-private-addresses` | `true` | Whether Parison may reach a sign-in provider at a private network address, such as a Keycloak in the studio's network |
| `parison.providers.allow-loopback` | `false` | Whether it may reach one on this machine itself |

## Behind a reverse proxy

Behind a proxy that ends TLS, every request comes from the proxy's address. Let the proxy send `X-Forwarded-For` and
`X-Forwarded-Proto`, and trust them only from the proxy:

```
server.forward-headers-strategy=native
server.tomcat.remoteip.internal-proxies=10\\.0\\.0\\.5
```

`internal-proxies` is a regular expression; its default covers the loopback and private ranges. Never trust the
headers from anywhere else, or anybody can pick their address. Then set the public HTTPS address under
**Server → Server settings → Address**, so invitation links, passkeys and agent sign-ins use it.

The live channel `/api/v1/live` carries the person's login name in its query (`person`), so it shows up in the
proxy's access log; leave this path's query out of the log if names must not be kept there. The proxy must pass
WebSocket upgrades on that path.

## Development

| Property | Default | What it does |
|---|---|---|
| `parison.dev-mode` | `false` | Together with the Spring profile `dev`, serves module UIs from local build folders and reloads them on every rebuild |
| `parison.modules.dev-ui[<module id>]` | none | The local UI build folder of a module in development mode |

For example:

```
java -jar parison-server-0.1.0-exec.jar --spring.profiles.active=dev --parison.dev-mode=true \
  "--parison.modules.dev-ui[acme.quests]=../acme-quests/target/classes/META-INF/parison/ui"
```

[The dev loop](module-ui/dev-loop.md) describes it for module authors.
