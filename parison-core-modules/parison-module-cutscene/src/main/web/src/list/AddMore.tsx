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
 * Every kind of step and every moment, each with a sentence that says what it does.
 *
 * @packageDocumentation
 */

import { useDescribedContributions, useLanguage } from "@parison/module-sdk";
import { Dialog, Input } from "@parison/ui";
import { useId, useRef, useState } from "react";
import type { ReactElement, RefObject } from "react";

import type { StepKindJson } from "../api.ts";
import type { PlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { inLanguage } from "../scene/sentence.ts";
import { MOMENTS } from "../start/moments.ts";
import type { Moment } from "../start/moments.ts";

/** What can be added: a moment of several steps, or a step of a kind. */
export type More = { readonly is: "moment"; readonly moment: Moment } | { readonly is: "kind"; readonly type: string };

/** The kinds that belong together, by their names without the module. */
const GROUPS = [
  { title: "add.people", kinds: ["walk", "place", "leave", "turn", "act"] },
  { title: "add.picture", kinds: ["camera", "fade", "flash", "shake", "bars"] },
  { title: "add.sound", kinds: ["sound-start", "sound-fade", "sound-stop"] },
  { title: "add.world", kinds: ["change", "go-to-map", "memory", "end"] },
] as const;

/** The module these kinds come from. */
const OWN = "core.cutscene:";

/** The properties of {@link AddMore}. */
export interface AddMoreProps extends Pick<PlaceProps, "kinds"> {
  /** What gets the keyboard afterward. */
  readonly returnFocus: RefObject<HTMLElement | null>;
  /** Called when the dialog closes. */
  readonly close: () => void;
  /** Called with what was picked. */
  readonly onPick: (more: More) => void;
}

/** One entry of the list. */
interface Entry {
  /** What it adds. */
  readonly more: More;
  /** Its name. */
  readonly name: string;
  /** What it does. */
  readonly says: string;
}

/**
 * Offers everything that can be added.
 *
 * @param props - the kinds of steps
 * @returns the dialog
 */
export function AddMore({ kinds, returnFocus, close, onPick }: AddMoreProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const id = useId();
  const added = useDescribedContributions<StepKindJson>("core.cutscene/steps@1");
  const [text, setText] = useState("");
  const find = useRef<HTMLInputElement>(null);
  const entryOf = (type: string): readonly Entry[] => {
    const kind = kinds.get(type);
    return kind === undefined ? [] : [{ more: { is: "kind", type }, name: inLanguage(kind.title, language), says: inLanguage(kind.sentence, language).replaceAll(/\{[^{}]+\}/gu, "…") }];
  };
  const groups: readonly { readonly title: string; readonly entries: readonly Entry[] }[] = [
    { title: t("add.moments"), entries: MOMENTS.map((moment) => ({ more: { is: "moment", moment }, name: t(`moment.${moment}`), says: t(`moment.${moment}Hint`) })) },
    ...GROUPS.map((group) => ({ title: t(group.title), entries: group.kinds.flatMap((kind) => entryOf(`${OWN}${kind}`)) })),
    { title: t("add.others"), entries: [...kinds.keys()].filter((type) => !type.startsWith(OWN)).flatMap(entryOf) },
  ];
  const asked = text.trim().toLocaleLowerCase();
  const fitting = groups.map((group) => ({ ...group, entries: group.entries.filter((entry) => `${entry.name} ${entry.says}`.toLocaleLowerCase().includes(asked)) })).filter((group) => group.entries.length > 0);
  const pick = (entry: Entry | undefined): void => {
    if (entry === undefined) return;
    close();
    onPick(entry.more);
  };
  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open) close();
      }}
      title={t("add.title")}
      initialFocus={find}
      returnFocus={returnFocus}
    >
      <div className="flex min-h-0 flex-col gap-3">
        <Input
          ref={find}
          type="search"
          value={text}
          aria-label={t("add.find")}
          placeholder={t("add.find")}
          onChange={(event) => setText(event.target.value)}
          onKeyDown={(event) => {
            if (event.key !== "Enter" || event.nativeEvent.isComposing) return;
            event.preventDefault();
            if (asked !== "") pick(fitting[0]?.entries[0]);
          }}
        />
        <div className="-mx-2 flex max-h-[50vh] flex-col gap-4 overflow-y-auto px-2 pb-1">
          {fitting.map((group, index) => (
            <section key={group.title} aria-labelledby={`${id}-${String(index)}`}>
              <h3 id={`${id}-${String(index)}`} className="text-ui pb-1 font-medium text-text-secondary">
                {group.title}
              </h3>
              <ul className="flex flex-col">
                {group.entries.map((entry) => (
                  <li key={entry.name}>
                    <button type="button" onClick={() => pick(entry)} className="flex w-full flex-col rounded-md px-2 py-1.5 text-start outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring">
                      <span className="text-ui text-foreground">{entry.name}</span>
                      <span className="text-caption text-text-secondary">{entry.says}</span>
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          ))}
          {fitting.length === 0 ? (
            <p role="status" className="text-ui text-text-secondary">
              {t("add.none")}
            </p>
          ) : null}
          {added.status === "ready" ? null : <p className="text-caption text-text-secondary">{t(added.status === "loading" ? "add.loading" : "add.failed")}</p>}
        </div>
      </div>
    </Dialog>
  );
}
