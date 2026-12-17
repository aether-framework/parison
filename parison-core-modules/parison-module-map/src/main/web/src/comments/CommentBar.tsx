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
 * The bar of the comment tool above the map: which mark the next gesture draws, the sketch's color, taking marks back,
 * and the way to the composer.
 *
 * @packageDocumentation
 */

import { useViewState } from "@parison/module-sdk";
import { Button, IconButton } from "@parison/ui";
import { Check, Grid2x2, Lasso, MessageSquarePlus, MoveUpRight, PenLine, SquareDashed, Trash2, Undo2, X } from "lucide-react";
import { useCallback, useId, useSyncExternalStore } from "react";
import type { KeyboardEvent as ReactKeyboardEvent, ReactElement, ReactNode } from "react";

import { messages } from "../messages.ts";
import { SKETCH_COLORS } from "./region.ts";
import type { MarkKind } from "./region.ts";
import { useMapComments } from "./useMapComments.tsx";

/** The icons of the kinds of mark. */
const KIND_ICONS: Readonly<Record<MarkKind, ReactNode>> = {
  rect: <SquareDashed />,
  cells: <Grid2x2 />,
  lasso: <Lasso />,
  arrow: <MoveUpRight />,
  sketch: <PenLine />,
};

/** The kinds of mark, in the bar's order. */
const KINDS: readonly MarkKind[] = ["rect", "cells", "lasso", "arrow", "sketch"];

/**
 * Moves the choice of a radio group with the arrow keys, Home and End, as the radio pattern asks: the focus moves to
 * the next radio and checks it.
 *
 * @param event - the key
 * @param values - the group's values, in order
 * @param current - the checked value
 * @param choose - checks a value
 */
function arrowChoice<T>(event: ReactKeyboardEvent<HTMLElement>, values: readonly T[], current: T, choose: (value: T) => void): void {
  const at = values.indexOf(current);
  const next =
    event.key === "ArrowRight" || event.key === "ArrowDown"
      ? (at + 1) % values.length
      : event.key === "ArrowLeft" || event.key === "ArrowUp"
        ? (at - 1 + values.length) % values.length
        : event.key === "Home"
          ? 0
          : event.key === "End"
            ? values.length - 1
            : -1;
  const value = values[next];
  if (next < 0 || value === undefined) {
    return;
  }
  event.preventDefault();
  choose(value);
  const radios = [...(event.currentTarget.querySelectorAll<HTMLElement>("[role='radio']") ?? [])];
  radios[next]?.focus();
}

/**
 * A thin rule between the bar's groups.
 *
 * @returns the rule
 */
function Rule(): ReactElement {
  return <span aria-hidden className="mx-1 h-4 w-px shrink-0 bg-border" />;
}

/**
 * The comment tool's bar.
 *
 * @param props - whether the comment tool is chosen, and how to leave it for the tool that selects
 * @returns the bar, or nothing while another tool is chosen or the person may not comment
 */
