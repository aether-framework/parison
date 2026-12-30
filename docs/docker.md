# Docker

The image `ghcr.io/aether-framework/parison` holds the Parison server, the modules that ship with it and the Java
runtime, for `linux/amd64` and `linux/arm64`. With the [compose.yaml](../compose.yaml) of this repository it runs
together with PostgreSQL. You need Docker Engine 25 or newer with the Compose plugin.

| Tag | What it is |
|---|---|
| `0.1.0` | Exactly that release |
| `0.1` | The newest release of 0.1; `compose.yaml` runs it by default |
| `latest` | The newest release. Not recommended for a server: it also takes you to the next minor version |

## Start

```bash
mkdir parison && cd parison
curl -fsSLO https://raw.githubusercontent.com/aether-framework/parison/v0.1.1/compose.yaml
curl -fsSL https://raw.githubusercontent.com/aether-framework/parison/v0.1.1/.env.example -o .env
chmod 600 .env
```

Set `POSTGRES_PASSWORD` in `.env`, for example to the output of `openssl rand -hex 32`. Compose refuses to start
without it. Then:

```bash
docker compose up -d --wait
```

Parison answers on `http://localhost:8080/`, **from this machine only**. That is on purpose: a fresh server makes
whoever opens it first its administrator. Set it up before others can reach it. If the server is somewhere else, go
through an SSH tunnel and open `http://localhost:8080/` on your own computer:

```bash
ssh -L 8080:127.0.0.1:8080 you@your-server
```

