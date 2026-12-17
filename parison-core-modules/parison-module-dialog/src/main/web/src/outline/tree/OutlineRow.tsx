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
 * One row of the outline: a line, an answer or anything else a conversation does, with what can be done there.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import { ArrowRight, ChevronRight, CircleAlert, CircleHelp, CircleStop, Clapperboard, GitFork, MessageCircleQuestionMark, Plus, Puzzle, Reply, UsersRound, WandSparkles } from "lucide-react";
import type { LucideIcon } from "lucide-react";
import { memo, use, useState } from "react";
import type { ReactElement, ReactNode } from "react";

import type { messages } from "../../messages.ts";
import { isObject } from "../../script/document.ts";
import type { Here, Panel } from "../here/here.ts";
import { useHere } from "../here/here.ts";
import { RowPanel } from "../panel/RowPanel.tsx";
import { AT_END } from "../rows.ts";
import type { Row } from "../rows.ts";
import { usePlace } from "../tools.ts";
import { WordsContext } from "../words.ts";
import { AddMenu, LostButtons, MoreMenu } from "./RowMenu.tsx";
import { FaceMenu, Speaker, SpeakerMenu } from "./Speaking.tsx";
import { sameTelling } from "./telling.ts";
import type { Telling } from "./telling.ts";

/** What a row asks the outline to do. The functions stay the same while the outline is open. */
export interface RowActions {
  /** Adds what comes next: another answer after an answer, else a line below the row. */
  readonly next: (key: string) => void;
  /** Gives the keyboard back to the row. */
  readonly leave: () => void;
  /** Lets somebody else speak a line. */
  readonly speak: (key: string, member: string) => void;
  /** Goes to the part a jump leads to. */
  readonly follow: (key: string) => void;
  /** Hides or shows what is inside a part. */
  readonly fold: (key: string) => void;
}

/** The properties of {@link OutlineRow}. */
export interface OutlineRowProps {
  /** The row. */
  readonly row: Row;
  /** What it says. */
  readonly telling: Telling;
  /** Whether the keyboard enters the outline here while the person is nowhere in it. */
  readonly entry: boolean;
  /** Where the person is. */
  readonly here: Here;
  /** What the row asks for. */
  readonly actions: RowActions;
  /** Writes the module's strings; handed down, because thousands of rows need not listen for themselves. */
  readonly t: ReturnType<typeof messages.useT>;
}

/** The pictures of what a conversation does beside speaking. */
const PICTURES: Readonly<Record<string, LucideIcon>> = {
  choice: MessageCircleQuestionMark,
  if: GitFork,
  change: WandSparkles,
  jump: ArrowRight,
  call: Clapperboard,
  end: CircleStop,
  contributed: Puzzle,
};

/** What opens when the words of a part are pressed. */
const PRESSED: Readonly<Record<string, Panel>> = { if: "when", change: "effects", call: "scene" };

/** The deepest level that is still moved to the right, so that a line never becomes a narrow column. */
const DEEPEST = 9;

/** How far each level is moved to the right, in pixels. */
const INDENT = 20;

/** A text that can be pressed. */
const PRESS = "cursor-pointer rounded-md text-start outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring";

/**
 * Tells whether two rows are drawn the same but for where they stand. What is stored in a part is not compared: what a
 * row says of it is in its texts, and what is open below it reads the conversation itself.
 *
 * @param left - the row before
 * @param right - the row now
 * @returns whether the insides are the same
 */
function sameInside(left: Row, right: Row): boolean {
  if (left.key !== right.key || left.is !== right.is) return false;
  if (left.is === "new" || right.is === "new") return true;
  if (left.node.id !== right.node.id || left.node.kind !== right.node.kind) return false;
  if (left.is === "part" && right.is === "part") return left.folded === right.folded && left.ways === right.ways && left.lost === right.lost && left.known === right.known;
  return true;
}

