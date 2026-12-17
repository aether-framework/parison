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
 * The frame of the scene editor: it holds the scene, the one way to change it and where the person is, and gives each
 * place its room.
 *
 * @remarks
 * What a place is and what it is given stands in `places.ts`. The places are made once per change of what they show, so
 * marking a step redraws the rows it touches and not the scene.
 *
 * @packageDocumentation
 */

import { openDocument, stableId, useConfirm, useCurrentUser, useEditorContext, useHistorySource, useShortcuts, useToast } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { cn, IconButton } from "@parison/ui";
import { Settings2 } from "lucide-react";
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { SceneStepJson, StepKindJson } from "../api.ts";
import { ExampleEntry } from "../example/ExampleEntry.tsx";
import { DetailsPlace } from "../details/DetailsPlace.tsx";
import { answersOf } from "../edit/answers.ts";
import { pasteSteps } from "../edit/copy.ts";
import type { SceneClip } from "../edit/copy.ts";
import { REFUSED } from "../edit/edit.ts";
import type { EditName, Refusal, SceneEdit, Spot } from "../edit/edit.ts";
import { isGone, stepOf, withInner } from "../edit/place.ts";
import { changeSetting, joined } from "../edit/scene.ts";
import { removeSteps } from "../edit/steps.ts";
import { useColleagues } from "../here/colleagues.ts";
import { Here, useHere } from "../here/here.ts";
import { standings } from "../here/order.ts";
import { ListPlace } from "../list/ListPlace.tsx";
import { lossOf } from "../list/loss.ts";
import { messages } from "../messages.ts";
import { PlayBar } from "../preview/clock/PlayBar.tsx";
import { PreviewClock, useClock } from "../preview/clock/previewClock.ts";
import { useReplay } from "../preview/clock/useReplay.ts";
import { SoundPlace } from "../preview/sound/SoundPlace.tsx";
import { StagePlace } from "../preview/stage/StagePlace.tsx";
import type { SceneContent } from "../scene/document.ts";
import { outlineOf } from "../scene/outline.ts";
import type { SpeakerName } from "../scene/useSpeakers.ts";
import { ProblemsButton } from "../details/problems/ProblemsButton.tsx";
import { FoundContext, useProblems } from "../details/problems/useProblems.ts";
import { SettingsPlace } from "../settings/SettingsPlace.tsx";
import { answerOf } from "../texts/sceneTexts.ts";
import { keptOf, useSceneTexts } from "../texts/useSceneTexts.tsx";
import { TimePlace } from "../time/TimePlace.tsx";
import { Edge } from "./Edge.tsx";
import type { PlaceProps } from "./places.ts";
import { useFrameSize } from "./size.ts";
import { LIST_WIDTH, MOST_FOLDED, STRIP_HEIGHT, useSceneViewState, ZOOM, within } from "./view.ts";

/** The properties of {@link SceneFrame}. */
export interface SceneFrameProps {
  /** The scene's document. */
  readonly document: DocumentHandle<SceneContent>;
  /** The kinds of steps by type. */
  readonly kinds: ReadonlyMap<string, StepKindJson>;
  /** Says in words what a step does. */
  readonly say: (step: SceneStepJson) => string;
  /** Names somebody by the id in the cast. */
  readonly nameOf: (member: unknown) => SpeakerName;
}

/** The longest key a scene is given by its name. */
const MOST_KEY = 60;

/**
 * Makes the key of a scene from its name.
 *
 * @param name - the name
 * @returns the key; empty when the name has no letter
 */
export function keyOf(name: string): string {
  return name
    .toLocaleLowerCase("en")
    .replace(/[^\p{L}\p{N}]+/gu, "_")
    .replace(/^_|_$/g, "")
    .slice(0, MOST_KEY);
}

/**
 * Tells whether the undo history says how many steps an edit meant.
 *
 * @param name - the edit
 * @returns whether it does
 */
function counted(name: EditName): name is "move" | "remove" | "paste" | "cut" {
  return name === "move" || name === "remove" || name === "paste" || name === "cut";
}

/**
 * Names the line or the answer of a text, as a field and a question about a deleted line call it.
 *
 * @param scene - the scene
 * @param name - the name of the text
 * @param t - translates
 * @returns the name
 */
