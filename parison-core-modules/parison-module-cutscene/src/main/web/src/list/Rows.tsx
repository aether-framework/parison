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
 * The rows of the list as they are drawn. Each follows the marks by itself, so marking one redraws two rows and not
 * the scene.
 *
 * @packageDocumentation
 */

import { Button, cn, DropdownMenu, IconButton } from "@parison/ui";
import { ChevronDown, ChevronRight, CircleDashed, CornerDownRight, Ellipsis, GripVertical, Link2, Play, Plus, Split, TriangleAlert, User, X } from "lucide-react";
import { createContext, memo, use } from "react";
import type { MouseEvent, PointerEvent, ReactElement, ReactNode } from "react";

import type { SceneStepJson } from "../api.ts";
import { useHere } from "../here/here.ts";
import type { Here } from "../here/here.ts";
import type { messages } from "../messages.ts";
import type { CastMemberJson } from "../scene/document.ts";
import type { SpeakerName } from "../scene/useSpeakers.ts";
import { LineText } from "../texts/LineText.tsx";
import { answerTextOf, textOf, wordsOf } from "../texts/sceneTexts.ts";
import type { SceneTexts } from "../texts/sceneTexts.ts";
import { useText } from "../texts/useSceneTexts.tsx";
import { sameRow } from "./rows.ts";
import type { AnswerRow, EndRow, Row, StepRow, WayRow } from "./rows.ts";
import { speakerOf } from "./speaker.ts";
import type { Speaker } from "./speaker.ts";
import { SpeakerPicker } from "./SpeakerPicker.tsx";
import { StepMenu } from "./StepMenu.tsx";
import type { StepAction } from "./StepMenu.tsx";

/** What a row asks the list to do. */
export interface RowActions {
  /** Opens the words of a row, or a field where there is none. */
  readonly write: (row: Row) => void;
  /** Stops writing and gives the keyboard back to the row, or goes on to what comes next. */
  readonly rest: (row: Row, next: boolean) => void;
  /** Hides or shows what happens in a step. */
  readonly fold: (row: StepRow) => void;
  /** Does something with the marked steps. */
  readonly act: (action: StepAction) => void;
  /** Removes an answer and what lies in it. */
  readonly removeAnswer: (row: WayRow) => void;
  /** Gives the keyboard to the words being written, or to the step marked last. */
  readonly settle: () => void;
  /** Opens a block that lies too deep to indent on its own. */
  readonly enter: (row: StepRow) => void;
  /** Begins dragging a row by its grip. */
  readonly grab: (event: PointerEvent, row: StepRow) => void;
}

/** What the field for who speaks needs. */
export interface Speaking {
  /** The cast. */
  readonly cast: readonly CastMemberJson[];
  /** Names somebody in the cast. */
  readonly nameOf: (member: unknown) => SpeakerName;
  /** Lets somebody else speak a line. */
  readonly pick: (step: string, speaker: Speaker) => void;
  /** Keeps a typed name whose field went away. */
  readonly keep: (name: string) => void;
}

/** Who can speak, for the marked row alone: every other row only shows a name. */
export const SpeakingHere = createContext<Speaking | null>(null);

/**
 * Who speaks the marked line, to change it.
 *
 * @param props - the step and what the list does
 * @returns the choice
 */
function WhoSpeaks({ step, onDone }: { readonly step: SceneStepJson; readonly onDone: () => void }): ReactElement | null {
  const speaking = use(SpeakingHere);
  if (speaking === null) return null;
  return (
    <span className="-ms-2 self-start">
      <SpeakerPicker inRow speaker={speakerOf(step)} cast={speaking.cast} nameOf={speaking.nameOf} onPick={(speaker) => speaking.pick(step.id, speaker)} onLost={speaking.keep} onDone={onDone} />
    </span>
  );
}

/**
 * Keeps a right click in a field for the browser, whose menu corrects the spelling.
 *
 * @param event - the click
 */
function keepMenu(event: MouseEvent): void {
  event.stopPropagation();
}

/** The details of the marked step, which stand below its row on a small screen. */
export const DetailsBelow = createContext<ReactNode>(null);

/**
 * The details, where the context has some.
 *
 * @returns the details below the words of the row
 */
