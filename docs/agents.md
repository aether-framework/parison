# AI agents

Parison is an MCP server (Model Context Protocol). An AI program such as Claude Code, Cursor, claude.ai or ChatGPT
can connect to it, read a project and work in it on behalf of one person: never with more rights than that person,
only where that person allowed it, and with everything it does recorded under its own name and the person's.

## Switching agents on

Agents are off after installation. An administrator switches them on under **Server → Server settings → Agents**
("People may connect agents"). The same section decides:

- whether **connection keys** work (keys for scripts and CI that cannot open a browser);
- whether programs may **register themselves** the first time they connect (Claude, ChatGPT and Cursor do); at most
  30 registrations per hour from one network address, set with `parison.agents.registrations-per-hour`;
- **where a sign-in may return**: by default `https://claude.ai/api/mcp/auth_callback`,
  `https://chatgpt.com/connector_platform_oauth_redirect`, `https://www.cursor.com/agents/mcp/oauth/callback` and any
  port on `http://127.0.0.1` and `http://localhost`;
- the limits per connection: 120 calls a minute, 2,000 stored or suggested edits an hour, 100,000 characters per
  tool result, keys that work 90 days, and connections that expire after 90 days without a call (the person is told
  by email before).

**Server → Agents** lists every agent on the server, for whom it works and how much it did, and lets an administrator
revoke one.

### Which programs can reach the server

