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
 * Where a person reviews what agents proposed on a map: the list of every proposal by run in the dock, and the bar
 * over the map for the one looked at, each with accept and reject.
 *
 * @packageDocumentation
 */

import { useViewState } from "@parison/module-sdk";
import { Button, cn, IconButton } from "@parison/ui";
import { Bot, ChevronLeft, ChevronRight, History, X } from "lucide-react";
import { useRef } from "react";
import type { KeyboardEvent as ReactKeyboardEvent, ReactElement } from "react";

import { messages } from "../messages.ts";
import type { ReviewItem } from "./review.ts";
import { useSuggestionReview } from "./useSuggestionReview.ts";
import type { SuggestionReview } from "./useSuggestionReview.ts";

/**
 * The icon of an item's state: the agent's mark while it waits, the history mark once outdated.
 *
 * @param props - the item
 * @returns the icon
 */
function StateIcon(props: { readonly item: ReviewItem }): ReactElement {
  return props.item.status === "OPEN" ? (
    <Bot aria-hidden className="mt-0.5 size-4 shrink-0 text-state-progress-text" />
  ) : (
    <History aria-hidden className="mt-0.5 size-4 shrink-0 text-state-outdated-text" />
  );
}

/**
 * The decisions on one item: accept and reject while it waits, reject alone with the reason once outdated.
 *
 * @param props - the review, the item, and whether Accept is the view's one filled button (in the bar over the map;
 *   the list beside it then offers it plainly)
 * @returns the buttons
 */
function Decide(props: { readonly review: SuggestionReview; readonly item: ReviewItem; readonly primary: boolean }): ReactElement {
  const t = messages.useT();
  const { review, item } = props;
  return (
    <div className="flex flex-wrap items-center gap-1.5">
      {item.status === "OPEN" ? (
        <Button size="sm" variant={props.primary ? "primary" : "secondary"} disabled={review.busy} onClick={() => void review.accept(item)} data-review-accept="">
          {t("review.accept")}
        </Button>
      ) : null}
      <Button size="sm" variant="secondary" disabled={review.busy} onClick={() => void review.reject(item)} data-review-reject="">
        {t("review.reject")}
      </Button>
    </div>
  );
}

/**
 * What an item says beyond its headline: the agent's reason, why it is outdated, why it does not show.
 *
 * @param props - the review, the item, and whether to say the agent's reason (the list says it once per run)
 * @returns the lines, or nothing
 */
function Details(props: { readonly review: SuggestionReview; readonly item: ReviewItem; readonly reason: boolean }): ReactElement | null {
  const t = messages.useT();
  const { review, item } = props;
  const hidden = review.hiddenWhy(item);
  const reason = props.reason ? item.reason : null;
  if (reason === null && item.status === "OPEN" && hidden === null) {
    return null;
  }
  return (
    <div className="flex flex-col gap-1 text-caption">
      {reason === null ? null : <p className="text-pretty text-text-secondary">{t("review.reason", { reason })}</p>}
      {item.status === "STALE" ? <p className="text-pretty text-state-outdated-text">{t("review.outdatedNote")}</p> : null}
      {hidden === null ? null : <p className="text-pretty text-text-secondary">{hidden}</p>}
    </div>
  );
}

/**
 * The dock's list of every proposal on the map, by the run of the agent's work it came from.
 *
 * @remarks
 * The arrow keys move between the proposals, Home and End to the first and the last; a proposal chosen in the list
 * is brought into view on the map and marked there, and its decisions open under it.
 *
 * @returns the panel
 */
