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

/**
 * The comments panel in the map's dock: the composer, a search, the open threads, then the resolved ones folded away.
 *
 * @remarks
 * Every open thread is listed, oldest first, so a reviewer works through them all, not only the newest; a search
 * narrows the list to the threads that mention some words, and long lists come in pages. A thread leads with where it
 * is (its layer and its marks, counted), then what it says, the view it was seen in, its images, and its actions. The
 * list is one stop of the Tab key: the arrow keys move between threads, and Tab reaches the actions of the one in
 * focus. A thread opened from the map, or just posted, is brought into view and focused.
 *
 * Every thread is drawn by a memoized item that receives plain values and stable actions, so a change of one thread,
 * or the focus moving, renders that thread, not hundreds.
 *
 * @packageDocumentation
 */

import { actorName, COMMENT_MAX_IMAGES, COMMENT_MAX_LENGTH, useConfirm, useDraft, useDraftPlaces, useLanguage, useLeftDraft, useLeftPlaces } from "@parison/module-sdk";
import type { CommentEntry, CommentThread, FieldDraft } from "@parison/module-sdk";
import { absoluteTime, Avatar, Button, Checkbox, DropdownMenu, IconButton, Input, Label, Loading, relativeTime, Textarea } from "@parison/ui";
import { CircleCheck, Crosshair, History, ImagePlus, Layers, MessageSquareText, MoreHorizontal, RotateCcw, Search, Undo2, X } from "lucide-react";
import { memo, useCallback, useEffect, useId, useLayoutEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import type { KeyboardEvent as ReactKeyboardEvent, ReactElement } from "react";

import { walkLayers } from "../model/head.ts";
import { messages } from "../messages.ts";
import { KeptDraftItem } from "../view/inspector/keptDrafts.tsx";
import { useMapView } from "../view/context.ts";
import { foldPlace } from "../view/places/places.ts";
import { readRegion } from "./region.ts";
import type { CommentRegion } from "./region.ts";
import { useMapComments } from "./useMapComments.tsx";
import type { MapComments, RestoreNote } from "./useMapComments.tsx";

/** How many threads of a kind the list shows before "Show more". */
const PAGE = 50;

/** The actions a thread item calls, stable for the life of the panel. */
interface ThreadActions {
  /**
   * Looks at a thread.
   *
   * @param threadId - the thread
   */
  readonly focus: (threadId: string) => void;
  /**
   * Shows a thread's marks.
   *
   * @param thread - the thread
   */
  readonly show: (thread: CommentThread<CommentRegion>) => void;
  /**
   * Brings back the view a thread was written in.
   *
   * @param thread - the thread
   */
  readonly showAsItWas: (thread: CommentThread<CommentRegion>) => void;
  /** Goes back to the view before the last "show as it was". */
  readonly back: () => void;
  /**
   * Resolves or reopens a thread.
   *
   * @param thread - the thread
   * @returns once the server answered
   */
  readonly toggle: (thread: CommentThread<CommentRegion>) => Promise<unknown>;
  /**
   * Replies to a thread.
   *
   * @param threadId - the thread
   * @param body - the text
   * @returns once the server answered
   */
  readonly reply: (threadId: string, body: string) => Promise<unknown>;
  /**
   * Changes the text of one's own comment.
   *
   * @param threadId - the thread
   * @param commentId - the comment
   * @param body - the new text
   * @returns once the server answered
   */
  readonly edit: (threadId: string, commentId: string, body: string) => Promise<unknown>;
  /**
   * Deletes a comment.
   *
   * @param threadId - the thread
   * @param commentId - the comment
   * @returns once the server answered
   */
  readonly remove: (threadId: string, commentId: string) => Promise<unknown>;
}

/**
 * The comments panel.
 *
 * @returns the panel
 */
export function CommentsPanel(): ReactElement {
  const t = messages.useT();
  const comments = useMapComments();
  if (comments === null) {
    return <p className="px-3 py-4 text-ui text-text-secondary">{t("comments.panel.unavailable")}</p>;
  }
  return <Panel comments={comments} />;
}

/**
 * Tells whether a thread mentions some words: in a comment, an author's name, or where it is.
 *
 * @param thread - the thread
 * @param place - where it is, in words
 * @param wanted - the folded words
 * @returns whether it mentions them in a text, its place, or the name of a person or of the agent that wrote for them
 */
function mentions(thread: CommentThread<CommentRegion>, place: string, wanted: string): boolean {
  if (foldPlace(place).includes(wanted)) {
    return true;
  }
  return thread.comments.some(
    (entry) =>
      foldPlace(entry.body).includes(wanted) ||
      (entry.author !== null && (foldPlace(entry.author.displayName).includes(wanted) || (entry.author.agent !== undefined && foldPlace(entry.author.agent.name).includes(wanted)))),
  );
}

/**
 * The panel once the comments are there.
 *
 * @param props - the map's comments
 * @returns the panel
 */
function Panel({ comments }: { readonly comments: MapComments }): ReactElement {
  const t = messages.useT();
  const { view } = comments;
  const headingId = useId();
  const hintId = useId();
  const listRef = useRef<HTMLDivElement | null>(null);
  const [query, setQuery] = useState("");
  const [openPage, setOpenPage] = useState(PAGE);
  const [resolvedPage, setResolvedPage] = useState(PAGE);
  const [resolvedShown, setResolvedShown] = useState(false);
  const [active, setActive] = useState<string | null>(null);

  // The items get stable actions that call the latest comments, so a change elsewhere does not render them again.
  const latest = useRef(comments);
  useLayoutEffect(() => {
    latest.current = comments;
  });
  const actions = useMemo<ThreadActions>(
    () => ({
      focus: (threadId) => latest.current.focus(threadId),
      show: (thread) => latest.current.show(thread),
      showAsItWas: (thread) => latest.current.showAsItWas(thread),
      back: () => latest.current.back?.(),
      toggle: (thread) => (thread.resolved ? latest.current.view.reopen(thread.id) : latest.current.view.resolve(thread.id)),
      reply: (threadId, body) => latest.current.view.reply(threadId, { body }),
      edit: (threadId, commentId, body) => latest.current.view.edit(threadId, commentId, { body }),
      remove: (threadId, commentId) => latest.current.view.remove(threadId, commentId),
    }),
    [],
  );

  const { placeOf, seenIn, describeMarks } = comments;
  const places = useMemo(() => {
    const out = new Map<string, { readonly place: string; readonly layered: boolean; readonly seen: string | null; readonly words: string }>();
    for (const thread of view.threads) {
      const region = thread.anchor === null ? null : readRegion(thread.anchor);
      out.set(thread.id, {
        place: region === null ? t("comments.composer.whole") : placeOf(region),
        layered: region?.layer !== undefined,
        seen: region === null ? null : seenIn(region),
        words: region === null ? "" : describeMarks(region.marks),
      });
    }
    return out;
  }, [view.threads, placeOf, seenIn, describeMarks, t]);
  const wanted = foldPlace(query.trim());
  const matching = useMemo(
    () => (wanted === "" ? view.threads : view.threads.filter((thread) => mentions(thread, places.get(thread.id)?.place ?? "", wanted))),
    [view.threads, places, wanted],
  );
  const open = useMemo(() => matching.filter((thread) => !thread.resolved), [matching]);
  const resolved = useMemo(() => matching.filter((thread) => thread.resolved), [matching]);

  // A thread opened from the map or just posted is shown whatever the search and the pages: the state follows a new
  // request while rendering, and an effect then brings the item into view and gives it the focus.
  const revealed = comments.revealed;
  const [handled, setHandled] = useState<typeof revealed>(null);
  if (revealed !== handled) {
    setHandled(revealed);
    const thread = revealed === null ? undefined : view.threads.find((each) => each.id === revealed.id);
    if (thread !== undefined) {
      if (!matching.includes(thread)) {
        setQuery("");
      }
      const index = view.threads.filter((each) => each.resolved === thread.resolved).indexOf(thread);
      if (thread.resolved) {
        setResolvedShown(true);
        setResolvedPage((page) => Math.max(page, index + 1));
      } else {
        setOpenPage((page) => Math.max(page, index + 1));
      }
      setActive(thread.id);
    }
  }
  useEffect(() => {
    if (revealed === null) {
      return undefined;
    }
    // The item is there after this render; a frame later the list scrolls to it and it takes the focus.
    const frame = requestAnimationFrame(() => {
      const item = listRef.current?.querySelector<HTMLElement>(`[data-thread="${CSS.escape(revealed.id)}"]`);
      item?.scrollIntoView?.({ block: "nearest" });
      item?.focus({ preventScroll: true });
    });
    return () => cancelAnimationFrame(frame);
  }, [revealed]);

  const shownOpen = open.slice(0, openPage);
  const shownResolved = resolvedShown ? resolved.slice(0, resolvedPage) : [];
  const items = [...shownOpen, ...shownResolved];
  const activeId = active !== null && items.some((thread) => thread.id === active) ? active : (items[0]?.id ?? null);

  const onListKey = (event: ReactKeyboardEvent<HTMLElement>): void => {
    const target = event.target as HTMLElement;
    if (!target.matches("[data-thread]") || !["ArrowDown", "ArrowUp", "Home", "End"].includes(event.key)) {
      return;
    }
    const all = [...(listRef.current?.querySelectorAll<HTMLElement>("[data-thread]") ?? [])];
    const at = all.indexOf(target);
    const next = event.key === "Home" ? 0 : event.key === "End" ? all.length - 1 : event.key === "ArrowDown" ? Math.min(all.length - 1, at + 1) : Math.max(0, at - 1);
    const item = all[next];
    if (item !== undefined) {
      event.preventDefault();
      setActive(item.dataset["thread"] ?? null);
      item.focus();
    }
  };

  const renderItem = (thread: CommentThread<CommentRegion>): ReactElement => {
    const where = places.get(thread.id);
    return (
      <ThreadItem
        key={thread.id}
        thread={thread}
        focused={comments.focused === thread.id}
        tabbable={activeId === thread.id}
        canComment={comments.canComment}
        place={where?.place ?? ""}
        layered={where?.layered ?? false}
        words={where?.words ?? ""}
        seen={where?.seen ?? null}
        note={comments.restoreNote?.thread === thread.id ? comments.restoreNote : null}
        canGoBack={comments.back !== null}
        hintId={hintId}
        onActive={setActive}
        actions={actions}
      />
    );
  };

  return (
    <section aria-labelledby={headingId} className="flex min-h-0 flex-1 flex-col">
      <header className="flex flex-col gap-2 border-b border-border/70 px-3 pt-3 pb-2">
        <div className="flex items-baseline gap-2">
          <h2 id={headingId} className="min-w-0 flex-1 truncate text-heading text-foreground">
            {t("comments.panel.heading")}
          </h2>
          {view.status === "ready" ? <span className="shrink-0 text-caption text-text-secondary">{t("comments.panel.open", { count: view.open })}</span> : null}
        </div>
        {view.threads.length > 0 ? (
          <div className="relative">
            <Search aria-hidden className="pointer-events-none absolute start-2 top-1/2 size-4 -translate-y-1/2 text-text-secondary" />
            <Input type="search" aria-label={t("comments.panel.search")} placeholder={t("comments.panel.search")} value={query} onChange={(event) => setQuery(event.target.value)} className="h-8 ps-8" />
          </div>
        ) : null}
        <Toggle label={t("comments.panel.showOnMap")} checked={comments.showOnMap} onChange={comments.setShowOnMap} />
        {view.resolved > 0 ? <Toggle label={t("comments.panel.showResolved")} checked={comments.showResolved} onChange={comments.setShowResolved} disabled={!comments.showOnMap} /> : null}
      </header>
      <p id={hintId} className="sr-only">
        {t("comments.panel.listHint")}
      </p>
      <div ref={listRef} className="relative min-h-0 flex-1 overflow-y-auto" onKeyDown={onListKey}>
        {comments.composing ? <Composer comments={comments} /> : comments.canComment ? <NewCommentButton comments={comments} /> : null}
        {view.status === "ready" ? <TextsLeftBehind threads={view.threads} /> : null}
        {view.status === "loading" ? (
          <Loading />
        ) : view.status === "failed" ? (
          <div className="flex flex-col items-start gap-2 px-3 py-4">
            <p className="text-ui text-text-secondary">{t("comments.panel.failed")}</p>
            <Button type="button" variant="secondary" size="sm" onClick={() => view.reload()}>
              {t("comments.panel.retry")}
            </Button>
          </div>
        ) : view.status === "unavailable" ? (
          <p className="px-3 py-4 text-ui text-text-secondary">{t("comments.panel.unavailable")}</p>
        ) : (
          <>
            {wanted !== "" && matching.length === 0 ? (
              <p className="max-w-[60ch] px-3 py-4 text-ui text-text-secondary">{t("comments.panel.noMatch", { query: query.trim() })}</p>
            ) : open.length === 0 ? (
              wanted === "" ? (
                <p className="max-w-[60ch] px-3 py-4 text-ui text-text-secondary">{comments.canComment ? t("comments.panel.emptyWriter") : t("comments.panel.emptyReader")}</p>
              ) : null
            ) : (
              <ol aria-label={t("comments.panel.open", { count: open.length })} className="flex flex-col">
                {shownOpen.map(renderItem)}
              </ol>
            )}
            {open.length > openPage ? <MoreButton count={Math.min(PAGE, open.length - openPage)} onClick={() => setOpenPage((page) => page + PAGE)} /> : null}
            {resolved.length > 0 ? (
              <details className="group border-t border-border/70" open={resolvedShown} onToggle={(event) => setResolvedShown(event.currentTarget.open)}>
                <summary className="flex min-h-9 cursor-pointer items-center gap-2 px-3 text-ui text-text-secondary outline-none select-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset">
                  <CircleCheck aria-hidden className="size-4 shrink-0 text-state-done-text" />
                  {t("comments.panel.resolved", { count: resolved.length })}
                </summary>
                {resolvedShown ? (
                  <>
                    <ol className="flex flex-col">{shownResolved.map(renderItem)}</ol>
                    {resolved.length > resolvedPage ? <MoreButton count={Math.min(PAGE, resolved.length - resolvedPage)} onClick={() => setResolvedPage((page) => page + PAGE)} /> : null}
                  </>
                ) : null}
              </details>
            ) : null}
          </>
        )}
      </div>
    </section>
  );
}

/**
 * Keeps in sight what the person wrote to a comment that was deleted meanwhile: a reply to it, or an edit of it.
 *
 * @param props - the threads there are
 * @returns the texts, or nothing while there are none
 */
function TextsLeftBehind({ threads }: { readonly threads: readonly CommentThread<CommentRegion>[] }): ReactElement | null {
  const there = new Set(threads.flatMap((thread) => [`reply:${thread.id}`, ...thread.comments.filter((entry) => !entry.deleted).map((entry) => `edit:${entry.id}`)]));
  const gone = useLeftPlaces("comment:").filter((place) => /^(?:reply|edit):/u.test(place) && !there.has(place));
  if (gone.length === 0) {
    return null;
  }
  return (
    <ul className="flex flex-col gap-2 px-3 py-3">
      {gone.map((place) => (
        <TextLeftBehind key={place} place={`comment:${place}`} />
      ))}
    </ul>
  );
}

/**
 * One text written to a comment that was deleted meanwhile, to copy or to put away.
 *
 * @param props - the place the text was typed at
 * @returns the item, or nothing once it is put away
 */
function TextLeftBehind({ place }: { readonly place: string }): ReactElement | null {
  const t = messages.useT();
  const text = useLeftDraft(place);
  const [done, setDone] = useState(false);
  useDraftPlaces(place, done ? [] : null);
  return done || text === undefined ? null : <KeptDraftItem draft={{ message: t("comments.thread.textLeft", { text }), text }} onDismiss={() => setDone(true)} />;
}

/**
 * The button that shows the next page of threads.
 *
 * @param props - how many more it shows, and what it does
 * @returns the button
 */
function MoreButton(props: { readonly count: number; readonly onClick: () => void }): ReactElement {
  const t = messages.useT();
  return (
    <div className="border-t border-border/70 px-3 py-2">
      <Button type="button" variant="tertiary" size="sm" onClick={props.onClick}>
        {t("comments.panel.showMore", { count: props.count })}
      </Button>
    </div>
  );
}

/**
 * A labeled switch of the panel.
 *
 * @param props - the label, the state, its change and whether it is off
 * @returns the switch
 */
function Toggle(props: { readonly label: string; readonly checked: boolean; readonly onChange: (checked: boolean) => void; readonly disabled?: boolean }): ReactElement {
  const id = useId();
  return (
    <div className="flex items-center gap-2">
      <Checkbox id={id} checked={props.checked} onCheckedChange={props.onChange} disabled={props.disabled === true} />
      <Label htmlFor={id} className="text-ui text-text-secondary">
        {props.label}
      </Label>
    </div>
  );
}

/**
 * Opens the composer for a comment about the whole map, or about marks already drawn.
 *
 * @param props - the map's comments
 * @returns the button
 */
function NewCommentButton({ comments }: { readonly comments: MapComments }): ReactElement {
  const t = messages.useT();
  return (
    <div className="border-b border-border/70 px-3 py-2">
      <Button type="button" variant="secondary" size="sm" className="gap-1.5" onClick={() => comments.setComposing(true)}>
        <MessageSquareText aria-hidden />
        {t("comments.composer.title")}
      </Button>
    </div>
  );
}

/**
 * The composer: what the marks are, the text, a picture of the view and images, and posting.
 *
 * @param props - the map's comments
 * @returns the composer
 */
function Composer({ comments }: { readonly comments: MapComments }): ReactElement {
  const t = messages.useT();
  const { head } = useMapView();
  const { draft } = comments;
  const left = useLeftDraft("comment:new");
  const subscribe = useCallback((listener: () => void) => draft.subscribe(listener), [draft]);
  const read = useCallback(() => draft.version, [draft]);
  useSyncExternalStore(subscribe, read, read);
  const [body, setBody] = useState(() => left ?? "");
  const endDraft = useCommentDraft("comment:new", body, "", true);
  // The hook keeps a comment's marks when the tool is left only while it has text.
  const setWritten = comments.setWritten;
  const hasText = body.trim() !== "";
  useEffect(() => {
    setWritten(hasText);
  }, [setWritten, hasText]);
  useEffect(() => () => setWritten(false), [setWritten]);
  const [attachView, setAttachView] = useState(true);
  const [files, setFiles] = useState<readonly File[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const fileInput = useRef<HTMLInputElement | null>(null);
  const textId = useId();
  const errorId = useId();
  const attachId = useId();
  const marks = draft.marks;
  const { activeLayer } = useMapView();
  const layerName = activeLayer === null ? null : (walkLayers(head.layers).find((entry) => entry.layer.id === activeLayer)?.layer.name ?? null);
  const where = marks.length === 0 ? t("comments.composer.whole") : layerName === null ? t("comments.composer.whereNoLayer", { marks: comments.describeMarks(marks) }) : t("comments.composer.where", { marks: comments.describeMarks(marks), layer: layerName });
  const tooLong = body.length > COMMENT_MAX_LENGTH;
  // The picture of the view takes one of the places for images.
  const room = COMMENT_MAX_IMAGES - (attachView && marks.length > 0 ? 1 : 0);
  const imageCount = files.length + (attachView && marks.length > 0 ? 1 : 0);

  const submit = async (): Promise<void> => {
    if (body.trim() === "" || tooLong || busy) {
      return;
    }
    setBusy(true);
    setError(null);
    // Posting may close the composer before it answers, so the draft ends first and comes back if it is refused.
    endDraft();
    try {
      await comments.post({ body, attachView: attachView && marks.length > 0, files: files.slice(0, room) });
      setBody("");
      setFiles([]);
    } catch (refused) {
      endDraft.resume();
      setError(t("comments.refused", { reason: refused instanceof Error ? refused.message : String(refused) }));
    } finally {
      setBusy(false);
    }
  };

  return (
    <form
      aria-label={t("comments.composer.title")}
      className="flex flex-col gap-2 border-b border-border/70 bg-muted/40 px-3 py-3"
      onSubmit={(event) => {
        event.preventDefault();
        void submit();
      }}
    >
      <p className="text-caption text-text-secondary">{where}</p>
      <Label htmlFor={textId} className="text-ui font-medium text-foreground">
        {t("comments.composer.text")}
      </Label>
      <Textarea
        id={textId}
        value={body}
        rows={4}
        autoFocus
        aria-invalid={tooLong || error !== null}
        aria-describedby={error === null ? undefined : errorId}
        onChange={(event) => setBody(event.target.value)}
        onKeyDown={(event) => {
          if (event.key === "Enter" && (event.ctrlKey || event.metaKey)) {
            event.preventDefault();
            void submit();
          }
        }}
        className="min-h-24 text-reading"
      />
      {tooLong ? <p className="text-caption text-state-problem-text">{t("comments.composer.tooLong", { max: COMMENT_MAX_LENGTH })}</p> : null}
      {marks.length > 0 ? (
        <div className="flex items-start gap-2">
          <Checkbox id={attachId} checked={attachView} onCheckedChange={setAttachView} aria-describedby={`${attachId}-hint`} disabled={files.length >= COMMENT_MAX_IMAGES} />
          <div className="flex min-w-0 flex-col">
            <Label htmlFor={attachId} className="text-ui text-foreground">
              {t("comments.composer.attachView")}
            </Label>
            <span id={`${attachId}-hint`} className="text-caption text-text-secondary">
              {t("comments.composer.attachViewHint")}
            </span>
          </div>
        </div>
      ) : null}
      {files.length > 0 ? (
        <ul className="flex flex-wrap gap-1">
          {files.map((file, index) => (
            <li key={`${file.name}-${String(index)}`} className="flex max-w-full items-center gap-1 rounded-[6px] border border-border bg-card ps-2 text-caption text-foreground">
              <span className="min-w-0 truncate">{file.name}</span>
              <IconButton label={t("comments.composer.removeImage", { name: file.name })} icon={<X />} onClick={() => setFiles((current) => current.filter((_, at) => at !== index))} />
            </li>
          ))}
        </ul>
      ) : null}
      <input
        ref={fileInput}
        type="file"
        accept="image/png,image/jpeg,image/gif,image/webp"
        multiple
        hidden
        onChange={(event) => {
          const chosen = [...(event.target.files ?? [])];
          setFiles((current) => [...current, ...chosen].slice(0, room));
          event.target.value = "";
        }}
      />
      {error !== null ? (
        <p id={errorId} role="alert" className="text-caption text-state-problem-text">
          {error}
        </p>
      ) : null}
      <div className="flex flex-wrap items-center gap-2 pt-1">
        <Button type="submit" size="sm" disabled={busy || body.trim() === "" || tooLong}>
          {busy ? t("comments.composer.posting") : t("comments.composer.post")}
        </Button>
        <Button type="button" variant="tertiary" size="sm" className="gap-1.5" disabled={imageCount >= COMMENT_MAX_IMAGES} onClick={() => fileInput.current?.click()}>
          <ImagePlus aria-hidden />
          {t("comments.composer.addImage")}
        </Button>
        <span className="flex-1" />
        <Button
          type="button"
          variant="tertiary"
          size="sm"
          onClick={() => {
            endDraft();
            setBody("");
            draft.clear();
            comments.setComposing(false);
          }}
        >
          {t("comments.composer.discard")}
        </Button>
      </div>
    </form>
  );
}

/** Whether a comment draft was ended, shared by the box and the draft it keeps. */
class EndedGate {
  /** Set when the text is posted or thrown away. */
  ended = false;

  /** Ends the draft. */
  end(): void {
    this.ended = true;
  }

  /** Takes the end back. */
  resume(): void {
    this.ended = false;
  }
}

/**
 * Makes the draft of a comment that is not posted: it stores nothing, and holds its text until the draft is ended.
 *
 * @param text - what the box holds
 * @param gate - says whether the draft was ended, which the text then no longer answers for
 * @returns the draft
 */
function unpostedDraft(text: string, gate: EndedGate): FieldDraft {
  return {
    flush: () => false,
    get text() {
      return gate.ended ? undefined : text;
    },
  };
}

/**
 * Counts a comment that is written but not posted as unsaved: the page reads pending and leaving it asks first.
 *
 * @remarks
 * A comment is never posted by itself, so the flush stores nothing. The returned function ends the draft; call it
 * before the text is posted or thrown away, so a box that closes at the same time leaves nothing behind; its
 * `resume` takes that back when the posting is refused.
 *
 * @param key - the place of the box
 * @param text - what it holds
 * @param base - the text that is no draft: what an edit started from, or an empty box's
 * @param active - whether the box is open
 * @returns the function that ends the draft, with its `resume`
 */
function useCommentDraft(key: string, text: string, base: string, active: boolean): (() => void) & { readonly resume: () => void } {
  const [gate] = useState(() => new EndedGate());
  const held = active && text.trim() !== "" && text !== base;
  useLayoutEffect(() => {
    gate.resume();
  }, [gate, text, active]);
  useDraft(key, held ? unpostedDraft(text, gate) : null);
  return useMemo(
    () =>
      Object.assign(
        () => {
          gate.end();
        },
        {
          resume: () => {
            gate.resume();
          },
        },
      ),
    [gate],
  );
}

/** What a thread item receives: plain values and stable actions, so it renders only when its thread changes. */
interface ThreadItemProps {
  /** The thread. */
  readonly thread: CommentThread<CommentRegion>;
  /** Whether the person looks at it. */
  readonly focused: boolean;
  /** Whether it is the list's one stop of the Tab key. */
  readonly tabbable: boolean;
  /** Whether the person may write. */
  readonly canComment: boolean;
  /** Where it is, in words: its layer and its marks counted. */
  readonly place: string;
  /** Whether it names the layer it was written on. */
  readonly layered: boolean;
  /** Its marks with their places, for the tooltip. */
  readonly words: string;
  /** The view it was seen in, in words, or `null`. */
  readonly seen: string | null;
  /** What "show as it was" could not bring back for it, or `null`. */
  readonly note: RestoreNote | null;
  /** Whether the view before "show as it was" can come back. */
  readonly canGoBack: boolean;
  /** The id of the hint on moving through the list. */
  readonly hintId: string;
  /**
   * Makes it the list's stop of the Tab key.
   *
   * @param threadId - the thread
   */
  readonly onActive: (threadId: string) => void;
  /** The actions. */
  readonly actions: ThreadActions;
}

/**
 * One thread in the list: where it is, its first comment, the replies, the view it was seen in, and its actions.
 *
 * @param props - the thread, its words and the actions
 * @returns the item
 */
const ThreadItem = memo(function ThreadItem(props: ThreadItemProps): ReactElement {
  const { thread, focused, tabbable, canComment, actions } = props;
  const t = messages.useT();
  const language = useLanguage();
  const [replying, setReplying] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const first = thread.comments[0];
  const hasRegion = thread.anchor !== null;
  const hasView = props.seen !== null;
  const name = first !== undefined && first.author !== null ? actorName(first.author, language) : t("comments.thread.formerMember");
  const tab = tabbable ? 0 : -1;
  const run = (work: Promise<unknown>): void => {
    setError(null);
    work.catch((refused: unknown) => setError(t("comments.thread.refused", { reason: refused instanceof Error ? refused.message : String(refused) })));
  };
  return (
    <li
      data-thread={thread.id}
      tabIndex={tab}
      aria-label={t("comments.thread.label", { name })}
      aria-describedby={props.hintId}
      aria-current={focused ? "true" : undefined}
      className="border-b border-border/70 px-3 py-3 outline-none last:border-b-0 focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset aria-[current=true]:bg-glass-selected"
      onFocus={(event) => {
        props.onActive(thread.id);
        if (event.target === event.currentTarget) {
          actions.focus(thread.id);
        }
      }}
    >
      <p className="mb-1.5 flex items-center gap-1.5 text-caption text-text-secondary" title={props.words === "" ? undefined : props.words}>
        {thread.resolved ? <CircleCheck aria-hidden className="size-3.5 shrink-0 text-state-done-text" /> : <MessageSquareText aria-hidden className="size-3.5 shrink-0 text-state-progress-text" />}
        <span className="sr-only">{thread.resolved ? t("comments.thread.resolvedState") : t("comments.thread.openState")}</span>
        {props.layered ? <Layers aria-hidden className="size-3.5 shrink-0" /> : null}
        <span className="min-w-0 truncate">{props.place}</span>
      </p>
      {first === undefined ? null : <Entry entry={first} thread={thread} tab={tab} actions={actions} onError={setError} />}
      {thread.comments.length > 1 ? (
        <ol aria-label={t("comments.thread.replies", { count: thread.comments.length - 1 })} className="mt-2 flex flex-col gap-2 border-s border-border ps-3">
          {thread.comments.slice(1).map((entry) => (
            <li key={entry.id}>
              <Entry entry={entry} thread={thread} tab={tab} actions={actions} onError={setError} />
            </li>
          ))}
        </ol>
      ) : null}
      {thread.resolved && thread.resolvedBy !== null ? (
        <p className="mt-2 flex items-center gap-1.5 text-caption text-text-secondary">
          <CircleCheck aria-hidden className="size-3.5 text-state-done-text" />
          {t("comments.thread.resolvedBy", { name: thread.resolvedBy.displayName })}
        </p>
      ) : null}
      {hasView ? <p className="mt-2 text-caption text-text-secondary">{props.seen}</p> : null}
      {props.note !== null ? (
        <div role="status" className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 text-caption text-text-secondary">
          {props.note.missing.length > 0 ? <span className="min-w-0 text-foreground">{t("comments.asItWas.couldNot", { what: props.note.missing.join("; ") })}</span> : null}
          {props.canGoBack ? (
            <Button type="button" variant="tertiary" size="sm" className="h-7 gap-1 px-2" tabIndex={tab} onClick={actions.back}>
              <Undo2 aria-hidden />
              {t("comments.asItWas.back")}
            </Button>
          ) : null}
        </div>
      ) : null}
      {error !== null ? (
        <p role="alert" className="mt-2 text-caption text-state-problem-text">
          {error}
        </p>
      ) : null}
      <div className="mt-2 flex flex-wrap items-center gap-1">
        {canComment ? (
          <>
            <Button type="button" variant="tertiary" size="sm" className="h-7 px-2" tabIndex={tab} aria-expanded={replying} onClick={() => setReplying((current) => !current)}>
              {t("comments.thread.reply")}
            </Button>
            <Button type="button" variant="tertiary" size="sm" className="h-7 gap-1 px-2" tabIndex={tab} onClick={() => run(actions.toggle(thread))}>
              {thread.resolved ? <RotateCcw aria-hidden /> : <CircleCheck aria-hidden />}
              {thread.resolved ? t("comments.thread.reopen") : t("comments.thread.resolve")}
            </Button>
          </>
        ) : null}
        {/* The ways to the map are icons at the row's end, so the row stays one line in every language. */}
        {hasRegion ? (
          <span className="ms-auto flex items-center gap-0.5">
            <IconButton label={t("comments.thread.show")} icon={<Crosshair />} tooltip tabIndex={tab} onClick={() => actions.show(thread)} />
            {hasView ? <IconButton label={t("comments.thread.asItWas")} icon={<History />} tooltip tabIndex={tab} onClick={() => actions.showAsItWas(thread)} /> : null}
          </span>
        ) : null}
      </div>
      {replying ? <ReplyBox thread={thread} name={name} actions={actions} onDone={() => setReplying(false)} /> : null}
    </li>
  );
});

/** What a comment in a thread needs. */
interface EntryProps {
  /** The comment. */
  readonly entry: CommentEntry;
  /** The thread it belongs to. */
  readonly thread: CommentThread<CommentRegion>;
  /** The tab index of its controls. */
  readonly tab: number;
  /** What can be done with the thread. */
  readonly actions: ThreadActions;
  /** Called with a refusal, or `null` when there is none. */
  readonly onError: (error: string | null) => void;
}

/**
 * One comment, or the line that says it was deleted. An edit of a comment that is deleted meanwhile goes off the page
 * and leaves its text to {@link TextsLeftBehind}.
 *
 * @param props - the comment, its thread and what can be done
 * @returns the item
 */
function Entry(props: EntryProps): ReactElement {
  const t = messages.useT();
  return props.entry.deleted ? <p className="text-ui text-text-secondary italic">{t("comments.thread.deleted")}</p> : <WrittenEntry {...props} />;
}

/**
 * One comment: who wrote it when, what it says, its images, and editing or deleting one's own.
 *
 * @param props - the comment, its thread, whether its controls take the Tab key, the actions, and where errors go
 * @returns the entry
 */
function WrittenEntry(props: EntryProps): ReactElement {
  const { entry, thread, tab, actions, onError } = props;
  const t = messages.useT();
  const language = useLanguage();
  const confirm = useConfirm();
  const left = useLeftDraft(`comment:edit:${entry.id}`);
  const [editing, setEditing] = useState(left !== undefined);
  const [text, setText] = useState(left ?? entry.body);
  const endDraft = useCommentDraft(`comment:edit:${entry.id}`, text, entry.body, editing);
  const author = entry.author;
  const failed = (refused: unknown): void => onError(t("comments.thread.refused", { reason: refused instanceof Error ? refused.message : String(refused) }));
  const remove = async (): Promise<void> => {
    if (await confirm({ title: t("comments.thread.deleteTitle"), description: t("comments.thread.deleteBody"), confirmLabel: t("comments.thread.deleteConfirm"), destructive: true })) {
      onError(null);
      // What the person typed over their own comment goes with it.
      endDraft();
      await actions.remove(thread.id, entry.id).catch((refused: unknown) => {
        endDraft.resume();
        failed(refused);
      });
    }
  };
  const tooLong = text.length > COMMENT_MAX_LENGTH;
  return (
    <article className="flex flex-col gap-1">
      <header className="flex items-center gap-2">
        {author === null ? <span aria-hidden className="size-6 shrink-0 rounded-full border border-border bg-secondary" /> : <Avatar person={author} className="size-6 text-caption" />}
        <span className="min-w-0 truncate text-ui font-medium text-foreground">{author !== null ? actorName(author, language) : t("comments.thread.formerMember")}</span>
        <time dateTime={entry.createdAt} title={absoluteTime(entry.createdAt, language)} className="shrink-0 text-caption text-text-secondary">
          {relativeTime(entry.createdAt, language)}
        </time>
        {entry.editedAt !== null ? <span className="shrink-0 text-caption text-text-secondary">· {t("comments.thread.edited")}</span> : null}
        <span className="flex-1" />
        {entry.own || entry.canDelete ? (
          <DropdownMenu.Root>
            <DropdownMenu.Trigger asChild>
              <IconButton label={t("comments.thread.more")} icon={<MoreHorizontal />} tabIndex={tab} />
            </DropdownMenu.Trigger>
            <DropdownMenu.Content align="end" className="min-w-40">
              {entry.own ? (
                <DropdownMenu.Item
                  onSelect={() => {
                    // Editing starts from the comment as it is now, not from text typed and cancelled before.
                    setText(entry.body);
                    setEditing(true);
                  }}
                >
                  {t("comments.thread.edit")}
                </DropdownMenu.Item>
              ) : null}
              {entry.canDelete ? (
                <DropdownMenu.Item className="text-state-problem-text" onSelect={() => void remove()}>
                  {t("comments.thread.delete")}
                </DropdownMenu.Item>
              ) : null}
            </DropdownMenu.Content>
          </DropdownMenu.Root>
        ) : null}
      </header>
      {editing ? (
        <form
          className="flex flex-col gap-2"
          onSubmit={(event) => {
            event.preventDefault();
            if (text.trim() === "" || tooLong) {
              return;
            }
            onError(null);
            void actions.edit(thread.id, entry.id, text).then(() => setEditing(false), failed);
          }}
        >
          <Textarea value={text} rows={3} autoFocus aria-invalid={tooLong} aria-label={t("comments.thread.edit")} onChange={(event) => setText(event.target.value)} className="text-reading" />
          {tooLong ? <p className="text-caption text-state-problem-text">{t("comments.composer.tooLong", { max: COMMENT_MAX_LENGTH })}</p> : null}
          <div className="flex gap-2">
            <Button type="submit" variant="secondary" size="sm" disabled={text.trim() === "" || tooLong}>
              {t("comments.thread.save")}
            </Button>
            <Button type="button" variant="tertiary" size="sm" onClick={() => {
                endDraft();
                setText(entry.body);
                setEditing(false);
              }}
            >
              {t("comments.thread.cancel")}
            </Button>
          </div>
        </form>
      ) : (
        <p className="max-w-[65ch] text-ui whitespace-pre-wrap text-foreground [overflow-wrap:anywhere]">{entry.body}</p>
      )}
      {entry.images.length > 0 ? (
        <ul className="mt-1 flex flex-wrap gap-2">
          {entry.images.map((image) => (
            <li key={`${image.asset}-${String(image.revision)}`}>
              {image.available && image.content !== null ? (
                <a href={image.content} target="_blank" rel="noreferrer" tabIndex={tab} className="block rounded-[6px] outline-none focus-visible:ring-2 focus-visible:ring-ring" title={t("comments.thread.opensNewTab")}>
                  <img
                    src={image.content}
                    alt={`${t("comments.thread.image", { name: image.name ?? "" })}, ${t("comments.thread.opensNewTab")}`}
                    loading="lazy"
                    className="block max-h-32 max-w-full rounded-[6px] border border-border object-contain"
                    style={{ imageRendering: "pixelated" }}
                  />
                </a>
              ) : (
                <span className="text-caption text-text-secondary">{t("comments.thread.imageUnavailable")}</span>
              )}
            </li>
          ))}
        </ul>
      ) : null}
    </article>
  );
}

/**
 * The box a reply is written in.
 *
 * @param props - the thread, its author's name, the actions and what happens once it is sent
 * @returns the box
 */
function ReplyBox(props: { readonly thread: CommentThread<CommentRegion>; readonly name: string; readonly actions: ThreadActions; readonly onDone: () => void }): ReactElement {
  const t = messages.useT();
  const left = useLeftDraft(`comment:reply:${props.thread.id}`);
  const [text, setText] = useState(left ?? "");
  const endDraft = useCommentDraft(`comment:reply:${props.thread.id}`, text, "", true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const tooLong = text.length > COMMENT_MAX_LENGTH;
  const done = (): void => {
    endDraft();
    props.onDone();
  };
  const send = async (): Promise<void> => {
    if (text.trim() === "" || busy || tooLong) {
      return;
    }
    setBusy(true);
    try {
      await props.actions.reply(props.thread.id, text);
      setText("");
      done();
    } catch (refused) {
      setError(t("comments.refused", { reason: refused instanceof Error ? refused.message : String(refused) }));
    } finally {
      setBusy(false);
    }
  };
  return (
    <form
      className="mt-2 flex flex-col gap-2"
      onSubmit={(event) => {
        event.preventDefault();
        void send();
      }}
    >
      <Textarea
        value={text}
        rows={2}
        autoFocus
        aria-invalid={tooLong}
        aria-label={t("comments.thread.replyLabel", { name: props.name })}
        onChange={(event) => setText(event.target.value)}
        onKeyDown={(event) => {
          if (event.key === "Enter" && (event.ctrlKey || event.metaKey)) {
            event.preventDefault();
            void send();
          } else if (event.key === "Escape") {
            done();
          }
        }}
        className="text-reading"
      />
      {tooLong ? <p className="text-caption text-state-problem-text">{t("comments.composer.tooLong", { max: COMMENT_MAX_LENGTH })}</p> : null}
      {error !== null ? (
        <p role="alert" className="text-caption text-state-problem-text">
          {error}
        </p>
      ) : null}
      <div className="flex gap-2">
        <Button type="submit" variant="secondary" size="sm" disabled={busy || text.trim() === "" || tooLong}>
          {t("comments.thread.send")}
        </Button>
        <Button type="button" variant="tertiary" size="sm" onClick={done}>
          {t("comments.thread.cancel")}
        </Button>
      </div>
    </form>
  );
}
