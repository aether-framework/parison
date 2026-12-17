# The story module and what it offers your module

The Story module (`core.story`, `parison-core-modules/parison-module-story`) helps a person find the story of their
game one question at a time: a premise, a shape with parts, the moments that happen, the characters with their arcs,
threads and flags. It asks and keeps what the person writes; it never writes the story for them. This page is for
the author of a module that works next to it, such as a cutscene or dialog editor, and for anyone who reads the module
as an example of the guide's parts at work.

## What a project holds

| Document type | What it is | One per project? |
|---|---|---|
| `story` | The premise, the chosen shape with its parts and answers, threads and the people in the story | yes |
| `point` | One moment: a title, a summary, its part, threads, people, the flags it sets and needs, how settled it is, notes, and the documents that bring it into the game | no |
| `arc` | How one character changes over the story | no, one per character |

The types and their content records live in the API module `parison-module-story-api`, in `StoryApi`:
`StoryApi.STORY`, `StoryApi.POINT` and `StoryApi.ARC`. A moment refers to the documents that bring it into the game
as `PointTarget`s under the reference kind `StoryApi.POINT_KIND`, so a cutscene that plays a moment is tracked like
any other reference.

## Reading the story from your module

Depend on `parison-module-story-api` and ask for the service where your module runs:

```java
final List<PointReading> points = context.services().find(StoryApi.STORY_SERVICE)
        .map(story -> story.servedBy(DocumentRef.of(conversation.id())))
        .orElse(List.of());
```

`StoryService` answers for the person your code runs for. A document they may not read is in no list, count or name,
and names of characters and keys of flags come from their own modules with the same rights. The service reads the
documents once, on its first call, and only reads; it never changes the story. Besides `servedBy` it gives the whole
`reading()`, `points()`, one `point(ref)` and the `findings()`: things the person may want to look at, such as a flag
one moment needs and no moment sets, or a thread with one moment so far. Each finding names its document and the place
inside it, so your view can link to it.

## Agents

The module gives the project's agents two tools, both declared in `StoryAgent`:

| Tool | What it returns |
|---|---|
| `story_read` | Counts, the premise, the parts of the shape with their questions and answers, threads, people with their arcs, flags, the ids of the moments in story order, and hints. Lists are paged with `only`, `skip` and `limit`; `thread`, `part`, `person` and `flag` narrow the ids. |
| `points_read` | Up to 50 moments by the ids `story_read` lists: what happens, who is there, flags, how settled they are, notes and the documents that bring them into the game. |

Both only read, are idempotent and answer with the rights of the person the agent works for. There is no tool that
writes a story or a moment, on purpose: the story is the person's. An agent can read it to help with a cutscene or a
dialog, and the person decides what goes into the story.

## What the person sees besides the questions

These parts show how the module keeps to its promise. Your module can follow the same pattern.

- **Status.** A tab that answers "Where does the story stand?": how many moments are just an idea, worked out or
  settled, which parts of the shape are answered, open or put off, what is left loose (the same findings the service
  gives, as sentences with a way to the moment), and which moments nobody changed for 14 days or more. It counts and
  reports; it never rates what is written. The code is in `src/main/web/src/status/`, with the counting kept apart
  from the view in `status.ts` so it can be tested without a browser.
- **Example.** A tab with a short, finished sample story for a diving game, built on the backbone shape from the
  module's catalog, in English, German and Japanese. Nothing of it is in a project until the person presses "Copy into
  my story". Then its moments are added after the person's last moment, each in the person's part of the same shape
  key if there is one, as "Just an idea"; the answers, the shape and the other moments stay as they are. Each copy is a
  new set with new ids, and a copy whose answer got lost is sent again with the same ids, so it never arrives twice.
  Someone who may only read sees the sample and why there is nothing to copy with. The code is in
  `src/main/web/src/example/`.
- **Read-only.** A person who may only read sees the sentence that says so once, at the top of the page, and every
  field read-only; nothing to press for writing.

## What's new

`StoryReleases` declares the module's release notes in Java with the API from [What's new](whats-new.md): the areas
of the module, a headline, a highlight, the features that come with the release and smaller entries, all in English,
German and Japanese. `StoryReleasesTest` shows how to test them with `ModuleTester.of(StoryModule.class).releases()`
and `assertTranslated("de", "ja")`, so a missing translation fails the build and not a person's first look.

## Testing next to the story

The module's own tests show the patterns from [Testing views](testing.md) on a module with several document types:

- `src/main/web/src/testing/pointActions.ts` answers the module's actions on the fake host the way the server does:
  a moment id is made at most once, ranks are stored, and a test can let a request be refused or lose its answer.
- `src/main/web/src/example/ExampleStory.test.tsx` checks that nothing is made before a copy, that two copies make two
  sets, and that a lost answer does not make a second set.
- `src/main/web/src/status/status.test.ts` checks with seeded random stories that the counts always add up to the
  moments.
