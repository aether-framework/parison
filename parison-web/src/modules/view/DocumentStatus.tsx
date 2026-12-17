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
 * What the document header shows of a document's store: where saving stands, the document's actions, the notices
 * about other tabs, deletion and backups, and the review of combined changes.
 *
 * @packageDocumentation
 */

import type { DocumentStore, DocumentStoreSnapshot } from "@parison/module-sdk/host";
import { actorName, type DocumentConflict, type SuggestionAcceptance } from "@parison/module-sdk";
import { absoluteTime, cn, Dialog, DropdownMenu, Popover } from "@parison/ui";
import {
  ArchiveRestore,
  Ban,
  Check,
  Copy,
  Circle,
  CircleAlert,
  CloudOff,
  Ellipsis,
  LoaderCircle,
  History,
  Lock,
  MessageSquareDiff,
  PanelsTopLeft,
  Split,
  RotateCw,
  Trash2,
  TriangleAlert,
  type LucideIcon,
} from "lucide-react";
import { useEffect, useMemo, useRef, useState, useSyncExternalStore, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { applePlatform, modifierName } from "@/editor/keyNames";
import { groupInbox } from "@/editor/suggestions/group";
import type { RunAcceptance } from "@/editor/suggestions/inbox";
import { SuggestionList, type SuggestionDecisions } from "@/editor/suggestions/SuggestionList";
import { useDescribeContext, useDocumentSuggestionState } from "@/editor/suggestions/useInbox";

import { LiveText, NoticeStrip, StripButton } from "@/modules/bridge/parts";
import { moduleRuntime, reloadForUpdate } from "@/modules/runtime/runtime";
import { saveDisplay, type SaveTone } from "@/modules/bridge/saveState";
import { tellNotSaved } from "@/modules/view/saveNotice";
import { useSavingWaits } from "@/modules/runtime/savingWaits";
import { useDocumentTitles } from "@/editor/explorer/DocumentName";

/** The modifier key of shortcuts on this platform, as the menu shows it. */

/** The color of each tone's mark and word: the state's text color where the state asks something, else quiet. */
const TONE_COLOR: Record<SaveTone, string> = {
  calm: "text-muted-foreground",
  busy: "text-muted-foreground",
  unsaved: "text-state-unsaved-text",
  offline: "text-state-offline-text",
  attention: "text-state-outdated-text",
  problem: "text-state-problem-text",
  muted: "text-muted-foreground",
};

/** The icon of each tone; `saved`, `pending` and `saving` bring their own. */
const TONE_ICON: Record<SaveTone, LucideIcon> = {
  calm: Check,
  busy: LoaderCircle,
  unsaved: Circle,
  offline: CloudOff,
  attention: TriangleAlert,
  problem: CircleAlert,
  muted: Lock,
};

/**
 * Listens for the browser going online or offline.
 *
 * @param listener - called after each change
 * @returns a function that stops listening
 */
function subscribeOnline(listener: () => void): () => void {
  window.addEventListener("online", listener);
  window.addEventListener("offline", listener);
  return () => {
    window.removeEventListener("online", listener);
    window.removeEventListener("offline", listener);
  };
}

/**
 * Tells whether the browser reports that it has no network connection, following it as it changes.
 *
 * @returns `true` while offline
 */
function useOffline(): boolean {
  return useSyncExternalStore(subscribeOnline, () => !navigator.onLine, () => false);
}

/**
 * Asks whether to revert, then reverts the document to its saved version.
 *
 * @param store - the store
 * @param texts - the question's title, explanation and confirming label
 */
async function confirmRevert(store: DocumentStore, texts: { title: string; description: string; confirmLabel: string }): Promise<void> {
  const confirmed = await moduleRuntime().bridge.confirm({ ...texts, destructive: true });
  if (confirmed) {
    await store.getSnapshot().handle.revert();
  }
}

/**
 * The save state of a document in its header, with the document's actions.
 *
 * @remarks
 * The state is an icon and a word in the state's color, never color alone. Saved is the quietest: a muted check.
 * Unsaved changes take the unsaved hue, a failed save the problem hue with the reason in the tooltip and a Retry
 * button beside it, and a toast once when saving fails, which goes once everything is saved. While the browser is offline the state reads "Offline",
 * since that is what keeps the changes from the server, and says they are kept in this browser.
 *
 * Screen readers hear the label and the explanation politely once saving settles: the passing states `pending` and
 * `saving` are not announced, so typing does not chatter. A state that needs the user offers its action right there:
 * Retry after a failed save, the review for combined changes, a reload after a module update, and the conflicts where
 * the person's changes met someone else's. The menu holds Save now (Ctrl/⌘+S) and Revert, which asks first.
 *
 * @param props - the store and its snapshot
 * @returns the indicator and the menu
 */
export function SaveIndicator({ store, snapshot }: { store: DocumentStore; snapshot: DocumentStoreSnapshot }): ReactElement {
  const { t } = useTranslation();
  const [reviewing, setReviewing] = useState(false);
  const offline = useOffline();
  const state = snapshot.handle.saveState;
  const display = saveDisplay(state, { offline });
  const explanation = [display.message, display.hint === null ? null : t(`save.${display.hint}`)]
    .filter((part): part is string => part !== null && part !== "")
    .join(" ");
  const Mark = display.tone === "offline" || display.tone === "problem" || display.tone === "muted"
    ? TONE_ICON[display.tone]
    : state.status === "saved"
      ? Check
      : state.status === "pending"
        ? Circle
        : state.status === "saving"
          ? LoaderCircle
          : TONE_ICON[display.tone];
  const spinning = Mark === LoaderCircle;
  const canEdit = snapshot.handle.canEdit;
  const label = t(`save.${display.label}`);
  const settled = state.status !== "pending" && state.status !== "saving";
  const announcement = explanation === ""
    ? label
    : t(label.endsWith("…") ? "save.announceEllipsis" : "save.announce", { label, explanation });

  // One toast per failure: the store's retries pass through `saving` and fail again without a new toast, until a save
  // goes through. A document opened while its save fails shows it in the header only.
  const title = useDocumentTitles()(snapshot.summary);
  const failed = state.status === "failed" && !offline;
  const told = useRef(failed);
  const reason = state.status === "failed" ? state.message : "";
  const recovered = state.status === "saved";
  useEffect(() => {
    if (failed && !told.current) {
      told.current = true;
      tellNotSaved(store, t("save.failedToast", { name: title, reason }));
    } else if (recovered) {
      told.current = false;
    }
  }, [failed, recovered, reason, store, title, t]);

  const asks = display.tone !== "calm" && display.tone !== "busy" && display.tone !== "muted";
  // While conflicts wait, "Saved" beside them would read as if nothing were left; their count speaks for the document.
  // The same while live changes wait for a busy server: the note beside the people in the header speaks for them.
  const conflictCount = snapshot.handle.conflicts.length;
  const waits = useSavingWaits(store.documentId);
  const quietSaved = (conflictCount > 0 || waits) && state.status === "saved";
  const quietText = conflictCount > 0 ? t("save.conflicts", { count: conflictCount }) : t("presence.waitingHint");
  // Deciding the last conflict takes its button away: the focus goes to the document's actions, not to the page.
  const actionsRef = useRef<HTMLButtonElement>(null);
  const conflictsBefore = useRef(conflictCount);
  useEffect(() => {
    const lost = document.activeElement === null || document.activeElement === document.body;
    if (conflictsBefore.current > 0 && conflictCount === 0 && lost) {
      actionsRef.current?.focus();
    }
    conflictsBefore.current = conflictCount;
  }, [conflictCount]);
  return (
    <div className="flex shrink-0 items-center gap-1" data-save-tone={display.tone}>
      {/* With a conflict open the person's value is not on the server: the count is what is announced, never "saved". */}
      <LiveText text={!settled ? null : quietSaved ? quietText : announcement} />
      <p
        hidden={quietSaved}
        title={quietSaved ? undefined : explanation}
        className={cn(
          "flex h-7 items-center gap-1.5 rounded-[7px] px-1.5 text-caption",
          TONE_COLOR[display.tone],
          asks && "font-medium",
        )}
      >
        <Mark
          aria-hidden
          className={cn(
            "size-3.5 shrink-0",
            spinning && "animate-spin motion-reduce:animate-none",
            Mark === Circle && "size-2 fill-current",
          )}
        />
        {quietSaved ? null : <span>{label}</span>}
      </p>
      {display.retry ? (
        <StripButton onClick={() => void snapshot.handle.flush()}>
          <RotateCw aria-hidden className="size-3.5" />
          {t("save.retry")}
        </StripButton>
      ) : null}
      <ConflictsButton conflicts={snapshot.handle.conflicts} saved={state.status === "saved"} request={snapshot.conflictRequest} />
      {snapshot.review === null ? null : (
        <StripButton primary onClick={() => setReviewing(true)}>
          {t("save.reviewAction")}
        </StripButton>
      )}
      {display.reload ? (
        <StripButton onClick={reloadForUpdate}>
          <RotateCw aria-hidden className="size-3.5" />
          {t("moduleView.reload")}
        </StripButton>
      ) : null}
      <DropdownMenu.Root>
        <DropdownMenu.Trigger
          ref={actionsRef}
          aria-label={t("save.actions")}
          title={t("save.actions")}
          className="inline-flex size-7 items-center justify-center rounded-[7px] text-muted-foreground outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-glass-hover"
        >
          <Ellipsis aria-hidden className="size-4" />
        </DropdownMenu.Trigger>
        <DropdownMenu.Content align="end">
          <DropdownMenu.Item disabled={!snapshot.handle.dirty || !canEdit} onSelect={() => void snapshot.handle.flush()}>
            <span className="flex-1">{t("save.saveNow")}</span>
            <kbd className="ml-6 font-sans text-caption text-muted-foreground">{applePlatform() ? "⌘S" : `${modifierName(t("folders.keyControl"))}+S`}</kbd>
          </DropdownMenu.Item>
          <DropdownMenu.Item
            disabled={!snapshot.handle.dirty && snapshot.handle.conflicts.length === 0}
            onSelect={() =>
              void confirmRevert(store, {
                title: t("save.revertTitle", { name: title }),
                description: t("save.revertText"),
                confirmLabel: t("save.revertConfirm"),
              })}
          >
            {t("save.revert")}
          </DropdownMenu.Item>
        </DropdownMenu.Content>
      </DropdownMenu.Root>
      <ReviewDialog store={store} snapshot={snapshot} open={reviewing && snapshot.review !== null} onOpenChange={setReviewing} />
    </div>
  );
}

/**
 * Says a conflict's value in a few words, or `null` for a value that only the type's own words can say.
 *
 * @param value - the value
 * @param removed - the word for a removed place
 * @returns the words, or `null` for an object or an array
 */
function valueWords(value: unknown, removed: string): string | null {
  if (value === undefined || value === null) {
    return removed;
  }
  if (typeof value === "string") {
    return `“${value}”`;
  }
  return typeof value === "object" ? null : String(value);
}

/**
 * The conflicts of a document in its header: how many wait, and the list in which each is decided.
 *
 * @remarks
 * Views show a conflict where the person works on its place; this is the way back to every one of them, also to those
 * no view shows. Each names who changed which place, both values where they are short enough to say, what keeping
 * the person's version does in the document type's words, and the two choices. Nothing is chosen by closing it.
 *
 * @param props - the open conflicts, whether everything else is saved, and the count of requests to show them, which
 *   opens the list whenever it grows (a refused change's notice asks so)
 * @returns the button and its list, or nothing without conflicts
 */
function ConflictsButton({ conflicts, saved, request }: { conflicts: readonly DocumentConflict[]; saved: boolean; request: number }): ReactElement | null {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);
  const askedBefore = useRef(request);
  useEffect(() => {
    if (request > askedBefore.current) {
      setOpen(true);
    }
    askedBefore.current = request;
  }, [request]);
  // A decision takes its item away; the focus moves to the next one instead of falling to the page.
  const listRef = useRef<HTMLUListElement>(null);
  const before = useRef(conflicts.length);
  useEffect(() => {
    if (conflicts.length < before.current && (document.activeElement === null || document.activeElement === document.body)) {
      listRef.current?.querySelector<HTMLButtonElement>("button")?.focus();
    }
    before.current = conflicts.length;
  }, [conflicts.length]);
  if (conflicts.length === 0) {
    return null;
  }
  const count = t("save.conflicts", { count: conflicts.length });
  const allRefused = conflicts.every((conflict) => conflict.refused === true);
  return (
    <Popover.Root open={open} onOpenChange={setOpen}>
      <Popover.Trigger className="inline-flex h-7 shrink-0 items-center gap-1.5 rounded-[7px] px-1.5 text-caption font-medium text-state-outdated-text outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-glass-hover">
        <Split aria-hidden className="size-3.5 shrink-0" />
        <span>{count}</span>
      </Popover.Trigger>
      <Popover.Content align="end" className="w-[26rem]" aria-label={t(allRefused ? "save.conflictsTitleRefused" : "save.conflictsTitle")}>
        <h2 className="text-ui font-semibold text-balance">{t(allRefused ? "save.conflictsTitleRefused" : "save.conflictsTitle")}</h2>
        <p className="mt-1 text-caption text-pretty text-muted-foreground">{t(saved ? "save.conflictsText" : "save.conflictsTextPending")}</p>
        <ul ref={listRef} className="mt-3 flex max-h-80 flex-col gap-2 overflow-auto">
          {conflicts.map((conflict) => (
            <ConflictItem key={conflict.id} conflict={conflict} />
          ))}
        </ul>
      </Popover.Content>
    </Popover.Root>
  );
}