export function CommentBar(props: { readonly active: boolean; readonly onLeave: () => void }): ReactElement | null {
  const t = messages.useT();
  const comments = useMapComments();
  const draft = comments?.draft ?? null;
  const subscribe = useCallback((listener: () => void) => draft?.subscribe(listener) ?? (() => undefined), [draft]);
  const read = useCallback(() => draft?.version ?? 0, [draft]);
  useSyncExternalStore(subscribe, read, read);
  const [, setTab] = useViewState<string | null>("dockTab", null);
  const [, setOpen] = useViewState<boolean | null>("dockOpen", null);
  const hintId = useId();
  if (!props.active || comments === null || draft === null || !comments.canComment) {
    return null;
  }
  const kind = draft.kind;
  const pending = draft.pending;
  const closable = pending !== null && (pending.kind === "lasso" || pending.kind === "sketch");
  const count = draft.marks.length;
  const write = (): void => {
    draft.finish();
    comments.setComposing(true);
    setTab("comments");
    setOpen(true);
  };

  return (
    <div
      role="toolbar"
      aria-label={t("comments.bar.label")}
      aria-describedby={hintId}
      className="flex h-10 shrink-0 flex-nowrap items-center gap-1 overflow-x-auto overflow-y-hidden border-b border-border/70 bg-card px-2 [scrollbar-width:thin] max-md:me-14"
    >
      <div role="radiogroup" aria-label={t("comments.bar.label")} className="flex items-center gap-0.5" onKeyDown={(event) => arrowChoice(event, KINDS, kind, (value) => draft.setKind(value))}>
        {KINDS.map((each) => (
          <IconButton
            key={each}
            role="radio"
            aria-checked={kind === each}
            tabIndex={kind === each ? 0 : -1}
            label={t(`comments.bar.kinds.${each}`)}
            icon={KIND_ICONS[each]}
            tooltip
            className="aria-checked:bg-glass-selected aria-checked:text-foreground"
            onClick={() => draft.setKind(each)}
          />
        ))}
      </div>
      {kind === "sketch" ? (
        <>
          <Rule />
          <div
            role="radiogroup"
            aria-label={t("comments.bar.colorGroup")}
            className="flex items-center gap-1"
            onKeyDown={(event) => arrowChoice(event, SKETCH_COLORS.map((each) => each.color), draft.color, (value) => draft.setColor(value))}
          >
            {SKETCH_COLORS.map((each) => (
              <button
                key={each.color}
                type="button"
                role="radio"
                aria-checked={draft.color === each.color}
                tabIndex={draft.color === each.color ? 0 : -1}
                aria-label={t("comments.bar.color", { color: t(`comments.bar.colors.${each.name}`) })}
                title={t(`comments.bar.colors.${each.name}`)}
                onClick={() => draft.setColor(each.color)}
                className="grid size-7 shrink-0 place-items-center rounded-full outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
              >
                <span
                  aria-hidden
                  className="grid size-4 place-items-center rounded-full border border-field-edge"
                  style={{ backgroundColor: each.color }}
                >
                  {draft.color === each.color ? <Check className="size-3 text-[#12161d]" strokeWidth={3} /> : null}
                </span>
              </button>
            ))}
          </div>
        </>
      ) : null}
      <Rule />
      {closable ? <IconButton label={t("comments.bar.close")} icon={<Check />} tooltip onClick={() => draft.finish()} /> : null}
      <IconButton label={t("comments.bar.undo")} icon={<Undo2 />} tooltip disabled={count === 0 && pending === null} onClick={() => draft.undo()} />
      <IconButton label={t("comments.bar.clear")} icon={<Trash2 />} tooltip disabled={count === 0 && pending === null} onClick={() => draft.clear()} />
      <span className="ms-1 shrink-0 whitespace-nowrap text-caption text-text-secondary" aria-live="polite">
        {count === 0 ? t("comments.bar.none") : t("comments.bar.marks", { count })}
      </span>
      <p id={hintId} className="ms-2 hidden min-w-0 flex-1 truncate text-caption text-text-secondary xl:block" title={t(`comments.bar.hints.${kind}`)}>
        {t(`comments.bar.hints.${kind}`)}
      </p>
      <span className="min-w-2 flex-1 xl:hidden" />
      {comments.composing ? null : (
        <Button type="button" size="sm" className="shrink-0 gap-1.5" onClick={write}>
          <MessageSquarePlus aria-hidden />
          {t("comments.bar.write")}
        </Button>
      )}
      {/* The way out a pointer finds where the tool's work is shown; Escape does the same on the map. */}
      <Button type="button" size="sm" variant="tertiary" className="shrink-0 gap-1.5" title={t("comments.bar.doneHint")} aria-keyshortcuts="Escape" onClick={props.onLeave}>
        <X aria-hidden />
        {t("comments.bar.done")}
      </Button>
    </div>
  );
}
