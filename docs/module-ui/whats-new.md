# What's new: release notes of a module

When Parison or one of its modules is updated, each person hears once what changed in *their* work: a short page of
news when they enter a project after a feature release, a quiet line on the project's start page otherwise, and the
full changelog one click away. Administrators see everything on Server → Modules, including what needs action.

A module takes part by declaring its releases in Java, in `define`, beside its illustrations. Parison owns every
screen; the module supplies words, pictures and whom each change concerns. Parison declares its own releases through
the very same declaration, so a module's news looks and behaves exactly like Parison's.

This page uses a map editor (`acme.tilemap`), a dialogue editor (`acme.dialogue`) and a characters module
(`acme.npc`) as examples. The compiled examples are in
`parison-examples/src/main/java/de/splatgames/parison/examples/release/ReleaseExamples.java`.

## What a person sees

1. **The page of news** opens when a person lands on a project's start page and at least one *highlight* of a
   release they have not seen concerns them. It shows at most five cards, Parison's first, each with a title, one
   sentence, a picture and "Show me". It never opens over open work, on a deep link into a document, or for a patch
   release. A person can turn it off under Your account.
2. **A quiet line** on the start page names the modules with news the page did not show: when only entries, no
   highlights, concern the person, when they turned the page off, or when they entered the project on a document.
   The page of news counts only its cards as heard, so the line stays for the rest until the changelog was read; with
   news of one module, the line leads to that module's changelog.
3. **The changelog** tells each release as a story: its headline and lead, then what someone must act on, then the
   first highlight across the page with its picture, the other highlights and the features with their pictures beside
   their words on alternating sides, the smaller changes in up to three columns by area, and the fixes as a compact
   list of which eight show and the rest is a press away. Only each owner's newest release is open; older ones show
   their headline and lead and fold the rest. A table of contents stays beside the story on wide screens. In a
   project, what does not concern the person waits under "Also in this version".

A person hears every entry once, on whichever device. What concerns them is decided per project, so an entry heard
in one project is not told again in another, while one that concerns them only in another project waits there.
Someone whose account is newer than your module's running version, and someone who is introduced to a module by a
project's onboarding, hears nothing of the releases before: their history starts with them. Someone who had an
account before the update is told what it brought. The page of news never follows an onboarding in the same visit. A
person who skipped several versions sees one page with the highlights of all of them, not one page per version.

## Declaring a release

```java
module.release("1.0.0")
        .on("2026-11-28")
        .highlight("place-many")
            .title("Place an object on several tiles at once")
            .title("de", "Ein Objekt auf mehrere Kacheln auf einmal setzen")
            .title("ja", "複数のタイルにオブジェクトをまとめて配置")
            .text("Hold Shift and click the tiles; the object lands on each of them.")
            .text("de", "Halte die Umschalttaste gedrückt und klicke die Kacheln an; das Objekt landet auf "
                    + "jeder davon.")
            .text("ja", "Shift を押しながらタイルをクリックすると、それぞれにオブジェクトが置かれます。")
            .illustration("place-objects")
            .screenshot("place-many")
            .forActivities("place-objects")
            .opens(MAP)
        .and()
        .entry(ChangeKind.FIXED, "undo-after-resize")
            .text("Undo after resizing a map restores the tiles at its edge.")
            .text("de", "Rückgängig nach dem Ändern der Kartengröße stellt die Kacheln am Rand wieder her.")
            .text("ja", "マップのサイズ変更後に元に戻すと、端のタイルも元に戻ります。")
            .forDocumentTypes(MAP);
```

- **Highlights** are rare: a feature people use every day. At most three per release, of the kind `NEW` (the default
  of `highlight(id)`) or `IMPROVED`, each with a title (at most 80 characters) and a text. Only a release with a
  highlight can open the page.
- **Entries** are the lines of the changelog, at most 24 per release, typed `NEW`, `IMPROVED`, `FIXED`, `CHANGED`,
  `SECURITY` or `ACTION_NEEDED`. A removal or a deprecation is `CHANGED`, or `ACTION_NEEDED` if someone has to act; a
  closed weakness is `SECURITY`, which administrators always see apart.
