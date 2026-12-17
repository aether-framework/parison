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
 * The steps of a scene from top to bottom, and the field in which the next one is written.
 *
 * @packageDocumentation
 */

import { stableId, useDraft, useLeftDraft, useToast } from "@parison/module-sdk";
import { ContextMenu } from "@parison/ui";
import { useCallback, useContext, useEffect, useId, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { ClipboardEvent, KeyboardEvent, MouseEvent, ReactElement } from "react";

import type { SceneStepJson } from "../api.ts";
import { addAnswer, removeAnswer } from "../edit/answers.ts";
import { REFUSED } from "../edit/edit.ts";
import type { Refusal, Spot } from "../edit/edit.ts";
import { joined } from "../edit/scene.ts";
import { changeField } from "../edit/steps.ts";
import type { ListPlaceProps, PlaceProps } from "../frame/places.ts";
import { useHere } from "../here/here.ts";
import { standings } from "../here/order.ts";
import { messages } from "../messages.ts";
import { SceneReader } from "../scene/SceneReader.tsx";
import { StepSigns } from "../details/problems/StepNotice.tsx";
import { FoundContext } from "../details/problems/useProblems.ts";
import { Moments } from "../start/Moments.tsx";
import { StartPlace } from "../start/StartPlace.tsx";
import { answerTextOf, textOf, wordsOf } from "../texts/sceneTexts.ts";
import { keptOf, useText } from "../texts/useSceneTexts.tsx";
import { Composer, holdTyping, LINE } from "./Composer.tsx";
import type { HeldTyping } from "./Composer.tsx";
import { KeptTexts } from "./KeptTexts.tsx";
import { AddLine, DetailsBelow, SpeakingHere, StepLine, WayLine } from "./Rows.tsx";
import type { RowActions, Speaking } from "./Rows.tsx";
import { INDENTED, pathTo, rowsInside } from "./deep.ts";
import { DeepPath } from "./DeepPath.tsx";
import type { Drop } from "./drop.ts";
import { rowsOf } from "./rows.ts";
import { useRowDrag } from "./useRowDrag.ts";
import type { Row, StepRow } from "./rows.ts";
import { castFor, speakerOf } from "./speaker.ts";
import type { Speaker } from "./speaker.ts";
import { StepMenu } from "./StepMenu.tsx";
import { useSteps } from "./useSteps.ts";
import { between, rowBefore } from "./walk.ts";

/** The draft key of the field at the end of the scene. */
const AT_END = "write:end";

/** The draft key of the field a person opened between the steps. */
const BETWEEN = "write:between";

/**
 * Shows the steps, or the plain scene to somebody who only reads it.
 *
 * @param props - the scene
 * @returns the list
 */
export function ListPlace(props: ListPlaceProps): ReactElement {
  // The right to edit may go away while somebody writes; what stands in the fields stays here and comes back with it.
  const [held] = useState(() => ({ end: holdTyping(), between: holdTyping() }));
  return props.canEdit ? <StepList {...props} held={held} /> : <ReaderList {...props} held={held} />;
}

/** What a person typed in the two fields for a next line. */
interface HeldLines {
  /** The field at the end of the scene. */
  readonly end: HeldTyping;
  /** The field between the steps. */
  readonly between: HeldTyping;
}

/**
 * The scene for somebody who only reads it, with the words they could still write a moment ago.
 *
 * @param props - the scene and what was typed
 * @returns the scene
 */
function ReaderList(props: ListPlaceProps & { readonly held: HeldLines }): ReactElement {
  const { held, nameOf } = props;
  const end = useLeftDraft(AT_END);
  const inside = useLeftDraft(BETWEEN);
  const drafts = [held.end.read() ?? end ?? "", held.between.read() ?? inside ?? ""].filter((text) => text.trim() !== "");
  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <KeptTexts {...props} drafts={drafts} />
      <div className="min-h-0 flex-1 overflow-y-auto px-6 pb-8">
        <SceneReader
          name={props.name}
          outline={props.outline}
          say={props.say}
          words={(step) => step.step?.$payload === LINE ? <ReadLine texts={props.texts} step={step} speaker={nameOfStep(step, nameOf)} said={props.say(step)} /> : null}
        />
      </div>
    </div>
  );
}