export function SuggestionsPanel(): ReactElement {
  const t = messages.useT();
  const review = useSuggestionReview();
  const [shown, setShown] = useViewState("suggestionsShown", true);
  const listRef = useRef<HTMLUListElement | null>(null);
  if (review === null || review.items.length === 0) {
    return <p className="px-3 py-4 text-ui text-text-secondary">{t("review.empty")}</p>;
  }
  const onKeyDown = (event: ReactKeyboardEvent<HTMLUListElement>): void => {
    const rows = [...(listRef.current?.querySelectorAll<HTMLButtonElement>("[data-review-row]") ?? [])];
    const at = rows.indexOf(document.activeElement as HTMLButtonElement);
    let next = -1;
    if (event.key === "ArrowDown") {
      next = Math.min(rows.length - 1, at + 1);
    } else if (event.key === "ArrowUp") {
      next = Math.max(0, at - 1);
    } else if (event.key === "Home") {
      next = 0;
    } else if (event.key === "End") {
      next = rows.length - 1;
    }
    const row = rows[next];
    if (next !== -1 && row !== undefined) {
      event.preventDefault();
      row.focus();
      review.focus(row.dataset.reviewRow ?? null);
    }
  };
  const focusedKey = review.focused?.key ?? null;
  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border/70 px-3 py-2">
        <h3 className="text-ui font-medium text-foreground">{t("review.title")}</h3>
        {review.outdated > 0 ? (
          <Button size="sm" variant="tertiary" disabled={review.busy} onClick={() => void review.clearOutdated()}>
            <History aria-hidden className="text-state-outdated-text" />
            {t("review.clearOutdated", { count: review.outdated })}
          </Button>
        ) : null}
      </div>
      {shown ? null : (
        <div className="flex flex-wrap items-center gap-2 border-b border-border/70 px-3 py-2 text-caption text-text-secondary">
          <span className="min-w-0 flex-1 text-pretty">{t("review.hiddenAll")}</span>
          <Button size="sm" variant="secondary" onClick={() => setShown(true)}>
            {t("suggestions.show")}
          </Button>
        </div>
      )}
      {/* The bar over the map says what became of a decision while a proposal is looked at; the list says it otherwise. */}
      <p role="status" className="sr-only">
        {review.focused === null ? review.said : ""}
      </p>
      <ul ref={listRef} onKeyDown={onKeyDown} aria-label={t("review.title")} className="flex min-h-0 flex-1 flex-col overflow-y-auto py-1">
        {review.runs.map((run) => (
          <li key={run.callId} className="flex flex-col border-b border-border/50 py-1 last:border-b-0">
            <div className="flex items-start gap-2 px-3 pt-1.5 pb-1">
              <div className="flex min-w-0 flex-1 flex-col">
                <span className="truncate text-caption font-medium text-text-secondary">{t("review.run", { agent: review.agentName(run.agent) })}</span>
                {run.reason === null ? null : <span className="text-pretty text-caption text-text-secondary">{t("review.reason", { reason: run.reason })}</span>}
              </div>
              {run.open > 1 ? (
                <Button size="sm" variant="tertiary" disabled={review.busy} onClick={() => void review.acceptRun(run.callId)}>
                  {t("review.acceptRun", { count: run.open })}
                </Button>
              ) : null}
            </div>
            <ul className="flex flex-col">
              {run.items.map((item) => {
                const focused = item.key === focusedKey;
                return (
                  <li key={item.key} data-review-item={item.key} className={cn("flex flex-col gap-1.5 px-2 pb-1", focused && "bg-glass-selected")}>
                    <button
                      type="button"
                      data-review-row={item.key}
                      aria-current={focused ? "true" : undefined}
                      tabIndex={focused || (focusedKey === null && item === review.items[0]) ? 0 : -1}
                      onClick={() => review.focus(focused ? null : item.key)}
                      className="flex w-full items-start gap-2 rounded-[7px] px-1 py-1.5 text-start text-ui text-foreground outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                    >
                      <StateIcon item={item} />
                      <span className="min-w-0 flex-1 text-pretty">{review.summarize(item)}</span>
                    </button>
                    {focused ? (
                      <div className="flex flex-col gap-2 ps-7 pe-1 pb-1.5">
                        <Details review={review} item={item} reason={item.reason !== run.reason} />
                        <Decide review={review} item={item} primary={false} />
                      </div>
                    ) : null}
                  </li>
                );
              })}
            </ul>
          </li>
        ))}
      </ul>
      <p className="border-t border-border/70 px-3 py-2 text-caption text-text-secondary">{t("review.keys")}</p>
    </div>
  );
}

/**
 * The bar over the map for the proposal looked at: what it proposes, its decisions, and the way to the next one.
 *
 * @remarks
 * Opaque and docked to the map's bottom edge beside the overview, so it costs the map no blur and never covers the middle where the
 * proposal is brought into view. Escape inside it ends the look; N and Shift+N on the map step on.
 *
 * @returns the bar, or nothing while no proposal is looked at
 */
export function SuggestionBar(): ReactElement | null {
  const t = messages.useT();
  const review = useSuggestionReview();
  const item = review?.focused ?? null;
  if (review === null || item === null) {
    return null;
  }
  const index = review.items.indexOf(item) + 1;
  const run = review.runs.find((entry) => entry.callId === item.callId);
  return (
    <section
      aria-label={t("review.bar")}
      data-suggestion-bar=""
      onKeyDown={(event) => {
        if (event.key === "Escape") {
          event.preventDefault();
          event.stopPropagation();
          review.focus(null);
        }
      }}
      className="pointer-events-auto absolute start-3 end-3 bottom-3 z-10 flex max-w-[640px] md:end-60 flex-col gap-2 rounded-[12px] border border-border bg-card px-3 py-2.5 shadow-[0_18px_40px_-24px_rgb(0_0_0/0.55)]"
    >
      <div className="flex items-start gap-2">
        <StateIcon item={item} />
        <p aria-live="polite" className="min-w-0 flex-1 text-pretty text-ui text-foreground">
          {review.describe(item)}
        </p>
        <div className="flex shrink-0 items-center gap-0.5">
          <IconButton label={t("review.previous")} icon={<ChevronLeft />} tooltip disabled={review.items.length < 2} onClick={() => review.step(-1)} />
          <span className="figures min-w-12 text-center text-caption text-text-secondary">{t("review.position", { index, count: review.items.length })}</span>
          <IconButton label={t("review.next")} icon={<ChevronRight />} tooltip disabled={review.items.length < 2} onClick={() => review.step(1)} />
          <IconButton label={t("review.close")} icon={<X />} tooltip onClick={() => review.focus(null)} />
        </div>
      </div>
      <div className="ps-6">
        <Details review={review} item={item} reason />
      </div>
      <div className="flex flex-wrap items-center gap-1.5 ps-6">
        <Decide review={review} item={item} primary />
        {run !== undefined && run.open > 1 && item.status === "OPEN" ? (
          <Button size="sm" variant="tertiary" disabled={review.busy} onClick={() => void review.acceptRun(item.callId)}>
            {t("review.acceptRun", { count: run.open })}
          </Button>
        ) : null}
      </div>
      {/* What became of the last decision, on a line of its own, so a long refusal reads as a sentence. */}
      <p role="status" className="ps-6 text-pretty text-caption text-text-secondary empty:hidden">
        {review.said}
      </p>
    </section>
  );
}
