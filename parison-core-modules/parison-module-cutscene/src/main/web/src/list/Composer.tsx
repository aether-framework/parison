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
 * The field in which a person writes what happens next.
 *
 * @packageDocumentation
 */

import { stableId, useDraft, useLeftDraft, useToast } from "@parison/module-sdk";
import { Button, DropdownMenu, IconButton, Textarea } from "@parison/ui";
import { CornerDownLeft, Plus } from "lucide-react";
import { useEffect, useId, useLayoutEffect, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement } from "react";

import type { StepPayloadJson } from "../api.ts";
import { CHOICE } from "../edit/answers.ts";
import { readClip } from "../edit/copy.ts";
import type { Spot } from "../edit/edit.ts";
import { isGone } from "../edit/place.ts";
import { joined } from "../edit/scene.ts";
import { addStep } from "../edit/steps.ts";
import type { PlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { textOf } from "../texts/sceneTexts.ts";
import { keptOf } from "../texts/useSceneTexts.tsx";
import { addMoment, stepsOf } from "../start/moments.ts";
import { AddMore } from "./AddMore.tsx";
import type { More } from "./AddMore.tsx";
import { SpeakerPicker } from "./SpeakerPicker.tsx";
import { WhoSays } from "./WhoSays.tsx";
import { castFor, NARRATOR, readLine, recentSpeakers } from "./speaker.ts";
import type { Speaker } from "./speaker.ts";

/** The type of a spoken line. */
export const LINE = "core.cutscene:line";

/** What a person can add besides a line. */
const OTHERS = [
  { label: "list.choice", type: CHOICE },
  { label: "list.condition", type: "core.cutscene:if" },
  { label: "list.memory", type: "core.cutscene:memory" },
  { label: "list.wait", type: "core.cutscene:wait" },
] as const;

/** What opens everything that can be added when it is all that stands in an empty field: a slash, also the full-width one. */
const SLASH = /^[/／]$/u;

/** Keeps what is typed in a field while the field moves to another place of the list or goes away for a while. */
export interface HeldTyping {
  /** Returns what is typed; empty once it is a line, `undefined` when no field was there yet. */
  readonly read: () => string | undefined;
  /** Keeps what is typed now. */
  readonly write: (text: string) => void;
}

/**
 * Creates a place for typing that outlives its field.
 *
 * @returns the place, empty
 */
export function holdTyping(): HeldTyping {
  let held: string | undefined;
  return {
    read: () => held,
    write: (text) => {
      held = text;
    },
  };
}

/** The properties of {@link Composer}. */
export interface ComposerProps extends PlaceProps {
  /** Where the lines go. */
  readonly spot: Spot;
  /** The key its typing is kept by while it is no line yet. */
  readonly draft: string;
  /** Typing of another field that went away, which this one takes over behind its own. */
  readonly stray?: string | undefined;
  /** Where its typing stays when the rows around it go away and it is drawn anew elsewhere. */
  readonly held: HeldTyping;
  /** Whether it stands between the steps, where it looks like the row it will become. */
  readonly between?: boolean;
  /** Called with the id of each step it added, and with the first answer when the step is a choice. */
  readonly onAdded?: (id: string, answer?: string) => void;
  /** Who speaks the next line; `null` while nobody was picked, and words without a name then ask who says them. */
  readonly speaker: Speaker | null;
  /** Changes who speaks the next line. */
  readonly onSpeaker: (speaker: Speaker) => void;
  /** What it asks. */
  readonly question: string;
  /** Whether it takes the keyboard as soon as it is there. */
  readonly autoFocus?: boolean;
  /** Goes to the last row above it. */
  readonly onUp: () => void;
  /** Closes it; called for Escape while it is empty, and when the place it stands in is gone. */
  readonly onLeave?: () => void;
  /** Opens the details, where an added step is filled in. */
  readonly openDetails?: () => void;
}

/**
 * Lets a person write one line after the other: Enter adds it and the field is empty again.
 *
 * @param props - the scene and where the lines go
 * @returns the field
 */
export function Composer(props: ComposerProps): ReactElement {
  const t = messages.useT();
  const toast = useToast();
  const { scene, texts, nameOf, spot, speaker, onSpeaker, draft, onAdded } = props;
  const own = useLeftDraft(draft);
  const { held } = props;
  // What the field held last counts more than its draft, which may be older than the line it became.
  const [text, setText] = useState(() => [...new Set([held.read() ?? own ?? "", props.stray ?? ""])].filter((each) => each.trim() !== "").join("\n"));
  useLayoutEffect(() => held.write(text), [held, text]);
  const [rests, setRests] = useState(text !== "");
  const [composing, setComposing] = useState(false);
  const [more, setMore] = useState(false);
  // Words without a name while nobody was picked: who says them is asked, never guessed.
  const [asking, setAsking] = useState(false);
  const field = useRef<HTMLTextAreaElement>(null);
  // A choice whose first answer gets the keyboard as soon as the menu has let go of it.
  const asked = useRef<{ readonly id: string; readonly answer: string } | null>(null);
  const note = useId();
  const { autoFocus } = props;
  const between = props.between === true || props.size === "narrow";
  useEffect(() => {
    if (autoFocus === true) field.current?.focus();
  }, [autoFocus]);

  // The field moves down with every line it adds, and must not slip out of sight.
  const { after } = spot;
  useEffect(() => {
    if (document.activeElement === field.current) field.current?.scrollIntoView({ block: "nearest" });
  }, [after]);

  const names = (): ReadonlyMap<string, Speaker> => {
    const all = new Map<string, Speaker>();
    all.set(t("list.narrator").toLocaleLowerCase(), NARRATOR);
    all.set(t("speaker.narrator").toLocaleLowerCase(), NARRATOR);
    all.set(t("list.player").toLocaleLowerCase(), { is: "player" });
    for (const member of scene.cast) all.set(nameOf(member.id).text.toLocaleLowerCase(), { is: "member", id: member.id });
    return all;
  };

  const payload = (type: string, data: unknown): StepPayloadJson => ({ $payload: type, version: props.kinds.get(type)?.version ?? 1, data });

  /**
   * Adds what is typed.
   *
   * @param picked - who says it, as the person just answered; else the name in front or the one picked before
   * @returns whether it is in the scene now
   */
  const add = (picked?: Speaker): boolean => {
    const read = readLine(text, names());
    if (read.words === "") return false;
    const who = picked ?? read.speaker ?? speaker;
    if (who === null) {
      setAsking(true);
      return false;
    }
    setAsking(false);
    const cast = castFor(scene, who, stableId);
    const id = stableId();
    const line = addStep({ id, step: payload(LINE, cast.id === undefined ? {} : { speaker: cast.id }) }, spot, "addLine");
    if (props.edit(cast.edits.length === 0 ? line : joined([...cast.edits, line])) !== null) return false;
    texts.begin(textOf(id), read.words);
    onSpeaker(cast.id === undefined ? NARRATOR : { is: "member", id: cast.id });
    // The field may be gone before it is drawn again, and what it holds must not become a line twice.
    held.write("");
    setText("");
    setRests(false);
    onAdded?.(id);
    return true;
  };

  const addMore = (more: More): void => {
    if (more.is === "moment") {
      const steps = stepsOf(more.moment, props.kinds, stableId);
      const first = steps[0]?.id;
      if (props.edit(addMoment(steps, spot)) === null && first !== undefined) props.openDetails?.();
      return;
    }
    if (props.edit(addStep({ id: stableId(), step: payload(more.type, {}) }, spot)) === null) props.openDetails?.();
  };

  const addOther = (type: string): void => {
    const id = stableId();
    const answers = type === CHOICE ? [{ id: stableId() }, { id: stableId() }] : [];
    const data = type === CHOICE ? { answers } : type === "core.cutscene:wait" ? { millis: 1_000 } : {};
    if (props.edit(addStep({ id, step: payload(type, data) }, spot)) !== null) return;
    const answer = answers[0]?.id;
    if (answer === undefined) onAdded?.(id);
    else asked.current = { id, answer };
  };

  // Typing that is no line yet stays with the document, also when the field goes away.
  useDraft(draft, text.trim() === "" ? null : { flush: () => false, text });
  // When somebody deleted the step or the answer this stands in, the typed line goes to the end of the scene instead.
  const lost = isGone(scene.steps, spot.in);
  const rescue = useRef<() => void>(() => undefined);
  useEffect(() => {
    rescue.current = () => {
      // Nobody can be asked about words whose place is gone; they stay the narrator's until somebody changes it.
      if (text.trim() !== "" && add(readLine(text, names()).speaker ?? speaker ?? NARRATOR)) toast({ message: t("frame.movedToEnd") });
    };
  });
  useEffect(() => {
    if (lost && !composing) rescue.current();
  }, [lost, composing]);
  // The field closes only once it is drawn empty: closing it with the words would leave them behind as a draft.
  const finished = lost && text.trim() === "";
  const leave = useRef(props.onLeave);
  useEffect(() => {
    leave.current = props.onLeave;
  });
  useEffect(() => {
    if (finished) leave.current?.();
  }, [finished]);

  const onKeyDown = (event: KeyboardEvent<HTMLTextAreaElement>): void => {
    // During Japanese input every key belongs to the input method.
    if (event.nativeEvent.isComposing || event.keyCode === 229) return;
    const command = event.ctrlKey || event.metaKey;
    if (event.key === "Enter" && !event.shiftKey) {
      event.preventDefault();
      add();
    } else if (event.key === "Escape") {
      event.preventDefault();
      props.onUp();
      if (text.trim() === "") props.onLeave?.();
    } else if (text === "" && command && event.key.toLowerCase() === "z") {
      event.preventDefault();
      if (event.shiftKey) props.redo();
      else props.undo();
    } else if (text === "" && command && event.key.toLowerCase() === "y") {
      event.preventDefault();
      props.redo();
    } else if (text === "" && event.key === "ArrowUp") {
      event.preventDefault();
      props.onUp();
    }
  };

  return (
    <div className="flex min-w-0 flex-col gap-1">
      <div className="flex min-w-0 flex-wrap items-start gap-x-2 gap-y-1">
        <div className={between ? "basis-full" : "max-w-full shrink-0"}>
          <SpeakerPicker inRow={between} speaker={speaker} cast={scene.cast} nameOf={nameOf} onPick={onSpeaker} onLost={keptOf(texts).keepName} onDone={() => field.current?.focus()} />
        </div>
        <Textarea
          ref={field}
          rows={1}
          value={text}
          aria-label={props.question}
          {...(rests && text.trim() !== "" ? { "aria-describedby": note } : {})}
          placeholder={props.question}
          onChange={(event) => {
            const { value } = event.target;
            if (!composing && text === "" && SLASH.test(value)) setMore(true);
            else {
              setText(value);
              setAsking(false);
            }
          }}
          onCompositionStart={() => setComposing(true)}
          onCompositionEnd={(event) => {
            setComposing(false);
            // A slash written with the input method arrives once the composing ends.
            if (!SLASH.test(event.currentTarget.value)) return;
            setText("");
            setMore(true);
          }}
          onFocus={() => setRests(false)}
          onBlur={() => setRests(true)}
          onKeyDown={onKeyDown}
          onPaste={(event) => {
            const clip = readClip(event.clipboardData.getData("text/plain"));
            if (clip === null) return;
            event.preventDefault();
            props.paste(clip, spot);
          }}
          className="text-reading max-h-60 min-h-9 scroll-my-3 min-w-40 flex-1 resize-none py-1.5"
        />
        {text.trim() === "" ? (
          <DropdownMenu.Root>
            <DropdownMenu.Trigger asChild>
              <IconButton label={t("list.more")} icon={<Plus aria-hidden />} className="mt-1" />
            </DropdownMenu.Trigger>
            <DropdownMenu.Content align="end" className="min-w-44" onCloseAutoFocus={(event) => {
                event.preventDefault();
                const choice = asked.current;
                asked.current = null;
                if (choice === null && more) return;
                if (choice === null) field.current?.focus();
                else onAdded?.(choice.id, choice.answer);
              }}
            >
              {OTHERS.map((other) => (
                <DropdownMenu.Item key={other.type} onSelect={() => addOther(other.type)}>
                  {t(other.label)}
                </DropdownMenu.Item>
              ))}
              <DropdownMenu.Separator />
              <DropdownMenu.Item
                onSelect={() => {
                  setMore(true);
                }}
              >
                {t("add.open")}
              </DropdownMenu.Item>
            </DropdownMenu.Content>
          </DropdownMenu.Root>
        ) : (
          <Button
            variant="primary"
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => {
              add();
              field.current?.focus();
            }}
          >
            {t("list.add")}
            <CornerDownLeft aria-hidden />
          </Button>
        )}
      </div>
      {asking && text.trim() !== "" ? (
        <WhoSays
          speakers={recentSpeakers(scene)}
          nameOf={nameOf}
          onPick={(who) => {
            if (add(who)) field.current?.focus();
          }}
          onCancel={() => {
            setAsking(false);
            field.current?.focus();
          }}
        />
      ) : null}
      {more ? <AddMore kinds={props.kinds} returnFocus={field} close={() => setMore(false)} onPick={addMore} /> : null}
      {rests && text.trim() !== "" ? (
        <p id={note} className="text-caption text-text-secondary">
          {t("list.kept")}
        </p>
      ) : null}
    </div>
  );
}