/**
 * One conflict in the header's list, with its choices.
 *
 * @remarks
 * Whoever changed the place is named as the person and, where an agent acted for them, the agent: "Aiko (via
 * Claude) changed …". A value the server refused because the person may not change its place is a conflict of its
 * own kind: it says so with the ban mark, never as someone else's change, and offers to copy the person's value, to
 * use the saved one, or to try the person's value again once the rules may allow it.
 *
 * @param props - the conflict
 * @returns the item
 */
function ConflictItem({ conflict }: { conflict: DocumentConflict }): ReactElement {
  const { t, i18n } = useTranslation();
  const person = conflict.by === null ? t("save.conflictSomeone") : actorName(conflict.by, i18n.language, { honorific: true });
  const values = { person, place: conflict.place };
  const refused = conflict.refused === true;
  const said = refused
    ? t("save.conflictRefused", values)
    : conflict.theirs === undefined
      ? t("save.conflictRemovedByThem", values)
      : conflict.mine === undefined
        ? t("save.conflictRemovedByYou", values)
        : t("save.conflictChanged", values);
  const removed = t("save.conflictNone");
  const theirs = valueWords(conflict.theirs, removed);
  const mine = valueWords(conflict.mine, removed);
  const copyable = typeof conflict.mine === "string" || typeof conflict.mine === "number";
  const copy = (): void => {
    const toast = moduleRuntime().bridge.toast;
    const clipboard = typeof navigator === "undefined" ? undefined : navigator.clipboard;
    if (clipboard === undefined) {
      toast({ kind: "error", message: t("save.conflictCopyFailed", values) });
      return;
    }
    clipboard.writeText(String(conflict.mine)).then(
      () => toast({ kind: "info", message: t("save.conflictCopied", values) }),
      () => toast({ kind: "error", message: t("save.conflictCopyFailed", values) }),
    );
  };
  return (
    <li className="flex flex-col gap-1.5 rounded-[10px] bg-glass-hover px-3 py-2.5 text-ui" data-refused={refused ? "" : undefined}>
      <p className={cn("text-pretty", refused && "flex items-start gap-1.5")}>
        {refused ? <Ban aria-hidden className="mt-0.5 size-3.5 shrink-0 text-state-outdated-text" /> : null}
        <span>{said}</span>
      </p>
      {theirs === null || mine === null ? null : (
        <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-0.5 text-caption">
          <dt className="text-muted-foreground">{t("save.conflictSaved")}</dt>
          <dd className="truncate" title={theirs}>{theirs}</dd>
          <dt className="text-muted-foreground">{t("save.conflictYours")}</dt>
          <dd className="truncate" title={mine}>{mine}</dd>
        </dl>
      )}
      {refused || conflict.keepMineEffect === undefined ? null : (
        <p className="text-caption text-pretty text-text-secondary">{t("save.conflictKeepEffect", { effect: conflict.keepMineEffect })}</p>
      )}
      {refused ? (
        <div className="flex flex-wrap justify-end gap-1">
          {copyable ? (
            <StripButton onClick={copy}>
              <Copy aria-hidden className="size-3.5" />
              {t("save.conflictCopy")}
            </StripButton>
          ) : null}
          <StripButton onClick={conflict.keepMine}>{t("save.conflictTryMine")}</StripButton>
          <StripButton className="border border-field-edge" onClick={conflict.takeTheirs}>{t("save.conflictUseSaved")}</StripButton>
        </div>
      ) : (
        <div className="flex justify-end gap-1">
          <StripButton onClick={conflict.takeTheirs}>
            {conflict.by === null ? t("save.conflictTakeSomeone") : t("save.conflictTake", { person })}
          </StripButton>
          <StripButton className="border border-field-edge" onClick={conflict.keepMine}>{t("save.conflictKeep")}</StripButton>
        </div>
      )}
    </li>
  );
}