/**
 * Returns a row as it is now, also when its drawing is older.
 *
 * @param row - the row as it was drawn
 * @returns the row of the same key
 */
function useNow<R extends Row>(row: R): R {
  const { rows, loose } = usePlace().outline;
  const same = (each: Row): each is R => each.key === row.key && each.is === row.is;
  return rows.find(same) ?? loose.find(same) ?? row;
}

/** The properties of the parts of a row that can be used. */
interface UsedProps {
  /** The row. */
  readonly row: Row;
  /** Whether the Tab key reaches its buttons. */
  readonly tabbable: boolean;
}

/**
 * The two menus, drawn only where somebody is.
 *
 * @param props - the row
 * @returns the buttons
 */
function Menus(props: UsedProps): ReactElement {
  const row = useNow(props.row);
  const lost = row.is === "part" && row.lost;
  return (
    <>
      {lost ? null : <AddMenu row={row} tabbable={props.tabbable} />}
      {row.is === "part" || row.is === "answer" ? <MoreMenu row={row} tabbable={props.tabbable} /> : null}
    </>
  );
}

/**
 * What is open below the row.
 *
 * @param props - the row and what is open
 * @returns the panel
 */
function Opened({ row, panel }: { readonly row: Row; readonly panel: Exclude<Panel, "add" | "more"> }): ReactElement {
  return <RowPanel key={panel} row={useNow(row)} panel={panel} />;
}

/**
 * Who speaks the line and with which face, to choose both.
 *
 * @param props - the row and its texts
 * @returns the two buttons
 */
function Choosing({ row, telling, tabbable }: UsedProps & { readonly telling: Telling }): ReactElement | null {
  const now = useNow(row);
  if (now.is !== "part" || telling.speaker === undefined) return null;
  const speaker = isObject(now.node.line) ? now.node.line.speaker : undefined;
  return (
    <>
      <SpeakerMenu line={now.node.id} name={telling.speaker} broken={telling.speakerBroken === true} tabbable={tabbable} />
      <FaceMenu line={now.node.id} speaker={speaker} face={telling.face} tabbable={tabbable} />
    </>
  );
}

/** The properties of {@link Body}. */
interface BodyProps extends Pick<OutlineRowProps, "row" | "telling" | "here" | "actions" | "t"> {
  /** What the ids of the named elements start with. */
  readonly id: string;
  /** Whether the person is on the row. */
  readonly current: boolean;
  /** Whether the person is on the row or points at it. */
  readonly active: boolean;
}

/**
 * The words of a row: as a text, and as something to press where that opens something.
 *
 * @param props - the row
 * @returns the words
 */
function Main({ row, telling, here, actions, t, id, current }: BodyProps): ReactElement {
  const { Text } = use(WordsContext);
  const { key } = row;
  const tabIndex = current ? 0 : -1;
  const press = (run: () => void, look: string, words: ReactNode, name?: string): ReactElement => (
    <button type="button" id={name} tabIndex={tabIndex} className={cn(PRESS, look)} onClick={run}>
      {words}
    </button>
  );
  if (row.is === "answer" || (row.is === "part" && telling.speaker !== undefined)) {
    const slot = row.is === "answer" ? `n.${row.node.id}.a.${row.answer.id}` : `n.${row.node.id}`;
    return (
      <span id={`${id}words`} className="min-w-0 max-w-prose break-words">
        <Text slot={slot} name={telling.main} onNext={() => actions.next(key)} onLeave={actions.leave} onSpeaker={(member) => actions.speak(key, member)} />
      </span>
    );
  }
  const look = "text-ui min-w-0 max-w-prose break-words";
  if (row.is === "new") return press(() => actions.next(key), cn(look, "text-text-secondary hover:text-foreground"), telling.main, `${id}words`);
  if (row.is === "way") return <span id={`${id}words`} className={cn(look, "font-medium text-foreground")}>{telling.main}</span>;
  const words = cn(look, "font-medium text-foreground");
  if (row.node.kind === "jump" && !telling.broken) return press(() => actions.follow(key), cn(look, "font-medium text-accent-text"), telling.main, `${id}words`);
  const opens = row.node.kind === "jump" ? "target" : row.node.kind === "contributed" && row.known !== "held" ? "added" : PRESSED[row.node.kind];
  if (opens === undefined) return <span id={`${id}words`} className={words}>{telling.main}</span>;
  return press(
    () => {
      here.open(key, opens);
      here.settle();
    },
    words,
    <>
      {telling.main}
      <span className="sr-only">{`, ${t(opens === "when" ? "act.condition" : opens === "effects" ? "act.effects" : opens === "target" ? "act.target" : opens === "scene" ? "act.scene" : "act.settings")}`}</span>
    </>,
    `${id}words`,
  );
}

