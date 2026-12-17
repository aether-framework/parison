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
 * The rows of a script: lines, answers and everything else a conversation does, each in one calm line.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, useLanguage } from "@parison/module-sdk";
import { cn } from "@parison/ui";
import { ArrowRight, CircleAlert, CircleHelp, CircleStop, Clapperboard, GitFork, MessageCircleQuestionMark, Mic, Puzzle, Reply, WandSparkles } from "lucide-react";
import type { LucideIcon } from "lucide-react";
import type { ReactElement, ReactNode } from "react";

import type { LineJson, NodeKindJson } from "../api.ts";
import { messages } from "../messages.ts";
import type { NodeJson } from "./document.ts";
import { LineText } from "./LineText.tsx";
import type { AnswerRow, NodeRow, ScriptRow, WayRow } from "./script.ts";
import type { SpeakerName } from "./useSpeakers.ts";

/** The deepest level that is still moved to the right, so a line never becomes a narrow column. */
const DEEPEST = 8;

/**
 * Keeps the value as it is: the script is only read.
 *
 * @returns nothing
 */
const KEEP = (): void => undefined;

/** What every row of a script needs to know of its conversation. */
export interface RowContext {
  /** Names a speaker. */
  readonly speaker: (id: unknown) => SpeakerName;
  /** Names the node of an id as people call it, or `null` when there is none. */
  readonly place: (id: unknown) => string | null;
  /** Shows the node of an id. */
  readonly go: (id: string) => void;
  /** The kinds of nodes other modules add, by payload type. */
  readonly kinds: ReadonlyMap<string, NodeKindJson>;
}

/**
 * Finds the kind of a node another module adds.
 *
 * @param node - the node
 * @param kinds - the kinds by payload type
 * @returns the kind, or `undefined` for every other node and while the module is off or missing
 */
export function kindOf(node: NodeJson, kinds: ReadonlyMap<string, NodeKindJson>): NodeKindJson | undefined {
  const type = node.kind === "contributed" ? (node.payload as { readonly $payload?: unknown } | null | undefined)?.$payload : undefined;
  return typeof type === "string" ? kinds.get(type) : undefined;
}

/** The properties of {@link Happening}. */
interface HappeningProps {
  /** The picture of what happens. */
  readonly icon: LucideIcon;
  /** Whether somebody has to look at it. */
  readonly broken?: boolean;
  /** What happens. */
  readonly children: ReactNode;
}

/**
 * Something a conversation does beside speaking.
 *
 * @param props - the picture and the words
 * @returns the line
 */
function Happening(props: HappeningProps): ReactElement {
  const Icon = props.broken === true ? CircleAlert : props.icon;
  return (
    <div className={cn("flex min-w-0 items-start gap-2 text-ui", props.broken === true ? "text-foreground" : "text-text-secondary")}>
      <Icon aria-hidden className="mt-px size-4 shrink-0" />
      <div className="min-w-0 max-w-prose break-words">{props.children}</div>
    </div>
  );
}

/** The properties of {@link OfWorld}. */
interface OfWorldProps {
  /** What the closed row says. */
  readonly title: string;
  /** The question the opened field answers. */
  readonly question: string;
  /** The stored condition or the stored changes. */
  readonly value: unknown;
  /** Which of the two it is. */
  readonly of: "condition" | "changes";
}

/**
 * A condition or the changes of the game, closed until somebody wants to know them.
 *
 * @param props - what it is and its value
 * @returns the disclosure
 */
function OfWorld(props: OfWorldProps): ReactElement {
  const t = messages.useT();
  const shared = { value: props.value, onChange: KEEP, readOnly: true, question: props.question };
  const absent = <p className="text-ui text-text-secondary">{t("script.needsWorld")}</p>;
  return (
    <details className="min-w-0 text-ui">
      <summary className="w-fit cursor-pointer rounded-md font-medium text-accent-text outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">{props.title}</summary>
      <div className="mt-3 mb-2 max-w-prose">
        {props.of === "condition" ? (
          <ProvidedOutlet slot="core.world/condition-field@1" props={shared} absent={absent} />
        ) : (
          <ProvidedOutlet slot="core.world/effect-field@1" props={shared} absent={absent} />
        )}
      </div>
    </details>
  );
}

/**
 * Tells whether a condition is stored that can fail; a list of no conditions always holds.
 *
 * @param when - the stored condition
 * @returns whether it can fail
 */
function canFail(when: unknown): boolean {
  if (when === undefined) return false;
  const all = (when as { readonly all?: unknown } | null)?.all;
  return !(Array.isArray(all) && all.length === 0);
}

/**
 * Shows an answer: its words, whether it can be given again, when it is offered and what it changes.
 *
 * @param props - the answer's row
 * @returns the answer
 */
function Answer(props: { readonly row: AnswerRow }): ReactElement {
  const t = messages.useT();
  const { answer, choice, number } = props.row;
  const effects = answer.effects ?? [];
  return (
    <div className="flex min-w-0 items-start gap-2">
      <Reply aria-hidden className="mt-1 size-4 shrink-0 text-text-secondary" />
      <div className="flex min-w-0 flex-col gap-1">
        <LineText slot={`n.${choice}.a.${answer.id}`} name={t("node.answer", { number })} />
        {answer.once === true ? <p className="text-ui text-text-secondary">{t("node.once")}</p> : null}
        {canFail(answer.when) ? <OfWorld of="condition" title={t("node.when")} question={t("node.whenQuestion")} value={answer.when} /> : null}
        {effects.length === 0 ? null : <OfWorld of="changes" title={t("node.changes", { count: effects.length })} question={t("node.changesQuestion")} value={effects} />}
      </div>
    </div>
  );
}