/**
 * The notices below the header that need the user: another tab owns the document, it was deleted, or a backup of
 * unsaved changes was found.
 *
 * @param props - the store and its snapshot
 * @returns the notices, or nothing
 */
export function DocumentNotices({ store, snapshot }: { store: DocumentStore; snapshot: DocumentStoreSnapshot }): ReactElement | null {
  const { t, i18n } = useTranslation();
  const state = snapshot.handle.saveState;
  const notices: ReactElement[] = [];
  if (snapshot.ownership === "otherTab") {
    notices.push(
      <NoticeStrip
        key="otherTab"
        icon={PanelsTopLeft}
        live
        actions={
          <StripButton primary onClick={() => void store.claimOwnership()}>
            {t("save.editHere")}
          </StripButton>
        }
      >
        {t(snapshot.changesLeft ? "save.otherTabChangesNotice" : "save.otherTabNotice")}
      </NoticeStrip>,
    );
  }
  if (state.status === "readOnly" && state.reason === "gone") {
    notices.push(
      <NoticeStrip key="gone" icon={Trash2} tone="attention" live>
        {t("save.goneNotice")}
      </NoticeStrip>,
    );
  }
  if (snapshot.backup !== null) {
    const time = absoluteTime(snapshot.backup.at, i18n.language);
    notices.push(
      <NoticeStrip
        key="backup"
        icon={ArchiveRestore}
        tone="attention"
        live
        actions={
          <>
            <StripButton onClick={() => store.discardBackup()}>{t("save.discard")}</StripButton>
            <StripButton primary onClick={() => void store.restoreBackup()}>
              {t("save.restore")}
            </StripButton>
          </>
        }
      >
        {t("save.backupNotice", { time })}
        {snapshot.backup.conflicts > 0 ? <span> {t("save.backupConflicts", { count: snapshot.backup.conflicts })}</span> : null}
        {snapshot.backup.needsMigration ? <span className="text-muted-foreground"> {t("save.backupMigrates")}</span> : null}
        {snapshot.backupCount > 1 ? (
          <span className="text-muted-foreground"> {t("save.backupMore", { count: snapshot.backupCount - 1 })}</span>
        ) : null}
      </NoticeStrip>,
    );
  }
  return notices.length === 0 ? null : <>{notices}</>;
}