- **A patch release** (patch number not zero, such as `1.1.1`) has no highlights. It never opens the page.
- **Versions** are semantic versions, each declared once and never above the module's own version (a `-SNAPSHOT`
  marker aside), so you can write the notes of `1.1.0` while building `1.1.0-SNAPSHOT`. A release is never itself a
  snapshot, and a version, the module's or a release's, has at most 64 characters. At most 64 releases are kept, the
  newest; older ones belong in your repository.
- **Action needed** of a release older than the version a server first ran of your module is never listed as open
  there: that server never had anything to act on.
- **Ids** of highlights and entries are lower-case words with single hyphens, unique in the release.

Keep `define` readable as the history grows: put the releases in a method of their own, such as
`Releases.declare(module)`.

## Telling a release as a story

```java
module.area("painting").name("Painting").name("de", "Malen").name("ja", "描画");

module.release("1.2.0")
        .on("2026-12-12")
        .headline("Maps you paint and furnish together")
        .headline("de", "Karten, die ihr zusammen malt und einrichtet")
        .lead("Every tool of Tiled works on the map now, and objects move as a group.")
        .lead("de", "Jedes Werkzeug von Tiled arbeitet jetzt auf der Karte, und Objekte bewegen sich als "
                + "Gruppe.")
        .highlight("paint-tools")
            .title("Paint with every tool")
            .text("Stamp, erase, fill and draw lines and shapes with Tiled's keys.")
            .illustration("paint-maps")
            .in("painting")
        .and()
        .feature(ChangeKind.NEW, "animate-tiles")
            .title("Animate tiles")
            .text("Give a tile frames, and the map plays it as the game will.")
            .clip("animate-tiles")
            .in("tilesets")
        .and()
        .entry(ChangeKind.NEW, "random-mode")
            .title("Random mode")
            .text("The stamp picks among the selected tiles by their probability.")
            .in("painting")
        .and()
        .entry(ChangeKind.FIXED, "undo-paste")
            .text("Undo after pasting objects takes back the paste alone.");
```

- **Headline and lead** say what the release is about, before anything else: a headline of at most 80 characters and
  one or two sentences of at most 200. Both are optional; without a headline the changelog names the release by your
  module and its version, and `ReleaseCheck.warnings()` names a release with highlights but no headline.
- **Three tiers.** A *highlight* opens the page of news and leads the story. A *feature* (`feature(kind, id)`, at
  most six, `NEW`, `IMPROVED` or `CHANGED`, a title required) is a section of the story with its picture beside its
  words, and never opens the page, so a patch release may have features. An *entry* with a title takes a place in the
  grid of smaller changes; one without a title is a line of the compact list, which suits fixes.
- **Areas** are declared once per module (`area(id)`, at most 16, a name of at most 40 characters) and named by
  changes with `in(id)`. The grid groups by area in your order, the fixes say their area in front, and without areas
  the grid groups by kind.
- **Layout** is Parison's: the first section spans the page and the others alternate. `wide()` is the one hint you
  give, for a picture that needs the width, such as a wide map or the frames of a gesture.

Release notes read best when they are short: a headline of a few words, a lead of one or two sentences, a section's
text of one to three sentences, and one sentence for every smaller change. Put the reader's work first ("Shift adds an
area"), never the code ("Selection model refactored").

## Words

Plain sentences about what people can do now, in the voice of the rest of Parison: no exclamation marks, no
"exciting", no marketing. At most 200 characters per text, no line breaks, never HTML or Markdown; Parison shows the
text as it is. Translate every text into the languages of your module's display name. A missing translation is shown
in your own language and listed as a warning on Server → Modules; to make it fail your build, assert it in a test:

```java
final ReleaseCheck releases = ModuleTester.of(TilemapModule.class).releases()
        .assertTranslated("de", "ja");
final List<ReleaseEntry> forPainters = releases.concerning("paint-maps");
```

`ModuleTester.releases()` fails on every release or screenshot the server would leave out, and `concerning(...)`
tells you what a person who does those activities would read.

## Whom a change concerns

An entry names its audience; a person sees it when any of them fits, in a project where your module is turned on:

| Declaration | Who sees it |
|---|---|
| `forActivities("paint-maps")` | People who chose one of these activities. Most entries should name activities. |
| `forDocumentTypes(MAP)` | People whose activities have this type as an area, or whose project holds a document of it. |
| `forAdministrators()` | The server's administrators, on Server → Modules; never on a project's page of news. |
| `forEveryone()` | Everyone in the project, viewers included. It stands alone. |
| nothing | Everyone who chose any of your activities (everyone in the project if you declare none), but no viewer. |

