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
 * The first question of an empty conversation: who talks?
 *
 * @packageDocumentation
 */

import type { Loadable } from "@parison/module-sdk";
import { Button, cn, Input } from "@parison/ui";
import type { CharacterInfo } from "@parison-api/core.npc";
import { Check, Gamepad2, X } from "lucide-react";
import { useId, useRef } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import { useCharacters } from "../outline/useCast.ts";
import { withTyped } from "./choices.ts";
import type { Choices } from "./choices.ts";

/** The longest name of somebody without a character page. */
const MOST = 80;

/** How somebody to choose looks. */
const PERSON = "text-ui inline-flex min-h-9 max-w-full cursor-pointer items-center gap-1.5 rounded-[10px] border px-3 py-1 text-start outline-none transition-colors duration-150 focus-visible:ring-2 focus-visible:ring-ring motion-reduce:transition-none";

/** The properties of {@link WhoTalks}. */
export interface WhoTalksProps {
  /** Who was chosen so far. */
  readonly choices: Choices;
  /** Changes the choices. */
  readonly onChoose: (change: (before: Choices) => Choices) => void;
  /** Starts the conversation with them. */
  readonly onStart: () => void;
}

/** The properties of {@link Characters}. */
interface CharactersProps extends Omit<WhoTalksProps, "onStart"> {
  /** The project's characters, or `null` while their module is turned off. */
  readonly found: Loadable<readonly CharacterInfo[]> | null;
}

/**
 * The project's characters to choose from, or why there are none.
 *
 * @param props - the characters and the choices
 * @returns the characters
 */
function Characters({ found, choices, onChoose }: CharactersProps): ReactElement {
  const t = messages.useT();
  if (found?.state === "failed") {
    return (
      <div role="alert" className="flex flex-col items-start gap-2">
        <p className="text-ui text-foreground">{t("start.failed")}</p>
        <Button variant="secondary" size="sm" onClick={() => found.retry()}>
          {t("act.retry")}
        </Button>
      </div>
    );
  }
  if (found?.state !== "ready" || found.value.length === 0) {
    const why = found === null ? "start.off" : found.state === "ready" ? "start.none" : "start.loading";
    return (
      <p role="status" className="text-ui max-w-prose text-text-secondary">
        {t(why)}
      </p>
    );
  }
  return (
    <div role="group" aria-label={t("start.characters")} className="flex flex-wrap gap-2">
      {found.value.map(({ id, name }) => {
        const chosen = choices.characters.includes(id);
        return (
          <button
            key={id}
            type="button"
            aria-pressed={chosen}
            className={cn(PERSON, chosen ? "border-accent bg-glass-selected font-medium text-foreground" : "border-border text-foreground hover:bg-glass-hover")}
            onClick={() =>
              onChoose((before) => ({ ...before, characters: before.characters.includes(id) ? before.characters.filter((each) => each !== id) : [...before.characters, id] }))
            }
          >
            {chosen ? <Check aria-hidden className="size-4 shrink-0 text-accent-text" /> : null}
            <span className="min-w-0 break-words">{name === "" ? t("speaker.unnamed") : name}</span>
          </button>
        );
      })}
    </div>
  );
}

/**
 * Asks who talks. Nothing is stored before the person starts, and nothing has to be chosen.
 *
 * @param props - the choices and what to do with them
 * @returns the question
 */
export function WhoTalks({ choices, onChoose, onStart }: WhoTalksProps): ReactElement {
  const t = messages.useT();
  const found = useCharacters();
  const title = useId();
  const field = useId();
  const hint = useId();
  const input = useRef<HTMLInputElement>(null);
  const { characters, extras } = withTyped(choices);
  const named = found?.state === "ready" ? found.value.find(({ id }) => id === characters[0])?.name : undefined;
  const first = characters.length > 0 ? (named === undefined || named === "" ? t("speaker.unnamed") : named) : extras[0];
  return (
    <section aria-labelledby={title} className="flex max-w-2xl flex-col gap-6 pt-4">
      <div className="flex flex-col gap-1">
        <h2 id={title} className="text-heading text-foreground">
          {t("start.question")}
        </h2>
        <p className="text-ui max-w-prose text-text-secondary">{t("start.hint")}</p>
      </div>
      <Characters found={found} choices={choices} onChoose={onChoose} />
      <form
        className="flex flex-col gap-1.5"
        onSubmit={(event) => {
          event.preventDefault();
          onChoose(withTyped);
          input.current?.focus();
        }}
      >
        <label htmlFor={field} className="text-ui font-medium text-foreground">
          {t("start.extra")}
        </label>
        <div className="flex max-w-md gap-2">
          <Input ref={input} id={field} value={choices.typed} maxLength={MOST} aria-describedby={hint} onChange={({ target }) => onChoose((before) => ({ ...before, typed: target.value }))} />
          <Button type="submit" variant="secondary">
            {t("start.addExtra")}
          </Button>
        </div>
        <p id={hint} className="text-caption text-text-secondary">
          {t("start.extraHint")}
        </p>
        {choices.extras.length === 0 ? null : (
          <ul className="flex flex-wrap gap-2 pt-1">
            {choices.extras.map((name) => (
              <li key={name} className="text-ui inline-flex min-h-9 max-w-full items-center gap-1 rounded-[10px] border border-accent bg-glass-selected ps-3 pe-1 text-foreground">
                <span className="min-w-0 font-medium break-words">{name}</span>
                <button
                  type="button"
                  aria-label={t("start.takeOut", { name })}
                  className="flex size-6 shrink-0 cursor-pointer items-center justify-center rounded-md text-text-secondary outline-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
                  onClick={() => {
                    onChoose((before) => ({ ...before, extras: before.extras.filter((each) => each !== name) }));
                    input.current?.focus();
                  }}
                >
                  <X aria-hidden className="size-4" />
                </button>
              </li>
            ))}
          </ul>
        )}
      </form>
      <p className="text-ui flex items-center gap-2 text-foreground">
        <Gamepad2 aria-hidden className="size-4 shrink-0 text-text-secondary" />
        <span>
          <span className="font-medium">{t("start.you")}</span> {t("start.always")}
        </span>
      </p>
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <Button variant="primary" onClick={onStart}>
          {t("start.go")}
        </Button>
        <p aria-live="polite" className="text-ui text-text-secondary">
          {first === undefined ? t("start.alone") : t("start.first", { name: first })}
        </p>
      </div>
    </section>
  );
}
