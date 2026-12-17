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
 * Who talks in the conversation, to add somebody, give them another name or take them out.
 *
 * @packageDocumentation
 */

import { stableId } from "@parison/module-sdk";
import { DropdownMenu } from "@parison/ui";
import { ChevronDown, CircleAlert, UserPlus } from "lucide-react";
import { useRef, useState } from "react";
import type { ReactElement } from "react";

import type { ParticipantJson } from "../api.ts";
import { addToCast, memberOf, removeFromCast, renameInCast } from "../edit/cast.ts";
import { messages } from "../messages.ts";
import { isObject } from "../script/document.ts";
import { CharacterItems } from "./CharacterItems.tsx";
import { NameField } from "./NameField.tsx";
import { usePlace } from "./tools.ts";
import { extraOf } from "./useCast.ts";

/** How somebody in the strip looks. */
const CHIP = "text-ui flex h-7 max-w-60 min-w-0 cursor-pointer items-center gap-1 rounded-md px-2 text-foreground outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring";

/** The player, as the cast stores them. */
const PLAYER: ParticipantJson["who"] = { player: true };

/** What stands for a new name; no cast member has such an id. */
const NEW = "+";

/**
 * Draws who talks.
 *
 * @param props - the place whose name is being typed and what changes it: an id of the cast, `+` for somebody new
 * @returns the strip
 */
export function CastStrip({ naming, setNaming }: { readonly naming: string | null; readonly setNaming: (id: string | null) => void }): ReactElement {
  const t = messages.useT();
  const { dialog, nameOf, tools } = usePlace();
  const strip = useRef<HTMLDivElement>(null);
  const [back, setBack] = useState(NEW);
  const speaks = (id: string): number => dialog.nodes.filter((node) => isObject(node) && isObject(node.line) && node.line.speaker === id).length;
  const name = (id: string): void => {
    setBack(id);
    setNaming(id);
  };
  const add = (who: ParticipantJson["who"]): void => {
    tools.edit(addToCast({ id: stableId(), who }));
  };
  // The menu gives the keyboard back to its button, unless it opened the field.
  const closed = (event: Event): void => {
    if (naming !== null) event.preventDefault();
  };
  const member = dialog.cast.find((each) => isObject(each) && each.id === naming);
  const extra = extraOf(member);
  return (
    <div ref={strip} className="flex flex-col gap-2">
      <div role="group" aria-label={t("cast.label")} className="-ms-2 flex min-w-0 flex-wrap items-center gap-x-1 gap-y-0.5">
        {dialog.cast.filter(isObject).map((each) => {
          const known = nameOf(each.id);
          const count = speaks(each.id);
          return (
            <DropdownMenu.Root key={each.id}>
              <DropdownMenu.Trigger asChild>
                <button type="button" data-member={each.id} aria-label={t("cast.menu", { name: known.text })} className={CHIP}>
                  {known.broken ? <CircleAlert aria-hidden className="size-4 shrink-0 text-state-problem-text" /> : null}
                  <span className="truncate">{known.text}</span>
                  <ChevronDown aria-hidden className="size-3.5 shrink-0 text-text-secondary" />
                </button>
              </DropdownMenu.Trigger>
              <DropdownMenu.Content align="start" onCloseAutoFocus={closed}>
                {extraOf(each) !== undefined ? <DropdownMenu.Item onSelect={() => name(each.id)}>{t("cast.rename")}</DropdownMenu.Item> : null}
                <DropdownMenu.Item onSelect={() => tools.edit(removeFromCast(each.id))}>{count === 0 ? t("cast.remove") : t("cast.removeSpeaks", { count })}</DropdownMenu.Item>
              </DropdownMenu.Content>
            </DropdownMenu.Root>
          );
        })}
        <DropdownMenu.Root>
          <DropdownMenu.Trigger asChild>
            <button type="button" data-member={NEW} className={`${CHIP} font-medium text-accent-text`}>
              <UserPlus aria-hidden className="size-4 shrink-0" />
              {t("cast.add")}
            </button>
          </DropdownMenu.Trigger>
          <DropdownMenu.Content align="start" className="max-h-80 min-w-56 overflow-y-auto" onCloseAutoFocus={closed}>
            {memberOf(dialog.cast, PLAYER) === undefined ? <DropdownMenu.Item onSelect={() => add(PLAYER)}>{t("cast.player")}</DropdownMenu.Item> : null}
            <CharacterItems label={t("cast.character")} onPick={add} />
            <DropdownMenu.Separator />
            <DropdownMenu.Item onSelect={() => name(NEW)}>{t("cast.extra")}</DropdownMenu.Item>
          </DropdownMenu.Content>
        </DropdownMenu.Root>
      </div>
      {naming !== null && (naming === NEW || extra !== undefined) ? (
        <NameField
          key={naming}
          autoFocus
          draft={`cast/${naming}`}
          label={t("cast.newName")}
          hint={t("panel.somebodyHint")}
          value={extra ?? ""}
          onStore={(text) => {
            const refusal = tools.edit(naming === NEW ? addToCast({ id: stableId(), who: { extra: text } }) : renameInCast(naming, text));
            return refusal === null || refusal === "nothing";
          }}
          onDone={() => {
            setNaming(null);
            strip.current?.querySelector<HTMLElement>(`[data-member="${CSS.escape(back)}"]`)?.focus();
          }}
        />
      ) : null}
    </div>
  );
}