A viewer only reads a project, so they hear nothing but entries for everyone. A person who never chose activities in
a project counts as doing all of them. An `ACTION_NEEDED` entry always names an audience, and a highlight concerns
someone besides administrators.

The dialogue editor's export changed, so administrators have to update the engine's import, and everyone reads that a
state was renamed:

```java
module.release("1.0.0")
        .entry(ChangeKind.ACTION_NEEDED, "yaml-choices")
            .text("YAML exports write the choices of a line as a list below it. Update the engine's import.")
            .text("de", "YAML-Exporte schreiben die Antworten einer Zeile als Liste darunter. Passe den "
                    + "Import der Engine an.")
            .text("ja", "YAML の書き出しでは、行の選択肢がその下にリストとして書かれます。エンジンの読み込みを更新してください。")
            .forAdministrators()
            .forActivities("write-dialogue")
            .documentation("https://docs.example.com/dialogue/yaml-choices")
        .and()
        .entry(ChangeKind.CHANGED, "unchecked-lines")
            .text("Lines that were called Draft are called Unchecked now.")
            .text("de", "Zeilen, die Entwurf hießen, heißen jetzt Ungeprüft.")
            .text("ja", "「下書き」だった行は「未確認」と呼ばれるようになりました。")
            .forEveryone();
```

Every `ACTION_NEEDED` entry stays on Server → Modules until an administrator marks it done. You never need to write a
note that documents are converted: Parison derives it from your document types' data versions.

## Where it leads

- `opens(MAP)` or `opensPlace("cast-list")`: "Show me" opens the document of that type the project changed last, or
  one of your module's places by name. Places are declared in your browser code, so the server checks only the name's
  form; where your interface has no such place for the person's role, or the project holds no document of the type,
  Parison offers no "Show me".
- `opens(ParisonPlace.PROJECT_LANGUAGES)`: "Show me" opens one of Parison's own places, when your change lives on one
  of Parison's pages. Parison's own notes name them the same way, so a module's "Show me" into Parison behaves exactly
  like Parison's.
- `documentation(url)`: up to three plain links to your own documentation. Each is an absolute `https` address with a
  host, without user name or password, at most 300 printable ASCII characters (write a host in other scripts in its
  `xn--` form). Only the form is checked, never whether it can be reached, because a server is often offline; Parison
  shows the host beside the link, opens it in a new tab without a referrer, and never fetches a preview.

### Parison's places

| `ParisonPlace` | Opens | Who is offered it |
|---|---|---|
| `PROJECT_START`, `PROJECT_MODULES`, `PROJECT_MEMBERS`, `PROJECT_LANGUAGES`, `PROJECT_EXPORT`, `PROJECT_SETTINGS`, `HOW_I_WORK` | the project's start page and its places, in the project the person is in | everyone in a project; nobody in the changelog read outside one |
| `ACCOUNT`, `ORGANIZATIONS` | Your account, the organizations | everyone |
| `SERVER_MODULES`, `SERVER_PEOPLE`, `SERVER_SIGN_IN`, `SERVER_SECURITY_LOG`, `SERVER_SETTINGS` | the server's pages | administrators only |

A server's place belongs to an entry for administrators: an entry that opens one names `forAdministrators()` in its
audience, or its release is left out with a warning on Server → Modules, and `ModuleTester.releases()` fails. Where a
person cannot open a place, Parison offers no "Show me" and shows the entry without it.

The dialogue editor (`acme.dialogue`) gave each line a column per project language, and lists its export changes on
the server's page of modules:

```java
module.release("0.9.0")
        .entry(ChangeKind.NEW, "line-languages")
            .text("Each line has a column per project language. Add a language to the project and its "
                    + "column appears.")
            .text("de", "Jede Zeile hat eine Spalte pro Projektsprache. Füge dem Projekt eine Sprache hinzu, "
                    + "und ihre Spalte erscheint.")
            .text("ja", "各セリフには、プロジェクトの言語ごとに列があります。言語を追加すると、その列が表示されます。")
            .forActivities("write-dialogue")
            .opens(ParisonPlace.PROJECT_LANGUAGES)
        .and()
        .entry(ChangeKind.NEW, "export-notes")
            .text("Server, Modules lists what each update of the dialogue editor changed in its export.")
            .text("de", "Server, Module zeigt, was jedes Update des Dialogeditors an seinem Export geändert "
                    + "hat.")
            .text("ja", "「サーバー」の「モジュール」に、ダイアログエディターの更新ごとの書き出しの変更が表示されます。")
            .forAdministrators()
            .opens(ParisonPlace.SERVER_MODULES);
```