Programs on a computer (Claude Code, Cursor) connect to whatever address they are given, a local one included.
Hosted clients such as claude.ai and ChatGPT reach Parison only at a public HTTPS address: put the server behind a
reverse proxy that ends TLS, set that address as the server's address under **Server → Server settings**, and let the
proxy forward `X-Forwarded-For` and `X-Forwarded-Proto` (see [configuration.md](configuration.md#behind-a-reverse-proxy)).

## Connecting an agent

Each person connects their own agents on **Your account → Agents** (`/account/agents`). The page shows the address to
give the program, `<server address>/mcp`, and for Claude Code the command to paste:

```
claude mcp add --transport http parison https://parison.example.com/mcp
```

The program opens Parison in the browser. You see which program asks (by the name it gives itself, which Parison
cannot check) and where the sign-in returns to, and you choose:

- **Where it may work**: the projects, and per project and content area what it may do: nothing, read, read, add
  and comment, or read, add, comment and change. Deleting is a separate permission. An area can be narrowed further,
  for example the Translation module to some languages. It never gets more than you have: whatever you lose access
  to, it loses too.
- **How its changes land**:
  - *Store everything it may change*: its changes land at once, like a teammate's;
  - *Choose per content area*: per area, its changes land or wait for someone to accept them;
  - *Suggest changes to what exists*: new things land at once; changing or deleting what exists waits as a
    suggestion;
  - *Suggest everything*: nothing changes until someone accepts.

  Comments are never suggestions; they land at once in every mode, where the agent may comment. Deleting waits as a suggestion in every mode but the first. The agent itself can always choose to suggest instead.
- **How it appears**: as its own participant ("Claude (for Alex)") or as you with a badge ("Alex (via Claude)").

Changing how its changes land or where it may work later asks you to confirm it is you.

For a program that cannot open a browser, create a **connection key** on the agent's settings. The key is shown once
and is sent as `Authorization: Bearer <key>`; it carries that agent's rights and history and can be revoked on its
own.

## Suggestions

What an agent suggests waits in the project's **Suggestions** list until someone with the rights to make the change
accepts or rejects it. Nothing changes before. An agent can read its own suggestions and withdraw them.

A project's owners set in the project's permissions, section **Agents**, what holds for every agent in the project,
whatever its person allowed: which actions agents may take there (read, add, change, delete, comment) and how strict
their changes land, up to "Agents only suggest". A connection in a looser mode then works in the project's. The project's **Agents** page shows
which members' agents work in it.

## Taking it back

On **Your account → Agents** each agent shows what it did. **Undo its work** takes back its last run, today or
everything since it was connected; what someone changed since stays as it is, and the undo itself lands in the
history. **Revoke** stops it at its next call, ends its keys, and can at the same time undo its work and reject its
open suggestions.

## What an agent can do in 0.1.0

The tools an agent sees depend on the modules enabled in the project and on what its person allowed; reading tools
are always available where it may read.

| Area | Tools |
|---|---|
| Parison | `projects_read`, `documents_read`, `document_read`, `document_parts_read`, `document_history_read`, `document_values_change`, `document_create`, `document_template_read`, `document_texts_change`, `folders_read`, `documents_move`, `document_rename`, `documents_trash`, `documents_restore`, `folder_create`, `folder_rename`, `folder_move`, `folders_trash`, `folders_restore`, `problems_read`, `suggestions_read`, `suggestions_withdraw`, `agent_calls_read`, `agent_work_undo`, `comments_read`, `comment_add`, `comment_resolve`, `comment_delete` |
| Translation | `translation__strings_read`, `translation__document_texts_read`, `translation__strings_add`, `translation__translations_add`, `translation__translations_change`, `translation__translations_review`; prompts "Translate what is left" and "Proofread a language" |
| Maps | `map__maps_list`, `map__map_read`, `map__cells_read`, `map__objects_read`, `map__cells_paint`, `map__cells_erase`, `map__objects_add`, `map__objects_change`, `map__objects_remove`, `map__layer_add`, `map__layers_change`, `map__layer_remove`, `map__problems_list`, `map__route_find`; prompt "Check this map" |
| World | `world__state_read`, `world__declarations_change` |
| Characters | `npc__characters_read`, `npc__character_add`, `npc__character_change`, `npc__schedule_read`; prompt "Review a character" |
| Story | `story__story_read`, `story__points_read`, `story__points_add`, `story__points_move`, `story__arc_change` |
| Dialogs | `dialog__dialog_read`, `dialog__nodes_add`, `dialog__nodes_move`, `dialog__nodes_remove` |
| Cutscenes | `cutscene__scenes_read`, `cutscene__scene_steps_add`, `cutscene__scene_steps_remove`, `cutscene__scene_steps_move` |
| Glazz2D | `glazz2d__layer_roles_read`, `glazz2d__contract_problems_read`, `glazz2d__world_export_read` |

`document_values_change` changes values of any document a module describes, within the agent's rights.
`document_create` makes a new document where the agent may add one, through the module's own creation path where it
has one; `document_template_read` shows what a new document of a type starts with. `document_texts_change` writes the
texts a document keeps in translation tables, such as a character's name or a dialog's lines, and
`translation__document_texts_read` lists them. All changes of one call are applied together or not at all. The very
first text of a module creates its translation table, so it goes in a call of its own. An agent builds a dialog
node by node: `dialog__dialog_read` shows its nodes, places and text slots, the node tools add, move and remove lines,
choices, answers, conditions, jumps and ends by the editor's rules, and the words go in with `document_texts_change`. Every
new node gets an id of its own; an id the agent gives names it only within its call. When an agent's changes are kept as
suggestions, the dialog keeps the version the agent read until a person takes them, so the agent builds a whole part of
a dialog in one call.

The folder tools do what the explorer does, under the same rules. `folders_read` lists the folders the agent sees
and where it may change things. `documents_move` moves documents and files into a folder or to the top level,
`document_rename` renames a document, `documents_trash` moves documents and files to the trash and
`documents_restore` brings them back; `folder_create`, `folder_rename`, `folder_move`, `folders_trash` and
`folders_restore` do the same for folders, which go to the trash and come back with everything in them. The trash
keeps a deletion for one day: within that day a restore undoes the person's own deletion whole, as the explorer's undo
does; after it, the deletion can no longer be brought back, and the next deletion in Parison removes it for good. A
restore that would move documents back into a folder, after a deletion that kept them, needs the right to change
each of them directly, and a restore also brings back documents of types that a module otherwise changes only through
its own tools, since it puts back what was there. Such a restore never undoes what was changed since: a
document, folder or file renamed after the deletion moves back with its new name and is listed under `kept`, and one
moved elsewhere stays there and is counted under `stayedElsewhere`. Only what the agent sees is listed or counted
there; what lies outside its reach, or went to the trash since, is counted under `notListed` without names. Trashing or restoring counts every folder, document and file it
takes against the agent's hourly limit of changes. A character's texts are set aside with it and come back with it. Moving, renaming and trashing
documents can wait for review as suggestions; folders and files cannot, so these calls are refused where the
agent's settings make them wait. Documents of a type that a module changes only through its own tools are
refused; a name already taken in the folder, a folder the agent cannot see or change, and a move of a
folder into itself are refused, and all entries of one call move together or not at all. `agent_work_undo` takes
back the agent's moves, renames and trashing of documents, and brings back what it trashed with `folders_trash`,
folders included; folders it created, renamed or moved stay as they are, since the undo works document by document.

`comments_read` reads the comment threads of a document, or lists which documents of a project have any.
`comment_add` writes a comment or a reply for the agent's person where the agent may comment; everyone sees it in
the comment panel as "Aiko (via Claude)", or as "Claude (for Aiko)" when the agent appears as its own participant.
Comments are never suggestions: they land at once in every mode, wherever the agent may comment. An agent deletes only
the comments it wrote itself, and resolves only threads it started in which nobody else wrote; once someone answers,
the thread is theirs to resolve, and the agent reopens only a thread it resolved itself. Once the person rewrites a
comment it is theirs. `agent_work_undo` is **Undo its work** from the account page for the agent itself: it first
shows what would go back, then runs that with the preview's token, only for the agent's own work and only where it may
still take every step directly. Sending a created document to the trash needs the delete right, bringing back a
deleted one the add or delete right, a move back the change right in both folders, and in a mode where such a change
waits as a suggestion the undo does not run. Documents the agent may no longer read are only counted, never named.
The undo leaves the agent's comments alone; `comment_delete` takes them back.

Modules written by others can add tools of their own. A new writing tool waits until the person allows it, unless
they ticked "Writing tools that modules add later work at once"; new reading tools work at once.