function Below(): ReactElement | null {
  const details = use(DetailsBelow);
  return details === null ? null : <div className="mt-2 mb-1" onContextMenu={keepMenu}>{details}</div>;
}

/** What every drawn row has. */
interface DrawnBase {
  /** Whether the keyboard enters the list here while nothing is marked. */
  readonly first: boolean;
  /** Whether its words are being written. */
  readonly writing: boolean;
  /** Whether it can be changed. */
  readonly canEdit: boolean;
  /** How far each level is moved in, in pixels. */
  readonly indent: number;
  /** The words of the scene. */
  readonly texts: SceneTexts;
  /** Says things in the person's language; handed down, because hundreds of rows need not listen for themselves. */
  readonly t: ReturnType<typeof messages.useT>;
  /** What the rows ask the list to do. */
  readonly actions: RowActions;
}

/** The properties of {@link StepLine}. */
export interface StepLineProps extends DrawnBase {
  /** The row. */
  readonly row: StepRow;
  /** What the step does, in words. */
  readonly sentence: string;
  /** What is open in it; nothing for a finished step. */
  readonly signs: ReactNode;
  /** Who speaks, when it is a line. */
  readonly speaker: string | null;
  /** The colleagues who are here, as one text. */
  readonly colleagues: string;
  /** Where the person is. */
  readonly here: Here;
}

/** The deepest level that is moved in further; below it a scene would have no room for words. */
const DEEPEST = 6;

/**
 * Returns how far a row is moved in.
 *
 * @param row - the row
 * @param indent - how far each level is
 * @returns the style
 */
function inset(row: Row, indent: number): { readonly paddingInlineStart: number } {
  return { paddingInlineStart: 8 + (Math.min(row.level, DEEPEST) - 1) * indent };
}

/** What every row looks like. */
const ROW =
  "relative flex min-w-0 items-start gap-2 rounded-md py-1 pe-1 outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring " +
  // While rows are dragged, a line above or below the row under the pointer shows the slot, a ring the step to start with.
  "before:pointer-events-none before:absolute before:inset-x-1 before:hidden before:h-0.5 before:rounded-full before:bg-ring data-[drop=above]:before:top-0 data-[drop=above]:before:block data-[drop=below]:before:bottom-0 data-[drop=below]:before:block data-[drop=on]:ring-2 data-[drop=on]:ring-ring data-[drop=on]:ring-inset";

/**
 * The words of a line, at rest.
 *
 * @param props - the text
 * @returns the words, or the mark that nobody wrote them
 */
function Words({ texts, t, name, missing }: Pick<DrawnBase, "texts" | "t"> & { readonly name: string; readonly missing: string }): ReactElement {
  const text = useText(texts, name);
  const words = wordsOf(text);
  if (text.state === "waiting") {
    // A refused line must not look like a stored one, whether or not somebody is in its field.
    const failed = text.why === "failed";
    const Sign = failed ? TriangleAlert : Split;
    return (
      <span className="flex min-w-0 flex-col items-start gap-0.5">
        {text.text === "" ? <span className="text-ui text-text-secondary italic">{missing}</span> : <span className="text-reading wrap-anywhere whitespace-pre-wrap text-foreground">{text.text}</span>}
        <span className={cn("text-caption flex flex-wrap items-center gap-x-1.5", failed ? "text-state-problem-text" : "text-state-outdated-text")}>
          <Sign aria-hidden className="size-3.5 shrink-0" />
          <span className="min-w-0 wrap-anywhere">{failed ? [t("texts.notSaved"), text.said].filter((each) => each !== "").join(". ") : t("texts.two")}</span>
          {failed ? (
            <Button variant="link" size="sm" tabIndex={-1} onClick={() => texts.retry()}>
              {t("texts.retry")}
            </Button>
          ) : null}
        </span>
      </span>
    );
  }
  if (words !== null) return <span className="text-reading break-words whitespace-pre-wrap text-foreground">{words}</span>;
  if (text.state === "loading" || text.state === "elsewhere") return <span className="text-ui text-text-secondary">{t(`texts.${text.state}`)}</span>;
  return (
    <span className="text-ui inline-flex items-start gap-1.5 text-state-missing-text">
      <CircleDashed aria-hidden className="mt-0.5 size-4 shrink-0" />
      {missing}
    </span>
  );
}

