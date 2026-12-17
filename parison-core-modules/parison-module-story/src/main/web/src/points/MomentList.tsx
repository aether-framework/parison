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
 * The list of a story's moments, with the field for the next one under it.
 *
 * @packageDocumentation
 */

import { openDocument } from "@parison/module-sdk";
import type { ModuleDocumentView } from "@parison/module-sdk";
import { Button, Loading, StateIcon, cn } from "@parison/ui";
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { PointJson, StoryJson } from "../api.ts";
import { orderPoints } from "../model/points.ts";
import type { StoryPoint } from "../model/points.ts";

import { Composer } from "./Composer.tsx";
import { pointsMessages } from "./messages.ts";
import { MomentRow } from "./MomentRow.tsx";
import type { RowActions, Step } from "./MomentRow.tsx";
import { asPoint } from "./newMoments.ts";
import { gotStuck, mayBeStored } from "./keptMoments.ts";
import type { NewMoment } from "./keptMoments.ts";
import { RemovalRow } from "./RemovalRow.tsx";
import { useMomentDrag } from "./useMomentDrag.ts";
import type { Moments } from "./useMoments.ts";
import { useNames } from "./useNames.ts";

/** The properties of {@link MomentList}. */
export interface MomentListProps {
  /** The story the moments belong to. */
  readonly story: StoryJson;
  /** The moments. */
  readonly moments: Moments;
  /** Whether the person may change the story. */
  readonly canEdit: boolean;
}

/** A line of the list: a moment the server has, or one on its way. */
type Line = StoryPoint & {
  /** The moment as the server has it; `null` while it is on its way. */
  readonly stored: ModuleDocumentView<PointJson> | null;
  /** The moment on its way; `null` once the server has it. */
  readonly coming: NewMoment | null;
};

/**
 * Finds the new index of a moment after a step.
 *
 * @param from - where it is
 * @param step - the step
 * @param count - how many moments there are
 * @returns the index
 */
function stepped(from: number, step: Step, count: number): number {
  if (step === "first") return 0;
  if (step === "last") return count - 1;
  return Math.max(0, Math.min(count - 1, from + (step === "up" ? -1 : 1)));
}

/**
 * Shows the moments in order. Without any, the question what happens is the whole screen.
 *
 * @param props - the properties
 * @returns the list
 */
export function MomentList({ story, moments, canEdit }: MomentListProps): ReactElement {
  const t = pointsMessages.useT();
  const names = useNames(story);
  const { points, writing, removals, status, complete } = moments;
  const { queue, retry, takeBack } = writing;
  const scroller = useRef<HTMLDivElement>(null);
  const field = useRef<HTMLTextAreaElement>(null);
  const [said, setSaid] = useState("");

  const lines = useMemo<readonly Line[]>(() => orderPoints<Line>([
    ...points.map((point) => ({ id: point.id, content: point.content, stored: point, coming: null })),
    ...queue.map((entry) => ({ ...asPoint(entry), stored: null, coming: entry })),
  ]), [points, queue]);

  const latest = useRef({ points, moments, t });
  useEffect(() => {
    latest.current = { points, moments, t };
  });
  const refocus = useRef<{ readonly id: string; readonly part: "data-grip" | "data-open" } | null>(null);
  useLayoutEffect(() => {
    // A row that changes its place, or comes back, loses the keyboard; the person goes on where they were.
    const wanted = refocus.current;
    const element = wanted === null ? null : scroller.current?.querySelector<HTMLElement>(`[data-moment="${CSS.escape(wanted.id)}"] [${wanted.part}]`) ?? null;
    if (element === null) return;
    refocus.current = null;
    element.focus();
    element.scrollIntoView?.({ block: "nearest" });
  });

  const put = useCallback((id: string, to: number, focus: boolean): void => {
    const { points: order, moments: list, t: say } = latest.current;
    const from = order.findIndex((point) => point.id === id);
    if (from === -1 || from === to) return;
    if (focus) refocus.current = { id, part: "data-grip" };
    list.move(id, to);
    const title = order[from]?.content.title ?? "";
    setSaid(say("move.moved", { title: title.trim() === "" ? say("list.unnamed") : title, number: to + 1, count: order.length }));
  }, []);
  // The gaps on the screen also count the moments on their way; the place among the stored ones is what is saved.
  const onDrop = useCallback((id: string, gap: number): void => {
    const rows = [...(scroller.current?.querySelectorAll<HTMLElement>("[data-moment]") ?? [])].slice(0, gap).map((row) => row.dataset["moment"]);
    put(id, latest.current.points.filter((point) => point.id !== id && rows.includes(point.id)).length, false);
  }, [put]);
  const { drag, start } = useMomentDrag({ scroller, onDrop });

  const { setAfter } = writing;
  const { remove } = moments;
  const actions = useMemo<RowActions>(() => ({
    open: (id) => openDocument(id),
    step: (id, step) => {
      const order = latest.current.points;
      put(id, stepped(order.findIndex((point) => point.id === id), step, order.length), true);
    },
    grab: start,
    writeAfter: ({ content }) => {
      setAfter({ rank: content.rank, slotId: content.slotId, title: content.title });
      // The menu gives the keyboard back to its button first.
      setTimeout(() => field.current?.focus(), 0);
    },
    remove,
  }), [put, start, setAfter, remove]);

  const newest = queue.at(-1)?.id;
  useEffect(() => {
    if (newest !== undefined) scroller.current?.querySelector(`[data-moment="${CSS.escape(newest)}"]`)?.scrollIntoView?.({ block: "nearest" });
  }, [newest]);

  if (status === "loading") return <Loading pane />;
  const empty = lines.length === 0 && complete;
  const parted = lines.some((line) => line.content.slotId !== "");
  return (
    <div className="flex h-full min-h-0 flex-col">
      <div ref={scroller} className={cn("min-h-0 overflow-auto", empty && canEdit ? "flex-none" : "flex-1")}>
        <div className={cn("mx-auto flex w-full max-w-[calc(68ch+4rem)] flex-col gap-3 px-3 sm:px-8", empty && canEdit ? null : "py-6")}>
          {complete ? null : (
            <div role="alert" className="text-ui flex items-center gap-2 text-foreground">
              <StateIcon state="problem" className="shrink-0" />
              <span className="flex-1">{t("list.incomplete")}</span>
              <Button variant="secondary" size="sm" onClick={moments.retry}>{t("list.readAgain")}</Button>
            </div>
          )}
          {canEdit ? null : <p className="text-ui text-text-secondary">{t("list.readOnly")}</p>}
          {empty ? (canEdit ? null : <p className="text-reading text-foreground">{t("list.nobody")}</p>) : (
            <>
              <h1 className="text-heading flex items-baseline gap-2 px-2 text-foreground">
                {t("list.title")}
                <span className="text-ui figures font-normal text-text-secondary">{t("list.count", { count: lines.length })}</span>
              </h1>
              <ol className="flex flex-col gap-0.5">
                {lines.map((line, at) => {
                  const part = line.content.slotId;
                  const opens = parted && part !== (at === 0 ? null : lines[at - 1]?.content.slotId);
                  const removal = removals.get(line.id);
                  return (
                    <li key={line.id} data-moment={line.id} className="relative">
                      {drag !== null && drag.gap === at ? <DropLine /> : null}
                      {opens ? <p className={cn("text-ui px-2 pb-1 font-medium text-text-secondary", at === 0 ? null : "pt-5")}>{part === "" ? t("list.noPart") : names.part(part) ?? t("list.unknownPart")}</p> : null}
                      {removal !== undefined ? (
                        <RemovalRow removal={removal} names={names} moments={moments} onKept={(id) => { refocus.current = { id, part: "data-open" }; }} />
                      ) : line.stored !== null ? (
                        <MomentRow moment={line.stored} names={names} first={line.stored === points[0]} last={line.stored === points.at(-1)} dragged={drag?.id === line.id} canEdit={canEdit} actions={actions} />
                      ) : line.coming === null ? null : (
                        <ComingRow entry={line.coming} onRetry={retry} onTakeBack={(id, warned) => { takeBack(id, warned); field.current?.focus(); }} />
                      )}
                      {drag !== null && drag.gap === lines.length && at === lines.length - 1 ? <DropLine end /> : null}
                    </li>
                  );
                })}
              </ol>
            </>
          )}
        </div>
      </div>
      {canEdit || writing.text.trim() !== "" ? (
        <div key="composer" className={cn("px-3 sm:px-8", empty ? "flex-1 overflow-auto pt-[12vh] pb-8" : "shrink-0 border-t border-border py-4")}>
          <Composer writing={writing} first={empty} field={field} canEdit={canEdit} />
        </div>
      ) : null}
      <p role="status" className="sr-only">{said}</p>
    </div>
  );
}

