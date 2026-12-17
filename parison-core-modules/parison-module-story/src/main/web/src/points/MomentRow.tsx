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
 * One moment of the list: its sentence, what else it says in a line, and what the person can do with it.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import type { ModuleDocumentView } from "@parison/module-sdk";
import { Button, DropdownMenu, cn } from "@parison/ui";
import { ArrowDown, ArrowDownToLine, ArrowUp, ArrowUpToLine, Check, CornerDownRight, Ellipsis, GripVertical, SquareArrowOutUpRight, Trash2 } from "lucide-react";
import { memo, useMemo } from "react";
import type { KeyboardEvent, PointerEvent, ReactElement } from "react";

import type { PointJson } from "../api.ts";
import { ThreadMark } from "../threads/ThreadMark.tsx";

import { pointsMessages } from "./messages.ts";
import type { Names } from "./useNames.ts";

/** A step of a moment through the list. */
export type Step = "up" | "down" | "first" | "last";

/** What a row can ask of its list. */
export interface RowActions {
  /** Opens a moment. */
  readonly open: (id: string) => void;
  /** Moves a moment by a step. */
  readonly step: (id: string, step: Step) => void;
  /** Starts to drag a moment. */
  readonly grab: (event: PointerEvent<HTMLElement>, id: string) => void;
  /** Writes the next moment after this one. */
  readonly writeAfter: (moment: ModuleDocumentView<PointJson>) => void;
  /** Deletes a moment. */
  readonly remove: (moment: ModuleDocumentView<PointJson>) => void;
}

/** The properties of {@link MomentRow}. */
export interface MomentRowProps {
  /** The moment. */
  readonly moment: ModuleDocumentView<PointJson>;
  /** The names of what it refers to. */
  readonly names: Names;
  /** Whether it is the first of the list. */
  readonly first: boolean;
  /** Whether it is the last. */
  readonly last: boolean;
  /** Whether the person is dragging it. */
  readonly dragged: boolean;
  /** Whether the list can be changed. */
  readonly canEdit: boolean;
  /** What the row can ask; the same object all the time. */
  readonly actions: RowActions;
}

/** The keys that move a moment while its grip has the keyboard. */
const STEPS: Readonly<Record<string, Step>> = { ArrowUp: "up", ArrowDown: "down", Home: "first", End: "last" };

/**
 * Compares what a row shows. Every reading of the list makes new objects of all moments, also of those that are as
 * they were.
 *
 * @param before - what it was drawn with
 * @param now - what it would be drawn with
 * @returns whether it looks the same
 */
function sameRow({ moment: one, ...before }: MomentRowProps, { moment: other, ...now }: MomentRowProps): boolean {
  return one.id === other.id && one.version === other.version && one.content === other.content
    && before.names === now.names && before.actions === now.actions
    && before.first === now.first && before.last === now.last && before.dragged === now.dragged && before.canEdit === now.canEdit;
}

/**
 * Shows a moment. It is drawn again only when something about it changed, so that a long list stays quick.
 *
 * @param props - the properties
 * @returns the content of the row
 */