/** A step. */
export const StepLine = memo(
  function StepLine(props: StepLineProps): ReactElement {
    const { row, here, actions, texts, t, speaker } = props;
    const marked = useHere(here, (state) => state.steps.includes(row.step.id));
    const last = useHere(here, (state) => state.steps.at(-1) === row.step.id);
    const entry = useHere(here, (state) => props.first && state.steps.length === 0);
    // While the preview plays, the step being played shows where the scene stands, without marking it.
    const playing = useHere(here, (state) => state.playing && state.playhead.step === row.step.id);
    // A block too deep to indent opens on its own instead of showing what happens in it here.
    const block = row.ways.length > 0 && !row.deep;
    const name = textOf(row.step.id);
    return (
      <div
        role="treeitem"
        aria-level={row.level}
        aria-selected={marked}
        {...(block ? { "aria-expanded": !row.folded } : {})}
        tabIndex={last || entry ? 0 : -1}
        data-row={row.key}
        data-step={row.step.id}
        {...(playing ? { "aria-current": "step" as const } : {})}
        style={inset(row, props.indent)}
        className={cn(ROW, "group/row [contain-intrinsic-size:auto_2.25rem] [content-visibility:auto]", marked ? "bg-accent" : "hover:bg-glass-hover")}
      >
        <span aria-hidden className="text-caption relative mt-1 w-7 shrink-0 text-end text-text-secondary tabular-nums">
          {props.canEdit ? (
            // Pointers only: the keys move steps with Alt and the arrows, and the row's menu moves them with one press.
            <span
              data-grip=""
              className="absolute -inset-y-1 -start-2 flex w-5 cursor-grab touch-none items-center justify-center rounded-sm opacity-0 transition-opacity group-focus-within/row:opacity-100 group-hover/row:opacity-100 hover:text-foreground active:cursor-grabbing pointer-coarse:opacity-100"
              onPointerDown={(event) => actions.grab(event, row)}
              // The keyboard stays where it is, in the words being written too.
              onMouseDown={(event) => event.preventDefault()}
            >
              <GripVertical className="size-3.5" />
            </span>
          ) : null}
          {playing ? <Play className="inline-block size-3.5 fill-current align-[-2px] text-primary" /> : row.number}
        </span>
        <div className="flex min-w-0 flex-1 flex-col gap-0.5 py-0.5">
          {row.together ? (
            <span className="text-caption flex items-center gap-1 text-text-secondary">
              <Link2 aria-hidden className="size-3.5 shrink-0" />
              {t("list.together")}
            </span>
          ) : null}
          {speaker === null ? (
            <>
              <span className="text-ui break-words text-foreground">{props.sentence}</span>
              {props.signs}
            </>
          ) : (
            <>
              {last && props.canEdit ? <WhoSpeaks step={row.step} onDone={actions.settle} /> : <span className="text-caption font-medium text-text-secondary">{speaker}</span>}
              {props.writing ? (
                <div data-writing="" onContextMenu={keepMenu}>
                  <LineText name={name} texts={texts} label={t("details.words")} placeholder={t("list.noWords")} canEdit={props.canEdit} autoFocus onEnter={() => actions.rest(row, true)} onEscape={() => actions.rest(row, false)} />
                </div>
              ) : (
                <div data-words="" className={props.canEdit ? "cursor-text" : undefined}>
                  <Words texts={texts} t={t} name={name} missing={t("list.noWords")} />
                </div>
              )}
            </>
          )}
          {row.deep ? (
            <Button variant="link" size="sm" tabIndex={-1} className="h-7 self-start px-0" onClick={() => actions.enter(row)}>
              <CornerDownRight aria-hidden />
              {t("list.openDeep")}
            </Button>
          ) : null}
          {typeof row.step.note === "string" && row.step.note !== "" ? <span className="text-caption break-words whitespace-pre-wrap text-text-secondary">{row.step.note}</span> : null}
          {props.colleagues === "" ? null : (
            <span className="text-caption flex items-center gap-1 text-text-secondary">
              <User aria-hidden className="size-3.5 shrink-0" />
              {t("list.colleague", { name: props.colleagues })}
            </span>
          )}
          {last ? <Below /> : null}
        </div>
        {block ? <IconButton size="compact" tooltip={false} tabIndex={-1} label={t(row.folded ? "list.unfold" : "list.fold")} icon={row.folded ? <ChevronRight aria-hidden /> : <ChevronDown aria-hidden />} onClick={() => actions.fold(row)} /> : null}
        {last && props.canEdit ? (
          <DropdownMenu.Root>
            <DropdownMenu.Trigger asChild>
              <IconButton size="compact" label={t("list.rowActions")} icon={<Ellipsis aria-hidden />} />
            </DropdownMenu.Trigger>
            <DropdownMenu.Content
              align="end"
              className="min-w-56"
              onCloseAutoFocus={(event) => {
                event.preventDefault();
                actions.settle();
              }}
            >
              <StepMenu parts={DropdownMenu} row={row} words={speaker !== null} act={actions.act} />
            </DropdownMenu.Content>
          </DropdownMenu.Root>
        ) : null}
      </div>
    );
  },
  (before, after) => sameProps(before, after),
);