A writer reads the first entry with "Show me" leading to the project's languages; the administrator reads the second
on Server → Modules with "Show me" leading there. Had the second entry named no audience, or `forEveryone()`, the
release would be left out:

```text
The release 0.9.0 is left out: entry export-notes: it opens ParisonPlace.SERVER_MODULES, a place of the server that
only administrators can open; add forAdministrators() to the audience or open another place
```

The server sends the target as `{"kind": "parisonPlace", "name": "project-languages"}`, beside `documentType` and
`place` for your own document types and places.

## Pictures

A highlight or feature shows one picture: its live demo where it can run, else its clip, its frames, a screenshot where
one fits, else its illustration.

**Illustrations and scenes** are the ones you already declare for onboarding (`module.illustration(...)`, see
[Onboarding](onboarding.md)); a module declares at most 64. The NPC module's feature release shows the scene its
activity already has, and links the documentation of its export column (`NpcReleases` in the module, with a patch
release before it):

```java
module.release("1.0.0")
        .on("2026-11-28")
        .highlight("speaker-links")
            .title("Link a line to its speaker")
            .title("de", "Eine Zeile mit ihrem Sprecher verbinden")
            .title("ja", "セリフを話者と結び付ける")
            .text("Pick the character who says a line. Characters no line is linked to yet wait under "
                    + "Without a speaker.")
            .text("de", "…").text("ja", "…")
            .illustration(KEEP_CAST)
            .demo(LINK_SPEAKER)
            .forActivities(KEEP_CAST)
            .opens(CAST)
        .and()
        .entry(ChangeKind.NEW, "speaker-column")
            .text("CSV exports of translation tables have a column with the character who says each line.")
            .text("de", "…").text("ja", "…")
            .forActivities(KEEP_CAST)
            .forAdministrators()
            .documentation("https://docs.example.com/characters/speaker-column");
```

On the page of news one scene or demo plays at a time: the card under the pointer or the keyboard focus, else the
first card with one; the page's pause control stops it, and with reduced motion every picture shows its still frame,
as does a live demo whose card is scrolled out of sight.
Your picture takes your module's identity color, as on onboarding's cards.

