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
 * The threads of a story: what keeps coming back, and in which moments.
 *
 * @packageDocumentation
 */

import { openDocument, stableId } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { Button, Loading, StateIcon, cn } from "@parison/ui";
import { Check, Plus, Trash2 } from "lucide-react";
import { useEffect, useId, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { ReactElement, RefObject } from "react";

import type { StoryJson, ThreadJson } from "../api.ts";
import { messages } from "../messages.ts";
import type { StoryPoint } from "../model/points.ts";
import { addThread, editThread, removeThread } from "../model/story.ts";
import type { Moments } from "../points/useMoments.ts";
import { TextList } from "../service/TextList.tsx";
import { TextPlace } from "../service/TextPlace.tsx";

import { threadMessages } from "./messages.ts";
import { THREAD_COLORS, nextColor, threadColor, threadFill } from "./palette.ts";

/** The properties of {@link ThreadList}. */
export interface ThreadListProps {
  /** The story. */
  readonly story: DocumentHandle<StoryJson>;
  /** Its moments. */
  readonly moments: Pick<Moments, "status" | "points" | "complete" | "retry">;
}

/** A deletion the server has not taken yet: the thread as it was and where it stood. */
interface Removing {
  /** The thread before it went. */
  readonly thread: ThreadJson;
  /** Its place among the threads. */
  readonly index: number;
}

/** What the list says about a thread the server kept. */
interface Kept {
  /** The thread. */
  readonly id: string;
  /** Why it is still there, in the person's language. */
  readonly text: string;
}

/**
 * Finds out from a refused save whether the server kept a thread because moments the person cannot see still move it.
 *
 * @remarks
 * The server words its refusal in English (`StoryThreads.refusal`); only the number is taken from it, so the person
 * reads the reason in their own language.
 *
 * @param message - the store's message about the refused save
 * @returns how many moments, `0` when the refusal names no number, or `null` when it is about something else
 */
function unseenMoments(message: string): number | null {
  if (!/you cannot see/.test(message)) return null;
  const count = /(\d+) moments? you cannot see/.exec(message)?.[1];
  return count === undefined ? 0 : Number(count);
}

/**
 * Shows the threads, each with its name, its question, its color and the moments that carry it.
 *
 * @param props - the properties
 * @returns the threads
 */
export function ThreadList({ story, moments }: ThreadListProps): ReactElement {
  const t = threadMessages.useT();
  const shared = messages.useT();
  const id = useId();
  const area = useRef<HTMLDivElement>(null);
  const begun = useRef<string | null>(null);
  useLayoutEffect(() => {
    if (begun.current === null) return;
    const name = area.current?.querySelector<HTMLTextAreaElement>(`[data-thread="${CSS.escape(begun.current)}"] textarea`);
    if (name === null || name === undefined) return;
    begun.current = null;
    name.focus();
  });
  const threads = story.held.threads;
  const removing = useRef<Removing | null>(null);
  const [kept, setKept] = useState<Kept | null>(null);
  const keptText = useRef<HTMLParagraphElement>(null);
  useEffect(() => {
    // A deletion the server refuses because unseen moments still move the thread puts the thread back where it stood
    // and says why, so the story saves again instead of failing on every later change.
    const removal = removing.current;
    if (removal === null) return;
    const state = story.saveState;
    if (state.status === "saved") {
      removing.current = null;
      return;
    }
    if (state.status !== "failed" || state.retryable) return;
    removing.current = null;
    const count = unseenMoments(state.message);
    if (count === null || story.content.threads.some((entry) => entry.id === removal.thread.id)) return;
    const name = removal.thread.name.trim() === "" ? t("threads.unnamed") : removal.thread.name;
    story.change((content) => content.threads.some((entry) => entry.id === removal.thread.id) ? content : {
      ...content,
      threads: [...content.threads.slice(0, removal.index), removal.thread, ...content.threads.slice(removal.index)],
    }, { label: t("threads.keptLabel", { name }) });
    setKept({ id: removal.thread.id, text: count === 0 ? t("threads.unseen", { name }) : t("threads.unseenCount", { name, count }) });
  }, [story, t]);
  useLayoutEffect(() => {
    // The thread came back where it stood: the reason takes the focus, unless the person has moved on elsewhere.
    if (kept === null) return;
    const active = document.activeElement;
    if (active === null || active === document.body || area.current?.contains(active) === true) keptText.current?.focus();
  }, [kept]);
  /**
   * Remembers a deletion until the server has taken it.
   *
   * @param thread - the thread being deleted
   */
  const onRemove = (thread: ThreadJson): void => {
    setKept(null);
    removing.current = { thread, index: threads.findIndex((entry) => entry.id === thread.id) };
  };
  /** Adds a thread and puts the keyboard into its name. */
  const add = (): void => {
    const thread: ThreadJson = { id: stableId(), name: "", color: nextColor(threads.map((entry) => entry.color)), question: "" };
    begun.current = thread.id;
    story.change((content) => addThread(content, thread), { label: t("threads.add") });
  };
  if (moments.status === "loading") return <Loading pane />;
  return (
    <div className="h-full min-h-0 overflow-auto">
      <div ref={area} className={cn("mx-auto flex w-full max-w-[calc(68ch+4rem)] flex-col gap-6 px-5 py-6 sm:px-8", threads.length === 0 ? "sm:pt-[12vh]" : null)}>
        <div className="flex flex-col gap-2">
          <h1 id={`${id}-title`} className={cn("text-balance text-foreground", threads.length === 0 ? "text-title" : "text-heading")}>
            {threads.length > 0 ? t("threads.title") : story.canEdit ? t("threads.none") : t("threads.nobody")}
          </h1>
          <p className="text-ui text-pretty text-text-secondary">{t("threads.why")}</p>
          {story.canEdit ? null : <p className="text-ui text-pretty text-text-secondary">{shared("field.readOnly")}</p>}
        </div>
        {moments.complete ? null : (
          <p role="alert" className="text-ui flex items-start gap-2 text-foreground">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            {t("threads.unread")}
          </p>
        )}
        <TextList document={story} read={(content) => content.threads} labelledBy={`${id}-title`} className="flex flex-col divide-y divide-border empty:hidden">
          {(thread) => <ThreadEntry story={story} thread={thread} moments={moments} onRemove={onRemove} kept={kept?.id === thread.id ? kept.text : null} keptRef={keptText} />}
        </TextList>
        {story.canEdit ? (
          <Button variant={threads.length === 0 ? "primary" : "secondary"} className="self-start" onClick={add}>
            <Plus aria-hidden />
            {t("threads.add")}
          </Button>
        ) : null}
      </div>
    </div>
  );
}

/** The properties of {@link ThreadEntry}. */
interface ThreadEntryProps extends ThreadListProps {
  /** The thread. */
  readonly thread: ThreadJson;
  /** Called right before the thread is deleted. */
  readonly onRemove: (thread: ThreadJson) => void;
  /** Why the server kept the thread when it was deleted, or `null`. */
  readonly kept: string | null;
  /** Takes the paragraph that says why the thread was kept. */
  readonly keptRef: RefObject<HTMLParagraphElement | null>;
}

/**
 * Shows one thread.
 *
 * @param props - the properties
 * @returns its fields and its moments
 */
function ThreadEntry({ story, thread, moments, onRemove, kept, keptRef }: ThreadEntryProps): ReactElement {
  const t = threadMessages.useT();
  const id = useId();
  const [refused, setRefused] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const uses = useMemo<readonly StoryPoint[]>(() => moments.points.filter((point) => point.content.threads.some((entry) => entry.id === thread.id)), [moments.points, thread.id]);
  const name = thread.name.trim() === "" ? t("threads.unnamed") : thread.name;
  /**
   * Deletes the thread if no moment belongs to it, and says so otherwise; one with a name or a question asks first.
   *
   * @param confirmed - whether the person has answered that question
   */
  const remove = (confirmed: boolean): void => {
    if (!moments.complete || uses.length > 0) {
      setRefused(true);
      return;
    }
    if (!confirmed && (thread.name.trim() !== "" || thread.question.trim() !== "")) {
      setConfirming(true);
      return;
    }
    setConfirming(false);
    onRemove(thread);
    story.change((content) => {
      const removal = removeThread(content, thread.id, moments.points);
      return removal.kind === "removed" ? removal.story : content;
    }, { label: t("threads.removed", { name }) });
  };
  return (
    <section data-thread={thread.id} aria-label={name} className="flex flex-col gap-4 py-6">
      <div className="flex flex-col gap-1.5">
        <p id={`${id}-name`} className="text-ui font-medium text-foreground">{t("threads.name")}</p>
        <TextPlace document={story} path={["threads", { id: thread.id }, "name"]} rows={1} labelledBy={`${id}-name`} changeLabel={t("threads.name")} className="min-h-0" read={(content) => content.threads.find((entry) => entry.id === thread.id)?.name ?? ""} write={(content, text) => editThread(content, thread.id, { name: text })} />
      </div>
      <div className="flex flex-col gap-1.5">
        <p id={`${id}-question`} className="text-ui font-medium text-foreground">{t("threads.question")}</p>
        <TextPlace document={story} path={["threads", { id: thread.id }, "question"]} rows={1} labelledBy={`${id}-question`} changeLabel={t("threads.question")} className="min-h-0" read={(content) => content.threads.find((entry) => entry.id === thread.id)?.question ?? ""} write={(content, text) => editThread(content, thread.id, { question: text })} />
      </div>
      <Swatches name={`${id}-color`} value={thread.color} disabled={!story.canEdit} onChange={(color) => story.change((content) => editThread(content, thread.id, { color }), { label: t("threads.recolored") })} />
      <div className="flex flex-wrap items-start justify-between gap-3">
        {uses.length === 0 ? <p className="text-ui text-text-secondary">{t("threads.empty")}</p> : (
          <div className="flex min-w-0 flex-1 flex-col gap-1">
            <p id={`${id}-uses`} className="text-ui text-text-secondary">{t("threads.moments")}</p>
            <ol aria-labelledby={`${id}-uses`} className="flex flex-col items-start">
              {uses.map((point) => (
                <li key={point.id} className="max-w-full">
                  <Button variant="link" size="sm" className="h-auto min-h-7 text-left whitespace-normal wrap-anywhere" onClick={() => openDocument(point.id)}>
                    {point.content.title.trim() === "" ? t("threads.momentUnnamed") : point.content.title}
                  </Button>
                </li>
              ))}
            </ol>
          </div>
        )}
        {story.canEdit ? (
          <Button variant="tertiary" size="sm" onClick={() => remove(false)}>
            <Trash2 aria-hidden />
            {t("threads.remove")}
          </Button>
        ) : null}
      </div>
      <div role="status" className="empty:hidden">
        {confirming ? (
          <div className="flex flex-col items-start gap-2">
            <p className="text-ui flex items-start gap-2 text-foreground">
              <StateIcon state="problem" className="mt-0.5 shrink-0" />
              {t("threads.confirm")}
            </p>
            <div className="flex flex-wrap gap-2">
              <Button variant="secondary" size="sm" onClick={() => remove(true)}>{t("threads.confirmYes")}</Button>
              <Button variant="tertiary" size="sm" onClick={() => setConfirming(false)}>{t("threads.confirmNo")}</Button>
            </div>
          </div>
        ) : null}
        {refused && (!moments.complete || uses.length > 0) ? (
          <p className="text-ui flex items-start gap-2 text-foreground">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            {moments.complete ? t("threads.inUse", { count: uses.length }) : t("threads.cannotTell")}
          </p>
        ) : null}
        {kept === null ? null : (
          <p ref={keptRef} tabIndex={-1} className="text-ui flex items-start gap-2 text-foreground outline-none">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            {kept}
          </p>
        )}
      </div>
    </section>
  );
}

/** The properties of {@link Swatches}. */
interface SwatchesProps {
  /** Groups the choices in the page. */
  readonly name: string;
  /** The key the thread stores. */
  readonly value: string;
  /** Whether the color cannot be changed. */
  readonly disabled: boolean;
  /** Takes another color. */
  readonly onChange: (color: string) => void;
}

/**
 * Offers the colors, each with its name.
 *
 * @param props - the properties
 * @returns the choices
 */
function Swatches({ name, value, disabled, onChange }: SwatchesProps): ReactElement {
  const t = threadMessages.useT();
  const chosen = threadColor(value);
  return (
    <fieldset disabled={disabled} className="flex flex-col gap-1.5">
      <legend className="text-ui pb-1.5 font-medium text-foreground">
        {t("threads.color")}
        <span className="pl-2 font-normal text-text-secondary">{t(`colors.${chosen}`)}</span>
      </legend>
      <div className="flex flex-wrap gap-1">
        {THREAD_COLORS.map((color) => (
          <label key={color} title={t(`colors.${color}`)} className="relative grid size-8 cursor-pointer place-items-center rounded-full has-focus-visible:outline-2 has-focus-visible:outline-ring">
            <input type="radio" name={name} value={color} checked={color === chosen} onChange={() => onChange(color)} aria-label={t(`colors.${color}`)} className="absolute inset-0 cursor-pointer appearance-none rounded-full outline-none" />
            <span aria-hidden className={cn("pointer-events-none grid size-6 place-items-center rounded-full forced-color-adjust-none", threadFill(color))}>
              {color === chosen ? <Check className="size-4 text-background" /> : null}
            </span>
          </label>
        ))}
      </div>
    </fieldset>
  );
}