/**
 * What else there is to know of a row, below its words.
 *
 * @param props - the row
 * @returns the notes, or nothing
 */
function Notes({ row, telling, here, id, current }: BodyProps): ReactElement | null {
  const { when, effects, notes, others } = telling;
  if (when === undefined && effects === undefined && notes === undefined && others === undefined) return null;
  const opens = (panel: Panel, words: string): ReactElement => (
    <button
      type="button"
      tabIndex={current ? 0 : -1}
      className={cn(PRESS, "font-medium text-accent-text")}
      onClick={() => {
        here.open(row.key, panel);
        here.settle();
      }}
    >
      {words}
    </button>
  );
  return (
    <span id={`${id}notes`} className="text-caption flex min-w-0 max-w-prose flex-wrap items-center gap-x-3 gap-y-0.5 text-text-secondary">
      {when === undefined ? null : opens("when", when)}
      {effects === undefined ? null : opens("effects", effects)}
      {notes?.split("\n").map((note) => (
        <span key={note}>{note}</span>
      ))}
      {others === undefined ? null : (
        <span className="inline-flex items-center gap-1">
          <UsersRound aria-hidden className="size-3.5 shrink-0" />
          {others}
        </span>
      )}
    </span>
  );
}

/** Draws what a row says. It is drawn again only when that changes, not when the rows around it do. */
const Body = memo(
  function Body(props: BodyProps): ReactElement {
    const { row, telling, id, current, active } = props;
    const { speaker, face } = telling;
    if (speaker !== undefined) {
      return (
        <div className="flex min-w-0 flex-1 flex-col gap-x-3 sm:flex-row sm:items-start">
          <span id={`${id}who`} hidden>
            {face === undefined ? speaker : `${speaker}, ${face}`}
          </span>
          <div className="-ms-1.5 flex min-w-0 flex-wrap items-center sm:w-40 sm:shrink-0 sm:flex-col sm:items-start">
            {active ? (
              <Choosing row={row} telling={telling} tabbable={current} />
            ) : (
              <>
                <Speaker name={speaker} broken={telling.speakerBroken === true} />
                {face === undefined ? null : <span className="text-caption flex h-7 max-w-48 items-center truncate px-1.5 text-text-secondary">{face}</span>}
              </>
            )}
          </div>
          <div className="flex min-h-7 min-w-0 flex-1 flex-col justify-center gap-0.5">
            <Main {...props} />
            <Notes {...props} />
          </div>
        </div>
      );
    }
    const Picture = telling.broken ? CircleAlert : row.is === "answer" ? Reply : row.is === "new" ? Plus : row.is === "way" ? null : (PICTURES[row.node.kind] ?? CircleHelp);
    return (
      <div className="flex min-w-0 flex-1 items-start gap-2">
        {Picture === null ? null : <Picture aria-hidden className={cn("mt-1.5 size-4 shrink-0", telling.broken ? "text-state-problem-text" : "text-text-secondary")} />}
        <div className="flex min-h-7 min-w-0 flex-1 flex-col items-start justify-center gap-0.5">
          <Main {...props} />
          <Notes {...props} />
        </div>
      </div>
    );
  },
  (before, after) =>
    before.id === after.id &&
    before.current === after.current &&
    before.active === after.active &&
    before.here === after.here &&
    before.actions === after.actions &&
    before.t === after.t &&
    sameInside(before.row, after.row) &&
    sameTelling(before.telling, after.telling),
);