/**
 * A line as a reader sees it: who says it, above the words they say. While the words cannot be read, or nobody wrote
 * them, it says what the step does instead.
 *
 * @param props - the texts, the step, the name of who speaks and what the step does
 * @returns the line
 */
function ReadLine({ texts, step, speaker, said }: { readonly texts: PlaceProps["texts"]; readonly step: SceneStepJson; readonly speaker: string; readonly said: string }): ReactElement {
  const words = wordsOf(useText(texts, textOf(step.id)));
  if (words === null) return <p className="text-ui max-w-prose break-words text-foreground">{said}</p>;
  return (
    <div className="flex min-w-0 flex-col gap-0.5">
      <span className="text-caption font-medium text-text-secondary">{speaker}</span>
      <p className="text-reading max-w-prose wrap-anywhere whitespace-pre-wrap text-foreground">{words}</p>
    </div>
  );
}

/**
 * The menu of a right click, for the step marked last.
 *
 * @param props - the rows and what to do
 * @returns the entries
 */
function PointedMenu({ rows, here, act }: { readonly rows: readonly Row[]; readonly act: RowActions["act"] } & Pick<PlaceProps, "here">): ReactElement | null {
  const last = useHere(here, (state) => state.steps.at(-1));
  const row = rows.find((each): each is StepRow => each.is === "step" && each.step.id === last);
  return row === undefined ? null : <StepMenu parts={ContextMenu} row={row} words={row.step.step?.$payload === LINE} act={act} />;
}

/**
 * The list as a person writes in it.
 *
 * @param props - the scene
 * @returns the list
 */