**Live demos** are your real view at work on the card: `demo(name)` names one of your contributions to
`shell/demo@1`, the same demos your activities name ([Onboarding](onboarding.md#live-demos-the-real-view-at-work)
has the contract, the script and `renderDemo`). Only a highlight plays one, and it keeps its illustration, which is
required with a demo: it shows in the changelog read outside a project, while your module is not enabled in the
project, and whenever the demo cannot run. A demo goes before a screenshot, because it is in the reader's language
and theme. Parison's own highlights play demos of its real screens the same way, such as the real "Add a passkey" of
Your account opening its naming step.

**Screenshots** show the real place where a feature lives:

```java
module.screenshot("place-many")
        .alt("The map editor with one barrel placed on three tiles")
        .alt("de", "Der Karteneditor mit einem Fass auf drei Kacheln")
        .alt("ja", "3つのタイルに同じ樽を置いたマップエディター")
        .dark()
        .languages("de");
```

Put the files into `src/main/resources/META-INF/parison/screenshots/`:

| File | Variant |
|---|---|
| `place-many.png` | light theme, your own language; always required |
| `place-many.dark.png` | dark theme, required with `.dark()` |
| `place-many.de.png`, `place-many.de.dark.png` | German, required for each tag of `.languages(...)` |

Each file may be `.png` or `.webp`, never both. The rules, checked by the file's content and not its name:

- **16:10**, every screenshot, so the cards line up: 1440 × 900, 2000 × 1250 or 2880 × 1800 (the height may be off by
  one pixel for rounding). Between 1200 and 2880 pixels wide; at twice the size a card shows it, it stays sharp on
  high-density screens.
- Every variant has the size of the first file.
- At most 1 MiB per file and 16 MiB for all screenshots of a module; Parison keeps them in memory to serve them.
- A still picture: animated PNG and animated WebP are refused. Metadata is passed over, not removed: keep personal
  data out of the files.
- An alternative text is required: a sentence that says what the picture shows, never a file name, and not the
  highlight's title again.
- At most 32 screenshots, each in at most 8 languages besides your own.

Parison picks the person's language first, then your own language (usually English), and within it the person's
theme, else the light one. Text in a screenshot is never translated, which is why languages are variants; a screenshot
without a German variant shows German readers the English picture, and only a highlight without a usable screenshot
shows its illustration. Use the default theme, legible text and no desktop, browser frame or personal data. A card
shows the picture at about 300 to 500 pixels wide, so crop to the place that changed instead of capturing the whole
window: what the alternative text describes should be readable at that size.

**Clips** show a gesture at work, such as a tile's animation playing, in a short silent video:

```java
module.clip("animate-tiles")
        .alt("The beach tileset; a water tile gets two frames and plays")
        .transcript("The pointer chooses the water tile, adds tiles 98 and 99 as frames of 100 ms and presses "
                + "Play; the water in the sheet moves.")
        .dark()
        .languages("de");
```

Put the files into `src/main/resources/META-INF/parison/clips/`: `animate-tiles.webm` or `animate-tiles.mp4`, and
its poster `animate-tiles.poster.webp` or `.png`, the still shown before it plays, with the variants of a screenshot
(`animate-tiles.dark.webm`, `animate-tiles.de.webm`, each with its own poster). The rules, checked by the file's
headers when the server loads your jar:

- **One video track and no sound at all**: a WebM of VP8, VP9 or AV1, or an MP4 of H.264 or AV1. A file with an audio
  track is refused, so nothing in the news ever plays sound.
- **16:10**, 1280 to 1920 pixels wide, every variant the size of the first; the poster follows the rules of a
  screenshot.
- **At most 20 seconds** and 6 MiB per file, 48 MiB for all clips of a module, posters included. The duration must be
  written into the file; some recorders leave it out.
- An alternative text and a **transcript** are required: what the clip shows, and what happens in it step by step,
  each at most 200 characters, so keep a clip to one gesture.

Parison plays a clip muted and in a loop while it is the first moving picture in view, one at a time, with a pause
control on it. With reduced motion asked for, or on a connection that saves data, it shows the poster and plays only
when the person presses Play, which names the file's size. The transcript sits under the clip for everyone and is its
description for a screen reader.

**Frames** walk through a gesture step by step, at the reader's own pace: two to six of your screenshots, each with a
caption of at most 60 characters.

```java
module.screenshot("place-object-1").alt("The Layers panel with the object layer chosen");
module.screenshot("place-object-2").alt("A rectangle drawn on the object layer of the inn");
module.frames("place-object")
        .frame("place-object-1").caption("Choose the object layer").caption("de", "Wähle die Objektebene").and()
        .frame("place-object-2").caption("Drag out a rectangle").caption("de", "Ziehe ein Rechteck auf").and();
```

A highlight or feature names at most one of a clip and frames. Parison shows the first of its pictures that can be
shown: the live demo, the clip, the frames, the screenshot, the illustration. Animated GIF, PNG and WebP stay refused:
clips and frames show motion with a pause control.

**Recording.** Parison's own modules record their screenshots and clips with
`node parison-web/scripts/record-release-media.mjs`: it starts a server with a demo project of generated tiles,
drives the real interface in a headless Chromium in every language and theme, and encodes clips with Chromium's own
recorder, so neither ffmpeg nor any other tool is needed. Use it as a model for your module's media.

## When a declaration is wrong

A mistake in a release never stops your module from loading. A release that breaks a rule is left out, with the reason
among your module's warnings on Server → Modules; so is a screenshot, clip, frame sequence or area whose declaration
or files break one, and a release that names one left out at declaration. A screenshot whose files are refused when the server loads the
jar leaves its highlights with their illustration. `ModuleTester.releases()` fails on all of these, so your build
catches them first.

## Parison's own releases

Parison declares its releases in the server with the same specification, under the owner `shell`, and its pictures are
files on the server's class path in the same directories. Its entries name `forEveryone()`, `forAdministrators()` or no
audience, and its "Show me" names one of Parison's own places with the same `opens(ParisonPlace...)` a module uses,
such as `ParisonPlace.SERVER_SIGN_IN` on an entry for administrators or `ParisonPlace.HOW_I_WORK`. It has no places of
a module, so `opensPlace(name)` leaves its release out.