/** The properties of {@link DropLine}. */
interface DropLineProps {
  /** Whether it stands under the row instead of over it. */
  readonly end?: boolean;
}

/**
 * Marks where a dragged moment would fall.
 *
 * @param props - the properties
 * @returns the line
 */
function DropLine({ end = false }: DropLineProps): ReactElement {
  return <span aria-hidden className={cn("pointer-events-none absolute inset-x-0 h-0.5 rounded-full bg-primary", end ? "-bottom-0.5" : "-top-0.5")} />;
}

/** The properties of {@link ComingRow}. */
interface ComingRowProps {
  /** The moment. */
  readonly entry: NewMoment;
  /** Sends it again. */
  readonly onRetry: () => void;
  /** Puts its sentence back into the field; `warned` says that the person knows the story may have it already. */
  readonly onTakeBack: (id: string, warned: boolean) => void;
}

/**
 * Shows a moment that is on its way, or why it is not.
 *
 * @param props - the properties
 * @returns the content of the row
 */
function ComingRow({ entry, onRetry, onTakeBack }: ComingRowProps): ReactElement {
  const t = pointsMessages.useT();
  const [asked, setAsked] = useState(false);
  const stuck = gotStuck(entry);
  const warning = asked && stuck && mayBeStored(entry);
  return (
    <div className="flex flex-col gap-0.5 py-1.5 pr-2 pl-10">
      <p className="text-reading wrap-anywhere text-foreground">{entry.title}</p>
      {warning ? (
        <div className="text-ui flex flex-wrap items-center gap-x-3 gap-y-1 text-foreground">
          <span role="alert" className="inline-flex items-start gap-1.5">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            {t("write.maybeSaved")}
          </span>
          <Button variant="link" size="sm" onClick={() => onTakeBack(entry.id, true)}>{t("write.takeBackAnyway")}</Button>
          <Button autoFocus variant="link" size="sm" onClick={() => setAsked(false)}>{t("write.keepTrying")}</Button>
        </div>
      ) : stuck ? (
        <div className="text-ui flex flex-wrap items-center gap-x-3 gap-y-1 text-foreground">
          <span role="alert" className="inline-flex items-start gap-1.5">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            {t("write.failed", { reason: entry.reason })}
          </span>
          <Button variant="link" size="sm" onClick={onRetry}>{t("write.retry")}</Button>
          <Button variant="link" size="sm" onClick={() => (mayBeStored(entry) ? setAsked(true) : onTakeBack(entry.id, false))}>{t("write.takeBack")}</Button>
        </div>
      ) : (
        <p className="text-caption text-text-secondary">{t("write.saving")}</p>
      )}
    </div>
  );
}
