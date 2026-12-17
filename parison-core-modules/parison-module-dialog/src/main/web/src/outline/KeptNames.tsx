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
 * The names a person typed that could not be stored, to copy them before they are gone.
 *
 * @packageDocumentation
 */

import { useDraftPlaces, useLeftDraft, useLeftPlaces } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { useId, useRef, useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import { NAMES } from "./NameField.tsx";

/** The properties of {@link KeptText}. */
interface KeptTextProps {
  /** The name. */
  readonly text: string;
  /** Lets it go. */
  readonly onDiscard: () => void;
}

/**
 * One name, to copy or to let go.
 *
 * @param props - the name
 * @returns the name with its buttons
 */
function KeptText({ text, onDiscard }: KeptTextProps): ReactElement {
  const t = messages.useT();
  const words = useRef<HTMLSpanElement>(null);
  const [copied, setCopied] = useState<"copied" | "copyFailed" | null>(null);
  const copy = (): void => {
    const failed = (): void => {
      // The words stay marked, so the person can copy them with the keys.
      if (words.current !== null) globalThis.getSelection()?.selectAllChildren(words.current);
      setCopied("copyFailed");
    };
    const clipboard = navigator.clipboard as Clipboard | undefined;
    if (clipboard === undefined) failed();
    else void clipboard.writeText(text).then(() => setCopied("copied"), failed);
  };
  return (
    <li className="flex flex-wrap items-center gap-x-3 gap-y-1">
      <span ref={words} className="text-reading min-w-0 flex-1 basis-48 break-words text-foreground">
        {text}
      </span>
      <span role="status" className="text-caption text-text-secondary">
        {copied === null ? null : t(`kept.${copied}`)}
      </span>
      <span className="flex gap-2">
        <Button variant="secondary" size="sm" onClick={copy}>
          {t("kept.copy")}
        </Button>
        <Button variant="tertiary" size="sm" onClick={onDiscard}>
          {t("kept.discard")}
        </Button>
      </span>
    </li>
  );
}

/**
 * One name that was typed at a place of the conversation.
 *
 * @param props - the place, and what lets it go
 * @returns the name with its buttons
 */
function KeptName({ place, onDiscard }: { readonly place: string; readonly onDiscard: () => void }): ReactElement | null {
  const text = useLeftDraft(`${NAMES}${place}`);
  return text === undefined ? null : <KeptText text={text} onDiscard={onDiscard} />;
}

/** The properties of {@link KeptNames}. */
export interface KeptNamesProps {
  /** Names that were written down before the conversation began, when they can no longer be used there. */
  readonly start?: readonly string[];
  /** Lets one of them go. */
  readonly onDiscardStart?: (name: string) => void;
}

/**
 * Shows the names that wait with the conversation and have no field they could be seen in.
 *
 * @param props - the names of a conversation that did not begin
 * @returns the names, or nothing while none waits
 */
export function KeptNames({ start = [], onDiscardStart }: KeptNamesProps): ReactElement | null {
  const t = messages.useT();
  const title = useId();
  const all = useLeftPlaces(NAMES);
  const [dropped, setDropped] = useState<readonly string[]>([]);
  // Once it is let go, a name typed there later is a new one.
  if (dropped.some((place) => !all.includes(place))) setDropped(dropped.filter((place) => all.includes(place)));
  const places = all.filter((place) => !dropped.includes(place));
  useDraftPlaces(NAMES, dropped.length === 0 ? null : places);
  const count = places.length + start.length;
  if (count === 0) return null;
  return (
    <section aria-labelledby={title} className="flex flex-col gap-2 rounded-[10px] bg-state-outdated-wash px-4 py-3">
      <h2 id={title} className="text-ui font-medium text-foreground">
        {t("kept.title", { count })}
      </h2>
      <p className="text-ui max-w-prose text-text-secondary">{t("kept.hint")}</p>
      <ul className="flex flex-col gap-2">
        {places.map((place) => (
          <KeptName key={place} place={place} onDiscard={() => setDropped((now) => [...now, place])} />
        ))}
        {start.map((name) => (
          <KeptText key={`start:${name}`} text={name} onDiscard={() => onDiscardStart?.(name)} />
        ))}
      </ul>
    </section>
  );
}