/** The properties of {@link WayLine}. */
export interface WayLineProps extends DrawnBase {
  /** The row. */
  readonly row: WayRow;
}

/** The head of a way through a step, such as an answer with its words. */
export const WayLine = memo(
  function WayLine({ row, texts, t, writing, canEdit, indent, actions }: WayLineProps): ReactElement {
    const { answer, outcome } = row;
    const name = answerTextOf(row.step, outcome);
    const way = outcome === "then" || outcome === "else" || outcome === "inside" ? t(`way.${outcome}`) : t("way.other");
    return (
      <div role="treeitem" aria-level={row.level} aria-selected={false} tabIndex={-1} data-row={row.key} style={inset(row, indent)} className={cn(ROW, "hover:bg-glass-hover")}>
        <div className="flex min-w-0 flex-1 flex-col gap-0.5 ps-9">
          <span className="text-caption font-medium text-text-secondary">{answer === undefined ? way : t("way.answer", { number: answer })}</span>
          {answer === undefined ? null : writing ? (
            <div data-writing="" onContextMenu={keepMenu}>
              <LineText name={name} texts={texts} label={t("list.answerWords", { number: answer })} placeholder={t("list.answerPlaceholder")} canEdit={canEdit} autoFocus onEnter={() => actions.rest(row, true)} onEscape={() => actions.rest(row, false)} />
            </div>
          ) : (
            <div data-words="" className={canEdit ? "cursor-text" : undefined}>
              <Words texts={texts} t={t} name={name} missing={t("list.answerPlaceholder")} />
            </div>
          )}
        </div>
        {answer === undefined || !canEdit ? null : <IconButton size="compact" tabIndex={-1} label={t("edit.removeAnswer")} icon={<X aria-hidden />} onClick={() => actions.removeAnswer(row)} />}
      </div>
    );
  },
  (before, after) => sameProps(before, after),
);

/** The properties of {@link AddLine}. */
export interface AddLineProps extends DrawnBase {
  /** The row. */
  readonly row: EndRow | AnswerRow;
}

/** A quiet row that adds something: what happens in a way, or another answer. */
export const AddLine = memo(
  function AddLine({ row, t, indent, actions }: AddLineProps): ReactElement {
    return (
      <div
        role="treeitem"
        aria-level={row.level}
        aria-selected={false}
        tabIndex={-1}
        data-row={row.key}
        style={inset(row, indent)}
        onClick={() => actions.write(row)}
        className={cn(ROW, "cursor-pointer text-text-secondary hover:bg-glass-hover hover:text-foreground")}
      >
        <span className="text-ui flex min-h-7 items-center gap-1.5 ps-9">
          <Plus aria-hidden className="size-4 shrink-0" />
          {t(row.is === "answer" ? "list.addAnswer" : row.empty ? "list.inside" : "list.writeHere")}
        </span>
      </div>
    );
  },
  (before, after) => sameProps(before, after),
);

/**
 * Tells whether a row looks the same with new properties.
 *
 * @param before - the old ones
 * @param after - the new ones
 * @returns whether nothing that is drawn differs
 */
function sameProps(before: DrawnBase & { readonly row: Row }, after: DrawnBase & { readonly row: Row }): boolean {
  const one = before as unknown as Readonly<Record<string, unknown>>;
  const other = after as unknown as Readonly<Record<string, unknown>>;
  return Object.keys(one).every((key) => (key === "row" ? sameRow(before.row, after.row) : one[key] === other[key]));
}