function labelOf(scene: SceneContent, name: string, t: ReturnType<typeof messages.useT>): string {
  const answer = answerOf(name);
  if (answer === null) return t("details.words");
  const choice = stepOf(scene.steps, answer.step);
  const answers = choice === undefined ? [] : answersOf(choice);
  const index = answers.findIndex((each) => each.id === answer.answer);
  return t("list.answerWords", { number: index < 0 ? answers.length + 1 : index + 1 });
}

/**
 * The details of the step marked last.
 *
 * @param props - what a place is given
 * @returns the details, or nothing while no step is marked
 */
function MarkedStep(props: { readonly place: PlaceProps; readonly close: () => void }): ReactElement | null {
  const last = useHere(props.place.here, (state) => state.steps.at(-1));
  const step = last === undefined ? undefined : stepOf(props.place.scene.steps, last);
  return step === undefined ? null : <DetailsPlace key={step.id} {...props.place} step={step} close={props.close} />;
}

/**
 * Shows a scene with everything around it.
 *
 * @param props - the scene
 * @returns the editor
 */
export function SceneFrame({ document, kinds, say, nameOf }: SceneFrameProps): ReactElement {
  const t = messages.useT();
  const toast = useToast();
  const confirm = useConfirm();
  const { username } = useCurrentUser();
  const { id, name } = useEditorContext().document;
  const root = useRef<HTMLDivElement>(null);
  const size = useFrameSize(root);
  const [view, setView] = useSceneViewState();
  const [about, setAbout] = useState(false);
  const here = useMemo(() => new Here(), []);
  const colleagues = useColleagues(here);
  const { content: scene, canEdit, history } = document;
  const outline = useMemo(() => outlineOf(scene.steps), [scene.steps]);
  const { texts, outlet } = useSceneTexts(document, (text) => labelOf(document.content, text, t));
  // A note whose step somebody else took away while it was typed is kept.
  useLayoutEffect(() => keptOf(texts).follow(scene.steps), [texts, scene.steps]);

  // What was refused while the person could only read goes out again once they may edit.
  useEffect(() => {
    if (canEdit) texts.retry();
  }, [canEdit, texts]);

  const latest = useRef({ document, name, colleagues, t });
  useLayoutEffect(() => {
    latest.current = { document, name, colleagues, t };
  });

  const edit = useCallback(
    (wanted: SceneEdit): Refusal | null => {
      const { document: open, name: called, t: say } = latest.current;
      // The first step gives the scene the key its texts are named by, so that renaming the scene never parts them.
      const first = open.content.steps.length === 0 && open.content.key.trim() === "" && wanted.name !== "settings";
      const whole = first ? joined([changeSetting("key", keyOf(called)), wanted]) : wanted;
      const refusal = whole.refused(open.content);
      if (refusal !== null) {
        if (refusal !== "nothing") toast({ message: say(`edit.refused.${REFUSED[refusal]}`) });
        return refusal;
      }
      const label = counted(wanted.name) ? say(`edit.${wanted.name}`, { count: wanted.count ?? 1 }) : say(`edit.${wanted.name}`);
      keptOf(texts).edited(whole.apply(open.content).steps);
      open.change((content) => whole.apply(content), { label, ...(wanted.coalesce === undefined ? {} : { coalesce: wanted.coalesce }) });
      if (wanted.mark !== undefined && wanted.mark.length > 0) here.mark(wanted.mark);
      return null;
    },
    [here, texts, toast],
  );

  const remove = useCallback(
    (ids: readonly string[], as: "remove" | "cut" = "remove"): void => {
      const ask = (): void => {
        const { document: open, colleagues: others, t: say } = latest.current;
        const gone = withInner(open.content.steps, ids);
        const there = others.filter((other) => other.person.username !== username && other.steps.some((step) => gone.has(step))).map((other) => other.person.displayName);
        // A block goes with what is in it: the person is asked once, by the loss, and undo brings all of it back.
        const loss = as === "remove" && there.length === 0 ? lossOf(open.content.steps, ids) : null;
        if (loss === null && there.length === 0) {
          edit(removeSteps(ids, as));
          return;
        }
        // The yes covers what the question named: what a colleague put inside meanwhile is asked about again.
        const answered = (yes: boolean): void => {
          if (!yes) return;
          const now = withInner(latest.current.document.content.steps, ids);
          if ([...now].some((step) => !gone.has(step))) ask();
          else edit(removeSteps(ids, as));
        };
        void confirm(
          loss !== null
            ? { title: say(`list.loss.${loss.kind}`, { count: loss.count }), description: say("list.loss.hint"), confirmLabel: say("list.loss.remove"), cancelLabel: say("frame.keep"), destructive: true }
            : { title: say("frame.colleagueThere", { count: there.length, names: there.join(", ") }), description: say("frame.colleagueHint"), confirmLabel: say("frame.remove"), cancelLabel: say("frame.keep"), destructive: true },
        ).then(answered);
      };
      ask();
    },
    [confirm, edit, username],
  );

  const paste = useCallback(
    (clip: SceneClip, spot: Spot): Refusal | null => {
      const { document: open, t: say } = latest.current;
      const lost = isGone(open.content.steps, spot.in);
      const pasted = pasteSteps(clip, spot, stableId);
      const refusal = edit(pasted);
      if (refusal !== null) return refusal;
      texts.copy(pasted.texts);
      if (lost) toast({ message: say("frame.movedToEnd") });
      return null;
    },
    [edit, texts, toast],
  );

  const { undo, redo } = history;
  useHistorySource({ canUndo: history.canUndo, canRedo: history.canRedo, undoLabel: history.undoLabel ?? null, redoLabel: history.redoLabel ?? null, undo, redo });
  // Where the person is follows the scene: what somebody else took away is no longer marked.
  const order = useMemo(() => [...standings(outline).keys()], [outline]);
  const clock = useMemo(() => new PreviewClock(here), [here]);
  useReplay(clock, scene, texts, order);
  const timeline = useClock(clock, (state) => state.timeline);
  const place: PlaceProps = useMemo(
    () => ({ id, name, scene, outline, canEdit, edit, remove, paste, undo: () => void undo(), redo: () => void redo(), here, colleagues, timeline, clock, texts, kinds, say, nameOf, size }),
    [id, name, scene, outline, canEdit, edit, remove, paste, undo, redo, here, colleagues, timeline, clock, texts, kinds, say, nameOf, size],
  );

  const before = useRef(order);
  useLayoutEffect(() => {
    here.follow(before.current, order);
    before.current = order;
  }, [here, order]);
  const left = useRef(view.step);
  useLayoutEffect(() => {
    if (left.current !== null && before.current.includes(left.current) && here.state().playhead.step === null) here.moveTo(left.current);
  }, [here]);
  useEffect(() => here.subscribe(() => setView({ step: here.state().playhead.step })), [here, setView]);

  const openDetails = useCallback(() => setView({ details: true }), [setView]);
  const setFolded = useCallback((folded: readonly string[]) => setView({ folded: folded.slice(-MOST_FOLDED) }), [setView]);
  const closeDetails = useCallback(() => {
    setView({ details: false });
    const last = here.state().steps.at(-1);
    root.current?.querySelector<HTMLElement>(`[data-step="${CSS.escape(last ?? "")}"]`)?.focus();
  }, [here, setView]);

  useShortcuts([
    {
      title: t("keys.steps"),
      shortcuts: [
        { keys: "↑ ↓", action: t("keys.walk") },
        { keys: "→ ←", action: t("keys.inside") },
        { keys: "Enter", action: t("keys.write") },
        { keys: "Shift+Enter", action: t("keys.above") },
        { keys: "Ctrl+Enter", action: t("keys.below") },
        { keys: "/", action: t("keys.insert") },
        { keys: "Alt+↑ ↓", action: t("keys.move") },
        { keys: "G", action: t("keys.together") },
        { keys: "P", action: t("keys.play") },
        { keys: "I", action: t("keys.details") },
        { keys: "F8", action: t("problems.next") },
        { keys: "Ctrl+D", action: t("list.double") },
        { keys: "Delete", action: t("list.remove") },
      ],
    },
  ]);

  const found = useProblems(place);
  const empty = scene.steps.length === 0;
  const narrow = size === "narrow";
  // A small screen has no room for the strip beside the list, so there it opens only for the moment.
  const [shortly, setShortly] = useState(false);
  const strip = narrow ? shortly : view.time;
  const details = useMemo(() => (view.details ? <MarkedStep place={place} close={closeDetails} /> : null), [view.details, place, closeDetails]);
  const list = useMemo(() => <ListPlace {...place} details={size === "laptop" ? details : null} openDetails={openDetails} folded={view.folded} setFolded={setFolded} />, [place, size, details, openDetails, view.folded, setFolded]);
  const stage = useMemo(() => <StagePlace {...place} />, [place]);
  const sound = useMemo(() => <SoundPlace {...place} />, [place]);
  const bar = useMemo(() => <PlayBar {...place} />, [place]);
  const time = useMemo(
    () => <TimePlace {...place} open={strip} setOpen={(open) => (narrow ? setShortly(open) : setView({ time: open }))} zoom={view.zoom} setZoom={(zoom) => setView({ zoom: within(zoom, ZOOM, 60) })} />,
    [place, strip, narrow, view.zoom, setView],
  );

  return (
    <FoundContext.Provider value={found}>
    <div ref={root} className="@container relative flex h-full min-h-0 min-w-0 flex-col">
      <header className={cn("flex shrink-0 items-start gap-2", narrow ? "px-4 pt-3 pb-2" : "px-6 pt-5 pb-3")}>
        <div className="flex min-w-0 flex-1 flex-col gap-1">
          <h1 className={cn("truncate text-foreground", narrow ? "text-heading" : "text-title")}>{name}</h1>
          {canEdit ? null : <p className="text-ui max-w-prose text-text-secondary">{t("scene.intro")}</p>}
        </div>
        <ProblemsButton {...place} found={found} openDetails={openDetails} />
        {empty ? null : <IconButton label={t("frame.about")} icon={<Settings2 aria-hidden />} aria-expanded={about} data-about="" onClick={() => setAbout(!about)} />}
      </header>
      {about && !empty ? <SettingsPlace {...place} openDetails={openDetails} save={document.flush} close={() => {
            setAbout(false);
            root.current?.querySelector<HTMLElement>("[data-about]")?.focus();
          }} /> : null}
      <div className={cn("shrink-0", narrow ? "px-4" : "px-6")}>{outlet}</div>
      {empty ? <div className={cn("mx-auto flex w-full max-w-[44rem] shrink-0 flex-col", narrow ? "px-4" : "px-6")}><ExampleEntry canEdit={canEdit} onOpen={(scene) => openDocument(scene)} /></div> : null}
      <div className={cn("flex min-h-0 flex-1", narrow ? "flex-col" : "flex-row")}>
        <div
          key="list"
          className={cn("flex min-h-0 min-w-0 flex-col", empty ? "mx-auto w-full max-w-[44rem]" : narrow ? "order-2 flex-1" : "shrink-0")}
          style={empty || narrow ? undefined : { width: `min(${String(view.list)}px, 60%)` }}
        >
          {list}
        </div>
        {empty || narrow ? null : <Edge label={t("frame.listWidth")} upright size={view.list} limits={LIST_WIDTH} onSize={(width) => setView({ list: width })} />}
        {empty ? null : (
          <div key="stage" className={cn("flex min-w-0 flex-col", narrow ? "order-1 max-h-[40%] shrink-0 border-b border-border" : "min-h-0 flex-1")}>
            {stage}
            {bar}
            {sound}
          </div>
        )}
        {size === "wide" ? details : null}
      </div>
      {empty ? null : (
        <>
          {strip && !narrow ? <Edge label={t("frame.stripHeight")} upright={false} after size={view.strip} limits={STRIP_HEIGHT} onSize={(height) => setView({ strip: height })} /> : null}
          <div className="flex min-h-0 shrink-0 flex-col border-t border-border" style={strip ? { height: `min(${String(view.strip)}px, 40%)` } : undefined}>
            {time}
          </div>
        </>
      )}
      {narrow ? details : null}
    </div>
    </FoundContext.Provider>
  );
}