/**
 * Returns the id of a row's element, which the elements inside it build theirs on.
 *
 * @param key - the key of the row
 * @returns the id, without characters that end an id in a list of ids
 */
export function idOf(key: string): string {
  return `row ${key} `.replace(/\s/gu, "-");
}

/**
 * Draws a row as an item of the tree.
 *
 * @param props - the row and what it says
 * @returns the item
 */
export const OutlineRow = memo(
  function OutlineRow(props: OutlineRowProps): ReactElement {
    const { row, telling, entry, here, actions, t } = props;
    const { key } = row;
    const current = useHere(here, (state) => state.at === key);
    const panel = useHere(here, (state) => (state.at === key ? state.panel : null));
    const [pointed, setPointed] = useState(false);
    const active = current || pointed;
    const id = idOf(key);
    const part = row.is === "part" ? row : undefined;
    const folds = part !== undefined && part.ways > 0;
    return (
      <div
        role="treeitem"
        id={id}
        data-row={key}
        tabIndex={current || entry ? 0 : -1}
        aria-level={row.level}
        aria-posinset={row.position}
        aria-setsize={row.size}
        aria-selected={current}
        aria-expanded={folds ? !part.folded : undefined}
        aria-labelledby={`${id}who ${id}words`}
        aria-describedby={`${id}notes`}
        style={{ paddingInlineStart: (Math.min(row.level, DEEPEST) - 1) * INDENT }}
        className="scroll-my-16 rounded-[10px] outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring"
        onFocus={(event) => {
          // A menu of this row is drawn elsewhere on the page. It takes the keyboard back while it closes, which must
          // not send the person back from a row that one of its entries just added.
          if (event.currentTarget.contains(event.target)) here.go(key);
        }}
        onPointerEnter={() => setPointed(true)}
        onPointerLeave={() => setPointed(false)}
      >
        <div className={cn("flex min-w-0 items-start gap-1 rounded-[10px] py-1 pe-1 transition-colors duration-150 motion-reduce:transition-none", current ? "bg-glass-selected" : "hover:bg-glass-hover", row.is === "new" && key === AT_END ? "mt-1" : "")}>
          <span className="flex size-7 shrink-0 items-center justify-center">
            {folds ? (
              <button type="button" tabIndex={-1} aria-label={t(part.folded ? "act.unfold" : "act.fold")} className={cn(PRESS, "flex size-6 items-center justify-center text-text-secondary hover:text-foreground")} onClick={() => actions.fold(key)}>
                <ChevronRight aria-hidden className={cn("size-4 transition-transform duration-150 motion-reduce:transition-none", part.folded ? "" : "rotate-90")} />
              </button>
            ) : null}
          </span>
          <Body row={row} telling={telling} here={here} actions={actions} t={t} id={id} current={current} active={active} />
          {part?.lost === true ? <LostButtons row={part} tabbable={current} /> : null}
          <span className="flex min-h-7 w-15 shrink-0 justify-end gap-1">{active ? <Menus row={row} tabbable={current} /> : null}</span>
        </div>
        {panel === null || panel === "add" || panel === "more" ? null : (
          <div className="ps-8">
            <Opened row={row} panel={panel} />
          </div>
        )}
      </div>
    );
  },
  (before, after) =>
    before.entry === after.entry &&
    before.here === after.here &&
    before.actions === after.actions &&
    before.t === after.t &&
    before.row.level === after.row.level &&
    before.row.position === after.row.position &&
    before.row.size === after.row.size &&
    sameInside(before.row, after.row) &&
    sameTelling(before.telling, after.telling),
);