function StepList(props: ListPlaceProps & { readonly held: HeldLines }): ReactElement {
  const t = messages.useT();
  const toast = useToast();
  const { scene, outline, here, edit, texts, colleagues, say, nameOf, size, folded, setFolded } = props;
  const hidden = useMemo(() => new Set(folded), [folded]);
  // The blocks opened on their own, the innermost last; the list shows the steps of that one alone.
  const [stack, setStack] = useState<readonly string[]>([]);
  const top = stack.at(-1);
  const inner = useMemo(() => (top === undefined ? [] : rowsInside(outline, top, hidden, true)), [outline, top, hidden]);
  const deep = inner.length > 0 ? top : undefined;
  const whole = useMemo(() => rowsOf(outline, hidden, true, INDENTED), [outline, hidden]);
  const { rows, loose } = deep === undefined ? whole : { rows: inner, loose: [] };
  const path = useMemo(() => (deep === undefined ? [] : pathTo(outline, deep)), [outline, deep]);
  // A block that went away takes the levels opened inside it along.
  if (top !== undefined && deep === undefined) setStack([]);
  const all = useMemo(() => [...rows, ...loose], [rows, loose]);
  const [writing, setWriting] = useState<string | null>(null);
  const [open, setOpen] = useState<Spot | null>(null);
  // Nobody speaks until the person says who: words without a name ask, and somebody gone from the cast is asked for again.
  const [chosen, setSpeaker] = useState<Speaker | null>(null);
  const speaker = chosen?.is === "member" && !scene.cast.some((member) => member.id === chosen.id) ? null : chosen;
  const root = useRef<HTMLDivElement>(null);
  const anchor = useRef<string | null>(null);
  const looseHeading = useId();
  const steps = useSteps(props);

  // What was typed between the steps goes on in the field at the end when the list comes back.
  const { held } = props;
  const inside = useLeftDraft(BETWEEN);
  const [stray] = useState(() => held.between.read() ?? inside);
  useLayoutEffect(() => held.between.write(""), [held]);
  useDraft(BETWEEN, null);

  const rowAt = (key: string): HTMLElement | null => root.current?.querySelector<HTMLElement>(`[data-row="${CSS.escape(key)}"]`) ?? null;
  const focusEnd = (): void => root.current?.querySelector<HTMLTextAreaElement>("[data-end] textarea")?.focus();

  const actions: RowActions = {
    write: (row) => {
      if (row.is === "end") setOpen({ in: row.place });
      else if (row.is === "answer") {
        const id = stableId();
        if (edit(addAnswer(row.step, { id })) === null) setWriting(`${row.key.slice(0, -1)}/${id}`);
      } else if (row.is === "way") {
        if (row.answer !== undefined) setWriting(row.key);
      } else if (row.step.step?.$payload === LINE) {
        here.mark([row.step.id]);
        setWriting(row.key);
      } else props.openDetails();
    },
    rest: (row, next) => {
      setWriting(null);
      if (!next || (row.is !== "step" && row.is !== "way")) {
        rowAt(row.key)?.focus();
        return;
      }
      if (row.is === "way") setOpen({ in: { step: row.step, outcome: row.outcome }, after: null });
      else if (row.below === null && row.place === undefined) focusEnd();
      else setOpen({ in: row.place, after: row.step.id });
    },
    fold: (row) => setFolded(row.folded ? folded.filter((id) => id !== row.step.id) : [...folded, row.step.id]),
    act: (action) => {
      if (action !== "write") {
        steps.act(action);
        return;
      }
      const last = here.state().steps.at(-1);
      const row = all.find((each) => each.is === "step" && each.step.id === last);
      if (row !== undefined) actions.write(row);
    },
    removeAnswer: (row) => void edit(removeAnswer(row.step, row.outcome)),
    settle: () => {
      const field = root.current?.querySelector<HTMLElement>("[data-writing] textarea");
      const last = here.state().steps.at(-1);
      (field ?? (last === undefined ? null : rowAt(last)))?.focus();
    },
    grab: (event, row) => drag.start(event, row),
    enter: (row) => {
      if (!row.deep) return;
      setStack((now) => [...now, row.step.id]);
      arrive.current = row.step.id;
    },
  };
  // A drag says where the steps land as the keys and the menu would say it, and is refused for the same reasons.
  const numberOf = (id: string): string => String(standings(outline).get(id)?.row.number ?? "");
  const dropWords = (drop: Drop, refusal: Refusal | null): string => {
    if (refusal !== null && refusal !== "nothing") return t(`edit.refused.${REFUSED[refusal]}`);
    const { says } = drop;
    if (says.kind === "start") return t("list.dropStart");
    if (says.kind !== "into") return t(says.kind === "with" ? "list.dropWith" : "list.dropAfter", { number: numberOf(says.step) });
    const { step, outcome } = says.place;
    const way = all.find((each) => each.is === "way" && each.step === step && each.outcome === outcome);
    const answer = way?.is === "way" ? way.answer : undefined;
    const named = wordsOf(texts.read(answerTextOf(step, outcome))) ?? (answer === undefined ? t(outcome === "then" || outcome === "else" || outcome === "inside" ? `way.${outcome}` : "way.other") : t("way.answer", { number: answer }));
    return t("list.dropInto", { way: named });
  };
  const drag = useRowDrag({
    root,
    rows: all,
    scene,
    // Only the marked steps the person sees as rows go along: one folded away in a block stays where it is.
    dragged: (row) => (here.state().steps.includes(row.step.id) ? here.state().steps.filter((id) => all.some((each) => each.is === "step" && each.step.id === id)) : [row.step.id]),
    labelOf: dropWords,
    commit: (change) => void edit(change),
  });
  // Opening a block, or going back out of it, hands the keyboard to the block's row in the level that shows next.
  const arrive = useRef<string | null>(null);
  const back = (): void => {
    if (deep === undefined) return;
    setStack((now) => now.slice(0, -1));
    arrive.current = deep;
  };
  useLayoutEffect(() => {
    const id = arrive.current;
    arrive.current = null;
    if (id !== null) root.current?.querySelector<HTMLElement>(`[data-step="${CSS.escape(id)}"]`)?.focus();
  }, [deep]);
  const quiet = writing === null && open === null;
  const latest = useRef({ actions, all, folded, setFolded, outline, quiet, deep });
  useLayoutEffect(() => {
    latest.current = { actions, all, folded, setFolded, outline, quiet, deep };
  });
  const stable = useMemo<RowActions>(
    () => ({
      write: (row) => latest.current.actions.write(row),
      rest: (row, next) => latest.current.actions.rest(row, next),
      fold: (row) => latest.current.actions.fold(row),
      act: (action) => latest.current.actions.act(action),
      removeAnswer: (row) => latest.current.actions.removeAnswer(row),
      settle: () => latest.current.actions.settle(),
      enter: (row) => latest.current.actions.enter(row),
      grab: (event, row) => latest.current.actions.grab(event, row),
    }),
    [],
  );

  // The list follows a mark from anywhere: the row comes into view, and has the keyboard when a row had it before.
  const wanted = useRef<string | null>(null);
  const walking = useRef(false);
  const opened = useRef(false);
  const follow = useCallback((): void => {
    const id = wanted.current;
    if (id === null) return;
    const row = root.current?.querySelector<HTMLElement>(`[data-step="${CSS.escape(id)}"]`);
    if (row === null || row === undefined) {
      const { folded: closed, setFolded: show, outline: now, quiet: still, deep: inside, all: drawn } = latest.current;
      const all = standings(now);
      const holders = new Set<string>();
      for (let at = all.get(id)?.holder ?? null; at !== null && !holders.has(at); at = all.get(at)?.holder ?? null) holders.add(at);
      if (closed.some((each) => holders.has(each))) show(closed.filter((each) => !holders.has(each)));
      // A step in a block that opens on its own: the list goes to that level, though never under somebody who is writing.
      else if (still) {
        const block = drawn.find((each): each is StepRow => each.is === "step" && each.deep && holders.has(each.step.id));
        if (block !== undefined) setStack((then) => [...then, block.step.id]);
        else if (inside !== undefined && all.has(id)) setStack([]);
      }
      return;
    }
    wanted.current = null;
    // Where a person left off stands in the middle when the scene opens; after that the list moves no more than it must.
    row.scrollIntoView({ block: opened.current ? "nearest" : "center" });
    opened.current = true;
    const { activeElement } = document;
    if (walking.current && (activeElement === document.body || activeElement?.matches("[data-row]") === true)) row.focus({ preventScroll: true });
  }, []);
  useEffect(() => {
    let before = here.state().steps.at(-1);
    wanted.current = here.state().playhead.step;
    follow();
    return here.subscribe(() => {
      const last = here.state().steps.at(-1);
      if (last === before) return;
      before = last;
      wanted.current = last ?? null;
      follow();
    });
  }, [here, follow]);
  useLayoutEffect(() => {
    follow();
    // A row that moved or went away took the keyboard with it.
    const last = here.state().steps.at(-1);
    if (walking.current && document.activeElement === document.body && last !== undefined) root.current?.querySelector<HTMLElement>(`[data-step="${CSS.escape(last)}"]`)?.focus({ preventScroll: true });
  }, [rows, loose, follow, here]);

  const mark = (id: string, event: { readonly shiftKey: boolean; readonly ctrlKey: boolean; readonly metaKey: boolean }): void => {
    if (event.shiftKey) {
      here.mark(between(all, anchor.current ?? here.state().steps.at(-1) ?? id, id));
      return;
    }
    anchor.current = id;
    if (event.ctrlKey || event.metaKey) here.mark([id], here.state().steps.includes(id) ? "remove" : "add");
    else here.mark([id]);
  };

  const rowOf = (target: EventTarget): Row | undefined => {
    const key = target instanceof Element ? target.closest("[data-row]")?.getAttribute("data-row") : null;
    return key === null ? undefined : all.find((row) => row.key === key);
  };

  const onClick = (event: MouseEvent): void => {
    const target = event.target as Element;
    if (target.closest("button, input, textarea, [role=menu], [data-details]") !== null) return;
    const row = rowOf(target);
    if (row === undefined) return;
    const plain = !event.shiftKey && !event.ctrlKey && !event.metaKey;
    if (row.is === "step") mark(row.step.id, event);
    if (plain && target.closest("[data-words]") !== null && globalThis.getSelection()?.toString() === "") stable.write(row);
  };

  const onKeyDown = (event: KeyboardEvent): void => {
    const target = event.target as Element;
    const row = target.matches("[data-row]") ? rowOf(target) : undefined;
    if (row === undefined || event.nativeEvent.isComposing) return;
    if (onRowKey(event, row)) event.preventDefault();
  };

  // The preview has one clock; the list only starts it at a step, and says so when the step is not played.
  const playFrom = (row: StepRow): void => {
    here.mark([row.step.id]);
    if (!props.clock.fromHere(row.step.id)) toast({ message: t(props.clock.state().timeline === null ? "list.notTimed" : "list.notPlayed") });
  };

  const onRowKey = (event: KeyboardEvent, row: Row): boolean => {
    const command = event.ctrlKey || event.metaKey;
    const step = row.is === "step" ? row : null;
    const at = all.indexOf(row);
    const go = (index: number): boolean => {
      const next = all[Math.max(0, Math.min(all.length - 1, index))];
      if (next === undefined) return true;
      if (event.key === "ArrowDown" && index >= all.length) focusEnd();
      else {
        rowAt(next.key)?.focus();
        if (next.is === "step" && !command) mark(next.step.id, event);
      }
      return true;
    };
    if (event.altKey) {
      if (step === null || (event.key !== "ArrowUp" && event.key !== "ArrowDown")) return false;
      stable.act(event.key === "ArrowUp" ? "up" : "down");
      return true;
    }
    if (command) {
      if (event.key === "Enter" && step !== null) setOpen({ in: step.place, after: step.step.id });
      else if (event.key.toLowerCase() === "d" && step !== null) stable.act("double");
      else if (event.key.toLowerCase() === "a") here.mark(all.filter((each) => each.is === "step").map((each) => each.step.id));
      else return event.key === "ArrowUp" ? go(at - 1) : event.key === "ArrowDown" ? go(at + 1) : false;
      return true;
    }
    switch (event.key) {
      case "ArrowUp":
        return go(at - 1);
      case "ArrowDown":
        return go(at + 1);
      case "Home":
        return go(0);
      case "End":
        return go(all.length - 1);
      case "ArrowRight":
        if (step?.deep === true) stable.enter(step);
        else if (step?.folded === true) stable.fold(step);
        else if (all[at + 1]?.level === row.level + 1) go(at + 1);
        return true;
      case "ArrowLeft":
        if (step !== null && step.ways.length > 0 && !step.folded && !step.deep) stable.fold(step);
        else if (deep !== undefined && row.level === 1) back();
        else go(Math.max(0, all.slice(0, at).findLastIndex((each) => each.level < row.level)));
        return true;
      case "Enter":
        // Shift+Enter opens a new line above the step instead of writing in it.
        if (event.shiftKey && step !== null) setOpen({ in: step.place, after: step.above });
        else stable.write(row);
        return true;
      case "F2":
        stable.write(row);
        return true;
      case " ":
        // Space pauses what plays, and otherwise plays from the step, as P does.
        if (props.here.state().playing) props.clock.pause();
        else if (step !== null) playFrom(step);
        return true;
      case "p":
      case "P":
        if (step !== null) playFrom(step);
        return step !== null;
      case "Escape":
        here.clear();
        return true;
      case "Delete":
      case "Backspace":
        if (step !== null) stable.act("remove");
        else if (row.is === "way" && row.answer !== undefined) stable.removeAnswer(row);
        return true;
      case "i":
      case "I":
        if (step !== null) stable.act("details");
        return step !== null;
      case "g":
      case "G":
        if (step !== null) stable.act(step.together ? "apart" : "together");
        return step !== null;
      default:
        return false;
    }
  };

  const onCopy = (event: ClipboardEvent, cut: boolean): void => {
    if (!(event.target as Element).matches("[data-row]")) return;
    if (steps.clip(cut, (text) => event.clipboardData.setData("text/plain", text))) event.preventDefault();
  };

  const others = useMemo(() => {
    const there = new Map<string, string[]>();
    for (const { person, steps: marks } of colleagues) for (const id of marks) there.set(id, [...new Set([...(there.get(id) ?? []), person.displayName])]);
    return there;
  }, [colleagues]);

  const keep = keptOf(texts).keepName;
  const speaking = useMemo<Speaking>(
    () => ({
      keep,
      cast: scene.cast,
      nameOf,
      pick: (id, who) => {
        const cast = castFor(scene, who, stableId);
        const change = changeField(id, "speaker", cast.id);
        edit(cast.edits.length === 0 ? change : joined([...cast.edits, change]));
      },
    }),
    [scene, nameOf, edit, keep],
  );

  const indent = size === "narrow" ? 12 : 20;
  const onAdded = (id: string, answer?: string): void => {
    setOpen((now) => (now === null || answer !== undefined ? null : { in: now.in, after: id }));
    if (answer !== undefined) setWriting(`${id}/${answer}`);
  };
  const composing = open === null ? -1 : rowBefore(all, open);
  const composer =
    open === null ? null : (
      <div key="write" role="treeitem" aria-selected={false} aria-level={all[composing]?.level ?? 1} style={{ paddingInlineStart: 44 + (Math.min(all[composing]?.level ?? 1, 6) - 1) * indent }} className="py-1 pe-1">
        <Composer
          {...props}
          spot={open}
          draft={BETWEEN}
          held={held.between}
          between
          speaker={speaker}
          onSpeaker={setSpeaker}
          question={t(open.in === undefined || all[composing]?.is === "step" ? "list.next" : "list.inside")}
          autoFocus
          onAdded={onAdded}
          onUp={() => stable.settle()}
          onLeave={() => {
            setOpen(null);
            const row = all[composing];
            if (row !== undefined) requestAnimationFrame(() => rowAt(row.key)?.focus());
          }}
        />
      </div>
    );
  // One element for each step that has something open, so that a row is drawn again only when that changes.
  const { kinds } = props;
  const { holes } = useContext(FoundContext);
  const signs = useMemo(() => new Map(holes.flatMap(({ step }) => (step === null ? [] : [[step, <StepSigns key={step} id={step} scene={scene} kinds={kinds} />] as const]))), [holes, kinds, scene]);
  const draw = (some: readonly Row[], offset: number): readonly (ReactElement | null)[] =>
    some.flatMap((row, index) => {
      const base = { first: index === 0, writing: writing === row.key, canEdit: true, indent, texts, t, actions: stable };
      const drawn =
        row.is === "step" ? (
          <StepLine
            key={row.key}
            {...base}
            row={row}
            here={here}
            sentence={row.step.step?.$payload === LINE ? "" : say(row.step)}
            signs={signs.get(row.step.id)}
            speaker={row.step.step?.$payload === LINE ? nameOfSpeaker(row, nameOf) : null}
            colleagues={others.get(row.step.id)?.join(", ") ?? ""}
          />
        ) : row.is === "way" ? (
          <WayLine key={row.key} {...base} row={row} />
        ) : open !== null && index + offset === composing ? null : (
          <AddLine key={row.key} {...base} row={row} />
        );
      return open !== null && index + offset === composing ? [drawn, composer] : [drawn];
    });

  const empty = all.length === 0;
  return (
    <DetailsBelow value={props.details}>
      <SpeakingHere value={speaking}>
        <div ref={root} className="flex min-h-0 min-w-0 flex-1 flex-col">
          {empty ? <h2 className="text-heading px-4 pt-6 pb-3 text-foreground">{t("list.question")}</h2> : null}
            <div
              className={empty ? "shrink-0 px-2 pb-3" : "min-h-0 flex-1 overflow-y-auto px-2 pb-3"}
              onFocus={(event) => {
                walking.current = (event.target as Element).matches("[data-row]");
              }}
              onClick={onClick}
              onKeyDown={onKeyDown}
              onCopy={(event) => onCopy(event, false)}
              onCut={(event) => onCopy(event, true)}
              onPaste={(event) => {
                if ((event.target as Element).closest("input, textarea") === null && steps.paste(event.clipboardData.getData("text/plain"))) event.preventDefault();
              }}
            >
              {deep === undefined ? <StartPlace {...props} part="start" /> : <DeepPath path={path} say={say} t={t} onBack={back} />}
              {empty ? null : <ContextMenu.Root>
                <ContextMenu.Trigger asChild>
                  <div
                    role="tree"
                    aria-label={deep === undefined ? t("scene.steps", { name: props.name }) : t("list.deepSteps", { number: path.at(-1)?.step.number ?? "" })}
                    aria-multiselectable
                    onContextMenu={(event) => {
                      const row = rowOf(event.target);
                      if (row?.is !== "step") event.preventDefault();
                      else if (!here.state().steps.includes(row.step.id)) here.mark([row.step.id]);
                    }}
                  >
                    {draw(rows, 0)}
                    {open !== null && composing === -1 ? composer : null}
                  </div>
                </ContextMenu.Trigger>
                <ContextMenu.Content
                  className="min-w-56"
                  onCloseAutoFocus={(event) => {
                    event.preventDefault();
                    stable.settle();
                  }}
                >
                  <PointedMenu rows={all} here={here} act={stable.act} />
                </ContextMenu.Content>
              </ContextMenu.Root>}
              {loose.length === 0 ? null : (
                <section aria-labelledby={looseHeading} className="mt-6">
                  <h2 id={looseHeading} className="text-ui px-2 font-medium text-foreground">
                    {t("scene.loose")}
                  </h2>
                  <p className="text-caption max-w-prose px-2 pb-2 text-text-secondary">{t("scene.looseHint")}</p>
                  <div role="tree" aria-labelledby={looseHeading} aria-multiselectable>
                    {draw(loose, rows.length)}
                  </div>
                </section>
              )}
              {empty || deep !== undefined ? null : <StartPlace {...props} part="afterward" />}
            </div>
          {empty && composer !== null ? (
            // The last step went away around somebody who is writing: their words must not go with the list.
            <div role="tree" aria-label={t("scene.steps", { name: props.name })} className="px-2">
              {composer}
            </div>
          ) : null}
          <KeptTexts {...props} />
          <div key="end" data-end="" className={empty ? "px-4" : "shrink-0 border-t border-border px-3 py-3"}>
            <Composer
              {...props}
              spot={{}}
              draft={AT_END}
              held={held.end}
              stray={stray}
              speaker={speaker}
              onSpeaker={setSpeaker}
              question={t(empty ? "list.first" : open === null ? "list.next" : "list.atEnd")}
              onAdded={(id, answer) => {
                if (answer !== undefined) setWriting(`${id}/${answer}`);
              }}
              autoFocus={empty}
              onUp={() => {
                const last = all.at(-1);
                if (last === undefined) return;
                rowAt(last.key)?.focus();
                if (last.is === "step") here.mark([last.step.id]);
              }}
            />
          </div>
          {empty ? <p className="text-ui px-4 pt-3 text-text-secondary">{t("list.hint")}</p> : null}
          {drag.label === null ? null : (
            <p data-drag aria-hidden className="text-caption pointer-events-none fixed z-50 max-w-72 rounded-sm border border-border bg-popover px-2 py-1 text-foreground shadow-md" style={{ left: drag.label.x + 12, top: drag.label.y + 12 }}>
              {drag.label.words}
            </p>
          )}
          {empty && props.canEdit ? <Moments {...props} /> : null}
        </div>
      </SpeakingHere>
    </DetailsBelow>
  );
}

/**
 * Names who speaks a line.
 *
 * @param row - the row of the line
 * @param nameOf - names somebody in the cast
 * @returns the name
 */
function nameOfSpeaker(row: StepRow, nameOf: PlaceProps["nameOf"]): string {
  return nameOfStep(row.step, nameOf);
}

/**
 * Returns the name of who says a line.
 *
 * @param step - the line
 * @param nameOf - names a member of the cast
 * @returns the name
 */
function nameOfStep(step: SceneStepJson, nameOf: PlaceProps["nameOf"]): string {
  const speaker = speakerOf(step);
  return nameOf(speaker.is === "member" ? speaker.id : undefined).text;
}