Enter the address your team will use, not `localhost`, as the **address of this server**. Once the first
administrator exists, the setup is closed for good, and you can open the server to others: with HTTPS
[behind a reverse proxy](#https-with-a-reverse-proxy), or inside a trusted network with `PARISON_BIND=0.0.0.0` in
`.env` and another `docker compose up -d`. Docker opens published ports past firewalls such as `ufw`, so do not rely
on one to hide the port.

### Portainer

Create a stack named `parison` from `compose.yaml` (paste it, or point the stack at this repository) and set
`POSTGRES_PASSWORD` and the other values of `.env.example` as its environment variables. The file names Compose
format 2.4, which the older Compose of Portainer reads as well as today's `docker compose` does. The stack's name is
the Compose project and names the volumes, `parison_data` and `parison_database`.

## Settings

`.env` holds what most servers change:

| Variable | Default | What it does |
|---|---|---|
| `POSTGRES_PASSWORD` | none, required | The database password. PostgreSQL stores it at the first start; changing it here later does not change it there |
| `PARISON_VERSION` | `0.1` | The image tag to run |
| `PARISON_BIND` | `127.0.0.1` | The address of this machine Parison answers on |
| `PARISON_PORT` | `8080` | The port of this machine |
| `PARISON_FORWARD_HEADERS` | `none` | `native` behind a reverse proxy |
| `PARISON_MEMORY` | `2g` | The container's memory limit. The Java heap takes up to 60 % of it |

Every property of [configuration.md](configuration.md) is an environment variable as well. Put such settings, and
everything else you change, into a `compose.override.yaml` beside `compose.yaml`. Compose reads both, and your changes
survive a new `compose.yaml`:

```yaml
services:
  parison:
    environment:
      PARISON_HISTORY_RETENTION: 730d
```

Leave `SERVER_PORT`, `PARISON_DATA_DIRECTORY`, `PARISON_SECRET_KEY_FILE` and `PARISON_MODULES_DIRECTORY` alone; the
image relies on them.

## Where the data is

| Volume | Holds |
|---|---|
| `parison_database` | The PostgreSQL database |
| `parison_data`, at `/opt/parison/data` | Stored files, and `secret.key`, the key that encrypts stored secrets such as the email server's password |

The names come from the Compose project, `parison`: `.env` sets it with `COMPOSE_PROJECT_NAME`, and without that
line Compose takes the name of the folder. Keep it, or Compose starts a new, empty server beside the old volumes.

`docker compose down` keeps both. **`docker compose down --volumes` deletes them.**

The server runs as user and group `10001`. A named volume gets the right owner by itself. If you use a directory of
the host instead, give it to that user first:

```bash
sudo install -d -o 10001 -g 10001 -m 750 /srv/parison/data
```

```yaml
services:
  parison:
    volumes:
      - /srv/parison/data:/opt/parison/data
```

On a host with SELinux, add `:Z` to the end of that line.

## Modules of your own

The official modules are part of the image, in `/opt/parison/modules`, so they always match the server and are
upgraded with it. Add your own module to that directory as a **single file**, in `compose.override.yaml`:

```yaml
services:
  parison:
    volumes:
      - type: bind
        source: ./modules/acme-quests-1.0.0.jar
        target: /opt/parison/modules/acme-quests.jar
        read_only: true
        bind:
          create_host_path: false
```

Then `docker compose up -d`. After you replace a jar, run `docker compose up -d --force-recreate parison`. The file
must be readable for everyone (`chmod 644`). **Server → Modules** shows whether it loaded, and why not.

Do not mount a directory or a volume over `/opt/parison/modules`: it hides the official modules, and a volume would
keep the old ones after an upgrade.

With many modules, an image of your own is easier to keep. Compose builds it from this `compose.override.yaml`; build
it again with `docker compose build --pull` at every upgrade:

```yaml
services:
  parison:
    image: parison-with-our-modules
    build:
      context: .
      dockerfile_inline: |
        FROM ghcr.io/aether-framework/parison:0.1
        COPY --chmod=0644 modules/*.jar /opt/parison/modules/
```

To leave out an official module, set `PARISON_MODULES_DISABLED`, for example to `core.glazz2d`.

## Upgrade

Read the [changelog](../CHANGELOG.md) and [make a backup](#back-up). A new version migrates the stored data when it
starts, and an older version cannot read it afterwards: the way back is the backup.

```bash
docker compose pull
docker compose up -d --wait
```

With the default `PARISON_VERSION` this brings the fixes of 0.1. For the next minor version, change the number in
`.env`, or take the new `compose.yaml`.

`compose.yaml` stays on PostgreSQL 18. Another major version cannot read its files: back up, start with an empty
database volume on the new version, and restore.

## Back up

A backup is the database **and** the data directory. Save the database first: files are stored before the database
mentions them, and unused ones are kept for a day, so every file the saved database needs is still there. Parison can
keep running.

```bash
docker compose exec -T db pg_dump -U parison -Fc parison > parison.dump
docker compose exec -T parison tar -C /opt/parison --exclude=data/tmp -cf - data > parison-data.tar
```

Keep `.env` too. `parison-data.tar` contains `secret.key`, which opens the secrets in the database, so store the two
files apart or encrypt them.

## Restore

Into an empty installation, so on a new machine or after `docker compose down --volumes`, which deletes what is there.
Use the version the backup was made with, or a newer one.

```bash
docker compose up -d --wait db
docker compose exec -T db pg_restore -U parison -d parison --exit-on-error < parison.dump
docker compose run --rm --no-deps -T --entrypoint tar parison -C /opt/parison -xf - < parison-data.tar
docker compose up -d --wait
```

Try it once before you need it.

## If nobody can sign in

Parison shows a recovery command at the end of the setup. Run it inside the container:

```bash
docker compose exec parison java -jar parison-server.jar admin reset-link <login name>
```

It prints a one-time link. The server keeps running. `admin help` lists the other commands.

## Stop

`docker compose stop` and `down` send SIGTERM. The server finishes running requests and jobs and closes the database,
mostly within seconds and in the worst case in about 70. `compose.yaml` allows two minutes (`stop_grace_period`)
before Docker kills the process; keep it. The exit code 143 is the normal end after SIGTERM.

## HTTPS with a reverse proxy

Set up the first administrator first, as described under [Start](#start). Then set `PARISON_FORWARD_HEADERS=native` in
`.env`, so that Parison sees the real addresses of the people and not the proxy's. With it Parison believes the
`X-Forwarded-*` headers of every private address, and Docker's networks are private. Leave `PARISON_BIND` on
`127.0.0.1`, so that nobody gets past the proxy and picks an address.

**Caddy in the same setup** fetches and renews the certificate by itself. The domain has to point to the server, and
ports 80 and 443 have to be open. In `compose.override.yaml`:

```yaml
services:
  caddy:
    image: caddy:2.11-alpine
    restart: unless-stopped
    command: caddy reverse-proxy --from parison.example.com --to parison:8080
    depends_on:
      - parison
    ports:
      - "80:80"
      - "443:443"
    volumes:
      - caddy:/data

volumes:
  caddy:
```

**A proxy that is already there** forwards to `http://127.0.0.1:8080` and has to pass on the `Host` header and
WebSocket upgrades, which live editing needs. For nginx:

```nginx
location / {
    proxy_pass http://127.0.0.1:8080;
    proxy_http_version 1.1;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header Upgrade $http_upgrade;
    proxy_set_header Connection "upgrade";
    client_max_body_size 1100m;
}
```

Finally check the public address under **Server → Server settings → Address**. [configuration.md](configuration.md)
says more about the headers and about names in the proxy's access log.

## Without Compose

For a first try, the image runs alone with the built-in database, which then lies in the data volume too:

```bash
docker run -d --name parison --memory 2g --stop-timeout 120 \
  -p 127.0.0.1:8080:8080 -v parison-data:/opt/parison/data \
  ghcr.io/aether-framework/parison:0.1
```

The built-in database is open in one process only, so stop the server for a backup of the volume and for the recovery
command:

```bash
docker stop parison
docker run --rm -v parison-data:/opt/parison/data ghcr.io/aether-framework/parison:0.1 admin reset-link <login name>
docker start parison
```

## Check the image

The image contains the jars of the GitHub release, unchanged. Its attestation proves that this repository's workflow
built it:

```bash
gh attestation verify oci://ghcr.io/aether-framework/parison:0.1.0 --repo aether-framework/parison
```

## Build the image yourself

The Dockerfile packages jars that are already built. From a source checkout:

```bash
mvn -B clean package -DskipTests
mkdir -p dist
cp parison-server/target/parison-server-*-exec.jar dist/
find parison-core-modules -path '*/target/parison-module-*.jar' -not -path '*-api/target/*' -exec cp {} dist/ \;
docker build -t ghcr.io/aether-framework/parison:local .
scripts/docker-smoke.sh local
```

The last line tries the image with `compose.yaml` in a project of its own and removes it again. To run it, set
`PARISON_VERSION=local` in `.env`.
