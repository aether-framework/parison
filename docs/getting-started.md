# Getting started

This page takes you from a downloaded jar to a team working on its first project.

## 1. Install

You need Java 25. Put the server jar and the module jars you want into one directory:

```
parison/
├── parison-server-0.1.0-exec.jar
└── modules/
    ├── parison-module-translation-0.1.0.jar
    ├── parison-module-map-0.1.0.jar
    └── ...
```

Modules build on each other: Dialogs, Cutscenes, Characters and Story need World, Translation, Characters or Maps.
When in doubt, install all eight. Start the server from that directory:

```
cd parison
java -jar parison-server-0.1.0-exec.jar
```

The server listens on port 8080 and keeps its data below `./data`: the built-in H2 database, the stored files and
the key that encrypts stored secrets. That is enough for a small team on one machine. For a server the team shares
for years, use PostgreSQL and run Parison behind a reverse proxy with HTTPS; [configuration.md](configuration.md)
has both.

**Server → Modules** shows which modules loaded and why one did not.

## 2. Set up the server

Open `http://localhost:8080/` (or the server's address). A fresh server shows **Set up Parison**:

1. Enter your display name, a login name and a password of at least 12 characters.
2. Enter the **address of this server**, the one your team opens. Invitation links start with it. `localhost`
   only works on your own computer; you can change the address later under **Server → Server settings**.
3. Parison shows a **recovery command**. Keep it with your notes about the server: if you ever cannot sign in, it
   prints a one-time link to choose a new password.

   ```
   java -jar parison-server-0.1.0-exec.jar admin reset-link <login name>
   ```

   With the built-in database, stop the server before you run it.

Optional, under **Server**: an email server (so invitations and reset links are emailed instead of copied by hand),
sign-in with an OpenID Connect provider, Microsoft Entra ID or Discord (**Server → Sign-in**), and legal documents
such as a privacy policy (**Server → Legal**). Everyone can add a passkey or a second factor to their own account.

## 3. Create the first project

After setup Parison offers **Set up your first project**:

1. Name the project.
2. Choose what the game is made of: texts, maps, characters, story, dialogs, cutscenes. Each choice turns on its
   module; a module that needs another turns it on too and says so. Some modules create starting documents and tell
   you where they put them.
3. Choose the language the game is written in and the languages it ships in.

You can also **just create it** with its name and turn modules on later on the project's **Modules** page, or
**import an archive** exported from another Parison server.

Projects hold folders and documents in one tree, like a file system. Everyone who opens a document sees who else is
in it, and changes appear live.

## 4. Bring in what you already have

If the game's content already lies in a repository, start a project from it instead: **New project → Bring in files
from a folder**. Choose the folder (the browser packs it itself) or a ZIP. Parison shows what each module recognizes
before anything is created; directories become folders, and files no module reads can be kept as plain files.

For **Tiled maps**, include the whole map directory: maps (`.tmx`), tilesets (`.tsx`), worlds (`.world`) and the
tileset images. The Maps module reads the maps, tilesets and worlds as documents, and the tileset images become files of
the project that the tilesets point to. Exports write Tiled's formats again.

Files uploaded into an existing project (drag them onto a folder, or **Upload files** in its menu) are kept as files,
with a preview for images.

[importing-files.md](importing-files.md) explains every choice of that screen and its limits.

## 5. Invite the team

There is no self-registration. To bring someone in:

1. A server administrator opens **Server → People** and adds the person: name, optionally an email address, and
   optionally a project with a role. **Add and create the link** creates an invitation link. Pass it on, or have it
   emailed if an email server is set up. The person opens it and chooses how to sign in.
2. Project owners and admins add people who already have an account, or who are invited, on the project's
   **Members** page.

Roles in a project:

| Role | May |
|---|---|
| Viewer | Read the project, its modules, members and documents |
| Commenter | Also comment on documents, reply, resolve and reopen comments |
| Editor | Also create, change and delete documents |
| Admin | Also rename the project, turn modules on and off, and manage members other than owners |
| Owner | Also manage owners and delete the project; a project always keeps an owner |

A member's role can be narrowed per module in the project's permissions: only read, or not see a module at all, and
for a translator, change only certain languages. When someone joins, Parison asks them once what they do in the project and sets up their
start page and explorer for it.

## 6. Get the data out

**Export** on a project downloads it as one ZIP: Parison's own data, which another Parison server can import, and
each document in the format you choose for its type, such as CSV or one YAML file per language for translations, or
TMX for maps. A build pipeline fetches the same export with a personal API token (created under **Your account**); the
REST API is described at `/v3/api-docs` on your server.

## Next

- [Configuration](configuration.md): PostgreSQL, the data directory, limits, reverse proxy.
- [AI agents](agents.md): connecting Claude Code, Cursor, claude.ai or ChatGPT.
- [Module UIs](module-ui/README.md): writing a module of your own.