/** The properties of {@link Node}. */
interface NodeProps {
  /** The node's row. */
  readonly row: NodeRow;
  /** What the rows know of the conversation. */
  readonly context: RowContext;
}

/**
 * Shows a node by its kind. One that is damaged or of an unknown kind says so and takes nothing else with it.
 *
 * @param props - the row and the conversation
 * @returns the node
 */
function Node(props: NodeProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const { context, row } = props;
  const { node } = row;
  switch (node.kind) {
    case "line": {
      const line = node.line as LineJson | null | undefined;
      if (typeof line !== "object" || line === null) break;
      const speaker = context.speaker(line.speaker);
      return (
        <div className="flex min-w-0 flex-col gap-x-4 gap-y-0.5 sm:flex-row sm:items-baseline">
          <span className="flex min-w-0 items-baseline gap-1.5 break-words text-ui font-medium text-foreground sm:w-36 sm:shrink-0">
            {speaker.broken ? <CircleAlert aria-hidden className="size-4 shrink-0 self-start" /> : null}
            <span className="min-w-0">{speaker.text}</span>
          </span>
          <span className="flex min-w-0 max-w-prose flex-wrap items-baseline gap-x-3">
            <LineText slot={`n.${node.id}`} name={node.name ?? t("node.line", { number: row.number })} />
            {line.voice === undefined ? null : (
              <span className="inline-flex items-center gap-1 text-caption text-text-secondary">
                <Mic aria-hidden className="size-3.5" />
                {t("node.voice")}
              </span>
            )}
          </span>
        </div>
      );
    }
    case "choice":
      return (
        <Happening icon={MessageCircleQuestionMark}>
          <span className="font-medium text-foreground">{node.name ?? t("node.chooses")}</span>
        </Happening>
      );
    case "if":
      return (
        <Happening icon={GitFork}>
          <OfWorld of="condition" title={node.name ?? t("node.if")} question={t("node.ifQuestion")} value={node.when} />
        </Happening>
      );
    case "change": {
      if (!Array.isArray(node.effects)) break;
      const count = node.effects.length;
      return (
        <Happening icon={WandSparkles}>
          {count === 0 ? t("node.changesNothing") : <OfWorld of="changes" title={t("node.changes", { count })} question={t("node.changesQuestion")} value={node.effects} />}
        </Happening>
      );
    }
    case "jump": {
      const place = context.place(node.target);
      if (place === null) return <Happening icon={ArrowRight} broken>{t("node.jumpLost")}</Happening>;
      return (
        <Happening icon={ArrowRight}>
          <button
            type="button"
            className="cursor-pointer rounded-md text-left font-medium text-accent-text outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
            onClick={() => context.go(String(node.target))}
          >
            {t("node.jump", { place })}
          </button>
        </Happening>
      );
    }
    case "call":
      return <Happening icon={Clapperboard}>{t(node.waits === true ? "node.callWaits" : "node.call")}</Happening>;
    case "end":
      return <Happening icon={CircleStop}>{t("node.end")}</Happening>;
    case "contributed": {
      const title = kindOf(node, context.kinds)?.title;
      return <Happening icon={Puzzle}>{node.name ?? title?.[language] ?? title?.en ?? t("node.added")}</Happening>;
    }
  }
  return <Happening icon={CircleHelp}>{t("node.unknown")}</Happening>;
}

/**
 * Names a way through a node above the nodes inside it, in the words of the module that added the node where it has
 * some.
 *
 * @param props - the way's row and the conversation
 * @returns the heading
 */
function Way(props: { readonly row: WayRow; readonly context: RowContext }): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const { context, row } = props;
  const title = kindOf(row.node, context.kinds)?.outcomes?.find((outcome) => outcome.id === row.outcome)?.title;
  return <p className="text-ui font-medium text-foreground">{title?.[language] ?? title?.en ?? t(`node.${row.way}`)}</p>;
}

/** The properties of {@link Row}. */
export interface RowProps {
  /** The row. */
  readonly row: ScriptRow;
  /** The id its element gets, to be found by. */
  readonly id: string;
  /** What the rows know of the conversation. */
  readonly context: RowContext;
}

/**
 * Shows one row of a script as an item of its list, moved to the right by how deep it stands.
 *
 * @param props - the row and the conversation
 * @returns the item
 */
export function Row(props: RowProps): ReactElement {
  const { context, id, row } = props;
  return (
    <li
      id={id}
      tabIndex={-1}
      aria-level={row.depth + 1}
      style={{ marginInlineStart: `${Math.min(row.depth, DEEPEST) * 1.25}rem` }}
      className="scroll-my-16 rounded-md py-1.5 outline-none focus-visible:ring-2 focus-visible:ring-ring"
    >
      {row.type === "node" ? <Node row={row} context={context} /> : row.type === "answer" ? <Answer row={row} /> : <Way row={row} context={context} />}
    </li>
  );
}
