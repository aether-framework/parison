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
 * Asks who is in the scene.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet } from "@parison/module-sdk";
import { Button, cn, Combobox } from "@parison/ui";
import { User, Users } from "lucide-react";
import { useRef, useState } from "react";
import type { ReactElement } from "react";

import { Hint } from "../details/editors/Hint.tsx";
import { focusSoon } from "../details/problems/goTo.ts";
import type { PlaceProps } from "../frame/places.ts";
import { useHere } from "../here/here.ts";
import { messages } from "../messages.ts";
import { isObject } from "../scene/document.ts";
import type { CastMemberJson } from "../scene/document.ts";
import { characterOf, memberOf } from "./cast.ts";
import { MemberFields } from "./MemberFields.tsx";
import { Row } from "./Row.tsx";
import { useCharacters, useWho } from "./useWho.ts";

/**
 * Asks who is in the scene, and shows what is known of the one who is chosen.
 *
 * @param props - the scene, and whether it is still empty
 * @returns the question
 */
export function CastQuestion(props: PlaceProps & { readonly first: boolean }): ReactElement {
  const { name, scene, canEdit, edit, nameOf, here, first } = props;
  const t = messages.useT();
  const [chosen, setChosen] = useState<string | null>(null);
  const people = useRef<HTMLDivElement>(null);
  // Somebody who was marked elsewhere, such as in the list of what is broken, opens here.
  const marked = useHere(here, (state) => state.person);
  const [followed, setFollowed] = useState<string | null>(null);
  if (marked !== followed) {
    setFollowed(marked);
    if (marked !== null) setChosen(marked);
  }
  const who = useWho(scene, nameOf);
  const { found } = useCharacters();
  const cast = scene.cast.filter((member) => isObject(member) && typeof member.id === "string");
  const add = (value: string): void => {
    const taken = who.take(value);
    const [joins] = taken.edits;
    if (joins === undefined) setChosen(taken.id);
    else edit(joins);
  };
  // The button the keyboard was on goes with the person who is taken out.
  const gone = (): void => {
    setChosen(null);
    focusSoon(() => people.current?.querySelector<HTMLElement>("input, [role=combobox]"));
  };
  const there = new Set(cast.map(characterOf));
  const lower = name.toLocaleLowerCase();
  const told = found.state === "ready" ? found.value.filter((each) => each.name.length > 1 && !there.has(each.id) && lower.includes(each.name.toLocaleLowerCase())).slice(0, 3) : [];
  const names = cast.map((member) => nameOf(member.id).text).join(", ");
  return (
    <Row icon={Users} asked={marked !== null} label={t("cast.question")} first={first} open={cast.length === 0} value={cast.length === 0 ? t("cast.nobody") : names}>
      <div ref={people} className="flex flex-wrap items-center gap-2">
        {cast.map((member) => (
          <button
            key={member.id}
            type="button"
            aria-expanded={chosen === member.id}
            onClick={() => setChosen(chosen === member.id ? null : member.id)}
            className={cn(
              "text-ui flex min-h-9 max-w-full items-center gap-2 rounded-md border py-1 ps-1.5 pe-3 text-foreground outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring",
              chosen === member.id ? "border-primary bg-muted" : "border-border",
            )}
          >
            <Face member={member} />
            <span className={cn("truncate", nameOf(member.id).broken && "text-state-problem-text")}>{nameOf(member.id).text}</span>
          </button>
        ))}
        {canEdit ? (
          <Combobox
            aria-label={t("cast.add")}
            value={null}
            placeholder={t("cast.somebody")}
            options={who.options.filter((option) => !cast.some((member) => member.id === option.value))}
            acceptTyped={who.typed}
            emptyText={t("form.typeName")}
            className="w-44"
            onValueChange={add}
          />
        ) : null}
      </div>
      {canEdit && told.length > 0 ? (
        <div className="flex flex-wrap gap-2">
          {told.map((each) => (
            <Button key={each.id} type="button" variant="secondary" size="sm" onClick={() => add(`character:${each.id}`)}>
              {t("cast.told", { name: each.name })}
            </Button>
          ))}
        </div>
      ) : null}
      {first && cast.length === 0 ? <p className="text-caption text-text-secondary">{t(who.characters === "ready" ? "cast.hint" : who.characters === "absent" ? "cast.absent" : who.characters === "loading" ? "speaker.loading" : "form.charactersFailed")}</p> : null}
      {chosen === null ? null : memberOf(scene, chosen) === undefined ? <Hint problem>{t("cast.went")}</Hint> : <MemberFields key={chosen} {...props} member={chosen} onGone={gone} />}
    </Row>
  );
}

/**
 * The face of somebody, or a plain figure for somebody who has none.
 *
 * @param props - who it is
 * @returns the picture
 */
function Face({ member }: { readonly member: CastMemberJson }): ReactElement {
  const character = characterOf(member);
  const plain = <User aria-hidden className="size-6 shrink-0 p-1 text-text-secondary" />;
  const { look } = member as CastMemberJson & { readonly look?: unknown };
  if (character === null) return plain;
  return (
    <span aria-hidden className="size-6 shrink-0">
      <ProvidedOutlet slot="core.npc/figure@1" props={{ character, size: 24, ...(typeof look === "string" ? { outfit: look } : {}) }} absent={plain} loading={plain} fallback={plain} />
    </span>
  );
}
