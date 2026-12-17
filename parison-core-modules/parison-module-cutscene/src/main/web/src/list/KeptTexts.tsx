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
 * The typing a person has to look at, because it has no place in the list it could be seen in: names and notes whose
 * place somebody else took away, and lines somebody can no longer add. Translation asks about the words of lines itself.
 *
 * @packageDocumentation
 */

import { Button } from "@parison/ui";
import { CircleSlash, TriangleAlert } from "lucide-react";
import { useCallback, useEffect, useId, useLayoutEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import type { ReactElement, ReactNode } from "react";

import type { PlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { answersOf } from "../edit/answers.ts";
import { isObject } from "../scene/document.ts";
import { answerTextOf, textOf } from "../texts/sceneTexts.ts";
import type { SceneTexts } from "../texts/sceneTexts.ts";
import { keptOf } from "../texts/useSceneTexts.tsx";

/** The properties of {@link KeptTexts}. */
export interface KeptTextsProps extends PlaceProps {
  /** Typed lines that are not in the scene, for somebody who can no longer add them. */
  readonly drafts?: readonly string[];
}

/** How long a screen reader is given to notice the place of an announcement, in milliseconds. */
const KNOWN = 100;

/** What is said about the typing of another field, by what was typed. */
const FIELDS = {
  speaker: { what: "texts.lostName", hint: "texts.lostNameHint" },
  note: { what: "texts.lostNote", hint: "texts.lostHint" },
  line: { what: "texts.deletedLine", hint: "texts.lostHint" },
} as const;

/** The properties of {@link KeptText}. */
interface KeptTextProps {
  /** The words. */
  readonly text: string;
  /** What happened to them. */
  readonly what: string;
  /** What that means; absent when the first sentence says it all. */
  readonly hint?: string;
  /** The picture beside the first sentence. */
  readonly icon: ReactNode;
  /** The buttons after the one that copies. */
  readonly children?: ReactNode;
}

/**
 * One text with what can be done about it.
 *
 * @param props - the text
 * @returns the text
 */
function KeptText({ text, what, hint, icon, children }: KeptTextProps): ReactElement {
  const t = messages.useT();
  const words = useRef<HTMLTextAreaElement>(null);
  const [copied, setCopied] = useState(false);
  const copy = (): void => {
    const plain = (): void => {
      words.current?.focus();
      words.current?.select();
      // The old way still works where the page has no access to the clipboard; the words stay selected either way.
      setCopied(document.execCommand("copy"));
    };
    const clipboard = navigator.clipboard as Clipboard | undefined;
    if (clipboard === undefined) plain();
    else void clipboard.writeText(text).then(() => setCopied(true), plain);
  };
  return (
    <li className="text-ui flex flex-col gap-1.5 border-t border-border py-2 first:border-t-0">
      <p className="flex items-start gap-1.5 text-state-outdated-text">
        {icon}
        {what}
      </p>
      <textarea ref={words} readOnly rows={1} value={text} aria-label={what} className="text-reading field-sizing-content max-h-40 w-full resize-none rounded-md bg-transparent text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring" />
      {hint === undefined ? null : <p className="text-caption max-w-prose text-text-secondary">{hint}</p>}
      <div className="flex flex-wrap justify-end gap-1.5">
        <Button variant="tertiary" size="sm" className="me-auto" onClick={copy}>
          {t(copied ? "texts.copied" : "texts.copy")}
        </Button>
        <span role="status" className="sr-only">
          {copied ? t("texts.copied") : null}
        </span>
        {children}
      </div>
    </li>
  );
}

/** Words of a line that are not stored yet. */
interface UnsavedLine {
  /** The name of the text. */
  readonly name: string;
  /** The words. */
  readonly text: string;
}

/** No unsaved words. */
const NONE: readonly UnsavedLine[] = [];

/**
 * Follows the words of lines that are not stored yet.
 *
 * @param texts - the words of the scene
 * @param names - the texts to look at
 * @returns the unsaved words, the same list until they change
 */
function useUnsaved(texts: SceneTexts, names: readonly string[]): readonly UnsavedLine[] {
  const last = useRef(NONE);
  const read = useCallback((): readonly UnsavedLine[] => {
    const now = names.flatMap((name): UnsavedLine[] => {
      const text = texts.read(name);
      return (text.state === "sending" || text.state === "waiting") && text.text !== "" ? [{ name, text: text.text }] : [];
    });
    const before = last.current;
    if (now.length === before.length && now.every((each, index) => each.name === before[index]?.name && each.text === before[index].text)) return before;
    last.current = now.length === 0 ? NONE : now;
    return last.current;
  }, [texts, names]);
  return useSyncExternalStore(texts.subscribe, read);
}

/**
 * Shows the typing without a place.
 *
 * @param props - the scene
 * @returns the typing, or only the silent place it is announced in when there is none
 */
export function KeptTexts(props: KeptTextsProps): ReactElement {
  const t = messages.useT();
  const title = useId();
  const { texts, drafts = [] } = props;
  const kept = keptOf(texts);
  const fields = useSyncExternalStore(kept.subscribe, kept.read);
  // Who may only read sees no field to write in, so words of lines not stored yet stay in sight here.
  const names = useMemo(
    () => (props.canEdit ? [] : props.scene.steps.filter((step) => isObject(step) && typeof step.id === "string").flatMap((step) => [textOf(step.id), ...answersOf(step).map((answer) => answerTextOf(step.id, answer.id))])),
    [props.canEdit, props.scene.steps],
  );
  const unsaved = useUnsaved(texts, names);
  const root = useRef<HTMLElement>(null);
  const before = useRef(0);
  // The field the person wrote in is gone, so the keyboard goes to the words and not to a button that could be pressed by accident.
  useLayoutEffect(() => {
    if (fields.length > before.current && document.activeElement === document.body) root.current?.focus();
    before.current = fields.length;
  }, [fields]);
  const any = fields.length + drafts.length + unsaved.length > 0;
  // A screen reader hears only what changes in a place it knows, so the place is there first and the words follow.
  const [told, setTold] = useState(false);
  useEffect(() => {
    if (!any) return undefined;
    const timer = setTimeout(() => setTold(true), KNOWN);
    return () => clearTimeout(timer);
  }, [any]);
  const status = (
    <div role="status" className="sr-only">
      {told && any ? t("texts.keptTitle") : null}
    </div>
  );
  if (!any) return <>{status}</>;

  const sign = "mt-0.5 size-4 shrink-0";
  return (
    <>
      {status}
      <section ref={root} tabIndex={-1} aria-labelledby={title} className="mx-3 mb-2 max-h-[45%] shrink-0 overflow-y-auto rounded-[10px] border border-state-outdated-text/40 bg-state-outdated-text/5 px-3 py-2 outline-none focus-visible:ring-2 focus-visible:ring-ring">
        <h2 id={title} className="text-ui font-medium text-foreground">
          {t("texts.keptTitle")}
        </h2>
        <ul>
          {fields.map(({ key, kind, text }) => (
            <KeptText key={`field ${key}`} text={text} what={t(FIELDS[kind].what)} hint={t(FIELDS[kind].hint)} icon={<CircleSlash aria-hidden className={sign} />}>
              <Button variant="tertiary" size="sm" onClick={() => kept.drop(key)}>
                {t("texts.letGo")}
              </Button>
            </KeptText>
          ))}
          {unsaved.map(({ name, text }) => (
            <KeptText key={`line ${name}`} text={text} what={t("texts.notSaved")} hint={t("texts.lockedLine")} icon={<TriangleAlert aria-hidden className={sign} />} />
          ))}
          {drafts.map((text, index) => (
            <KeptText key={`draft ${String(index)}`} text={text} what={t("texts.notSaved")} hint={t("texts.locked")} icon={<TriangleAlert aria-hidden className={sign} />} />
          ))}
        </ul>
      </section>
    </>
  );
}