/**
 * The review of combined changes: what is wrong, and the ways out.
 *
 * @param props - the store, its snapshot, and whether the dialog is open
 * @returns the dialog
 */
function ReviewDialog({
  store,
  snapshot,
  open,
  onOpenChange,
}: {
  store: DocumentStore;
  snapshot: DocumentStoreSnapshot;
  open: boolean;
  onOpenChange: (open: boolean) => void;
}): ReactElement {
  const { t } = useTranslation();
  const review = snapshot.review;
  return (
    <Dialog
      open={open}
      onOpenChange={onOpenChange}
      title={t("save.reviewTitle")}
      description={t("save.reviewText")}
      footer={
        <>
          <StripButton onClick={() => onOpenChange(false)}>{t("save.fixInEditor")}</StripButton>
          <StripButton
            onClick={() => {
              store.takeTheirs();
              onOpenChange(false);
            }}
          >
            {t("save.takeTheirs")}
          </StripButton>
          <StripButton
            primary
            onClick={() => {
              store.retryReview();
            }}
          >
            {t("save.retrySave")}
          </StripButton>
        </>
      }
    >
      {review === null ? null : (
        <div className="flex flex-col gap-2 text-[0.8125rem]">
          {review.rejection === null ? null : <p className="text-pretty">{t("save.rejected", { reason: review.rejection })}</p>}
          {review.problems.length === 0 ? null : (
            <ul className="flex max-h-64 flex-col gap-1 overflow-auto">
              {review.problems.map((problem, index) => (
                <li key={index} className="flex items-start gap-2 rounded-[7px] bg-glass-hover px-2.5 py-1.5">
                  <CircleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0 text-state-problem-text" />
                  <span className="text-pretty">{problem.message}</span>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </Dialog>
  );
}

/**
 * Counts the results of accepting several suggestions.
 *
 * @param results - what became of each, by id
 * @returns the counts, with the first refusal's reason
 */
function runAcceptance(results: Readonly<Record<string, SuggestionAcceptance>>): RunAcceptance {
  const all = Object.values(results);
  const refused = all.filter((result) => result.status === "refused");
  const first = refused[0];
  return {
    accepted: all.filter((result) => result.status === "accepted").length,
    stale: all.filter((result) => result.status === "stale").length,
    refused: refused.length,
    reason: first?.status === "refused" ? first.reason : null,
  };
}

/**
 * The suggestions agents left on a document, in its header: how many wait, and the review in which each is decided.
 *
 * @remarks
 * The count reads like a state: an icon, a word and its color, the progress hue while changes wait for review and
 * the outdated hue when only out-of-date ones are left. For a document whose editor shows its suggestions itself
 * (`own`), where they belong, the count leads to the project's suggestions for this document. For any other, it opens
 * the review: what each agent wants to change here, run by run, in plain words with the value now and suggested, and
 * the choices to accept or reject each, a whole run, or to clear the out-of-date ones. Accepting applies exactly the
 * suggestion or nothing; a change that went out of date is never offered for accepting. Nothing is decided by closing
 * it.
 *
 * @param props - the project, the document, whether its editor shows the suggestions itself, and whether the person
 *   may decide them
 * @returns the count and its review, or nothing while none wait
 */
export function DocumentSuggestions({
  projectId,
  documentId,
  own,
  mayDecide,
}: {
  projectId: string;
  documentId: string;
  own: boolean;
  mayDecide: boolean;
}): ReactElement | null {
  const { t } = useTranslation();
  const state = useDocumentSuggestionState(projectId, documentId);
  const words = useDescribeContext(projectId);
  const [open, setOpen] = useState(false);
  const agents = useMemo(() => groupInbox(state.suggestions, documentId), [state.suggestions, documentId]);
  const waiting = agents.reduce((sum, agent) => sum + agent.open, 0);
  const stale = agents.reduce((sum, agent) => sum + agent.stale, 0);
  const decisions = useMemo((): SuggestionDecisions => {
    const host = moduleRuntime().bridge.suggestions?.() ?? null;
    const refusedWithoutHost: SuggestionAcceptance = { status: "refused", reason: t("suggestions.failed") };
    return {
      accept: async (suggestion) => {
        if (host === null) {
          return refusedWithoutHost;
        }
        // What was read last wins over the copy shown: a suggestion known out of date is never sent.
        const latest = host.state(projectId, documentId).suggestions.find((each) => each.id === suggestion.id) ?? suggestion;
        return latest.status === "STALE" ? { status: "stale" } : host.accept(projectId, latest.id);
      },
      reject: async (id) => {
        await host?.reject(projectId, id);
      },
      acceptRun: async (run) => (host === null ? runAcceptance({}) : runAcceptance(await host.acceptAll(projectId, documentId, run.callId))),
      rejectRun: async (run) => {
        let rejected = 0;
        for (const item of run.items) {
          for (const suggestion of item.suggestions) {
            await host?.reject(projectId, suggestion.id);
            rejected += 1;
          }
        }
        return rejected;
      },
    };
  }, [projectId, documentId, t]);
  if (waiting + stale === 0) {
    return null;
  }
  const count = t("suggestions.header.button", { count: waiting + stale });
  const tone = waiting > 0 ? "text-state-progress-text" : "text-state-outdated-text";
  const Mark = waiting > 0 ? MessageSquareDiff : History;
  const trigger = cn(
    "inline-flex h-7 shrink-0 items-center gap-1.5 rounded-[7px] px-1.5 text-caption font-medium outline-none hover:bg-glass-hover",
    "focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-glass-hover",
    tone,
  );
  const inbox = `/projects/${projectId}/suggestions?document=${encodeURIComponent(documentId)}`;
  if (own) {
    return (
      <Link to={inbox} className={trigger} title={t("suggestions.header.inView")}>
        <Mark aria-hidden className="size-3.5 shrink-0" />
        <span>{count}</span>
      </Link>
    );
  }
  const clear = (): void => {
    const host = moduleRuntime().bridge.suggestions?.() ?? null;
    void host?.clearStale?.(projectId, documentId).then(
      (cleared) => moduleRuntime().bridge.toast({ kind: "info", message: t("suggestions.cleared", { count: cleared }) }),
      () => moduleRuntime().bridge.toast({ kind: "error", message: t("suggestions.failed") }),
    );
  };
  return (
    <Popover.Root open={open} onOpenChange={setOpen}>
      <Popover.Trigger className={trigger}>
        <Mark aria-hidden className="size-3.5 shrink-0" />
        <span>{count}</span>
      </Popover.Trigger>
      <Popover.Content align="end" className="w-[30rem] max-w-[calc(100vw-2rem)]" aria-label={t("suggestions.header.title")}>
        <div data-suggestion-root="" className="flex flex-col gap-3">
          <div className="flex flex-col gap-1">
            <h2 tabIndex={-1} className="text-ui font-semibold text-balance outline-none">{t("suggestions.header.title")}</h2>
            <p className="text-caption text-pretty text-muted-foreground">{t("suggestions.header.text")}</p>
          </div>
          <div className="max-h-[min(28rem,60vh)] overflow-auto pe-1">
            <SuggestionList projectId={projectId} agents={agents} words={words} decisions={decisions} mayDecide={mayDecide} compact level={3} />
          </div>
          <div className="flex flex-wrap items-center justify-between gap-2 border-t border-border/70 pt-2">
            <Link
              to={inbox}
              onClick={() => setOpen(false)}
              className="rounded-[4px] text-caption text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
            >
              {t("suggestions.header.openInbox")}
            </Link>
            {mayDecide && stale > 0 ? (
              <StripButton onClick={clear} title={t("suggestions.clearStaleHint")}>
                <History aria-hidden className="size-3.5 text-state-outdated-text" />
                {t("suggestions.clearStale", { count: stale })}
              </StripButton>
            ) : null}
          </div>
        </div>
      </Popover.Content>
    </Popover.Root>
  );
}