export const MomentRow = memo(function MomentRow({ moment, names, first, last, dragged, canEdit, actions }: MomentRowProps): ReactElement {
  const t = pointsMessages.useT();
  const { id, content } = moment;
  const title = content.title.trim() === "" ? t("list.unnamed") : content.title;
  /**
   * Moves the moment with the keyboard.
   *
   * @param event - the key
   */
  const onKeyDown = (event: KeyboardEvent): void => {
    const step = STEPS[event.key];
    if (step === undefined || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey) return;
    event.preventDefault();
    actions.step(id, step);
  };
  return (
    <div className={cn("group flex items-start gap-1 rounded-control transition-colors hover:bg-glass-hover motion-reduce:transition-none", dragged && "opacity-50")}>
      {canEdit ? (
        <button
          type="button"
          data-grip
          aria-label={t("move.handle", { title })}
          title={t("move.keys")}
          onPointerDown={(event) => actions.grab(event, id)}
          onKeyDown={onKeyDown}
          className="grid size-9 shrink-0 cursor-grab touch-none place-items-center rounded-control text-text-secondary focus-visible:outline-2 focus-visible:outline-ring active:cursor-grabbing"
        >
          <GripVertical aria-hidden className="size-4" />
        </button>
      ) : null}
      <div className={cn("flex min-w-0 flex-1 flex-col gap-0.5 py-1.5", canEdit ? null : "pl-2")}>
        <button
          type="button"
          data-open
          onClick={() => actions.open(id)}
          className="text-reading cursor-pointer rounded-control text-left wrap-anywhere text-foreground underline-offset-4 hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring"
        >
          {title}
        </button>
        {content.summary.trim() === "" ? null : <p className="text-ui line-clamp-2 wrap-anywhere text-text-secondary">{content.summary}</p>}
        <Details content={content} names={names} />
      </div>
      {canEdit ? (
        <DropdownMenu.Root>
          <DropdownMenu.Trigger asChild>
            <Button variant="tertiary" size="icon" className="shrink-0" aria-label={t("move.menu", { title })}>
              <Ellipsis aria-hidden />
            </Button>
          </DropdownMenu.Trigger>
          <DropdownMenu.Content align="end">
            <DropdownMenu.Item onSelect={() => actions.open(id)}><SquareArrowOutUpRight aria-hidden />{t("move.open")}</DropdownMenu.Item>
            <DropdownMenu.Item onSelect={() => actions.writeAfter(moment)}><CornerDownRight aria-hidden />{t("move.writeAfter")}</DropdownMenu.Item>
            <DropdownMenu.Separator />
            <DropdownMenu.Item disabled={first} onSelect={() => actions.step(id, "up")}><ArrowUp aria-hidden />{t("move.up")}</DropdownMenu.Item>
            <DropdownMenu.Item disabled={last} onSelect={() => actions.step(id, "down")}><ArrowDown aria-hidden />{t("move.down")}</DropdownMenu.Item>
            <DropdownMenu.Item disabled={first} onSelect={() => actions.step(id, "first")}><ArrowUpToLine aria-hidden />{t("move.first")}</DropdownMenu.Item>
            <DropdownMenu.Item disabled={last} onSelect={() => actions.step(id, "last")}><ArrowDownToLine aria-hidden />{t("move.last")}</DropdownMenu.Item>
            <DropdownMenu.Separator />
            <DropdownMenu.Item onSelect={() => actions.remove(moment)}><Trash2 aria-hidden />{t("remove.action")}</DropdownMenu.Item>
          </DropdownMenu.Content>
        </DropdownMenu.Root>
      ) : null}
    </div>
  );
}, sameRow);

/** The properties of {@link Details}. */
interface DetailsProps {
  /** The moment. */
  readonly content: PointJson;
  /** The names. */
  readonly names: Names;
}

/**
 * Says in one line who appears, which threads it carries, how many notes it has and how settled it is; nothing for a
 * moment that is only a sentence.
 *
 * @param props - the properties
 * @returns the line, or `null`
 */
function Details({ content, names }: DetailsProps): ReactElement | null {
  const t = pointsMessages.useT();
  const language = useLanguage();
  const list = useMemo(() => new Intl.ListFormat(language, { type: "conjunction" }), [language]);
  const people = content.people.map((person) => names.person(person.character.character.document)).filter((name) => name !== null);
  const settled = content.state === "agreed" ? t("list.agreed") : content.state === "drafted" ? t("list.drafted") : null;
  if (people.length + content.threads.length + content.notes.length === 0 && settled === null) return null;
  return (
    <div className="text-caption flex flex-wrap items-center gap-x-3 gap-y-0.5 text-text-secondary">
      {content.threads.map(({ id }) => {
        const thread = names.thread(id);
        return thread === null ? null : <ThreadMark key={id} name={thread.name.trim() === "" ? t("list.threadUnnamed") : thread.name} color={thread.color} className="max-w-48" />;
      })}
      {people.length === 0 ? null : <span className="wrap-anywhere">{t("list.people", { names: list.format(people) })}</span>}
      {content.notes.length === 0 ? null : <span>{t("list.notes", { count: content.notes.length })}</span>}
      {settled === null ? null : <span className="inline-flex items-center gap-1"><Check aria-hidden className="size-3" />{settled}</span>}
    </div>
  );
}
