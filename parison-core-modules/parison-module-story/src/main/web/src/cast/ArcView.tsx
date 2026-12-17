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
 * The arc of a character: what they are to the story, and six short questions about who they are and what changes.
 *
 * @packageDocumentation
 */

import { openDocument, useDocument } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { Button, Combobox, cn } from "@parison/ui";
import { ArrowLeft } from "lucide-react";
import { useId, useMemo, useRef } from "react";
import type { ReactElement } from "react";

import type { ArcJson } from "../api.ts";
import { messages } from "../messages.ts";
import { answerArc, ARC_QUESTIONS, setArcCharacter, setArcRole } from "../model/arcs.ts";
import { ARC_DOCUMENT, arcPlace } from "../service/documents.ts";
import { OtherVersion } from "../service/OtherVersion.tsx";
import { SavingStopped } from "../service/SavingStopped.tsx";
import { TextPlace } from "../service/TextPlace.tsx";
import { useStory, useStoryArcs } from "../service/useStory.ts";

import { CharactersWay } from "./CharactersWay.tsx";
import { castMessages } from "./messages.ts";
import { ROLES } from "./people.ts";
import { useCharacters } from "./useCharacters.ts";
import type { Characters } from "./useCharacters.ts";
import "../module.css";

/**
 * Shows an arc with its answers. The character's name comes from the Characters module and is not typed here.
 *
 * @returns the view
 */
export function ArcView(): ReactElement {
  const t = castMessages.useT();
  const shared = messages.useT();
  const id = useId();
  const arc = useDocument(ARC_DOCUMENT);
  const { story } = useStory();
  const characters = useCharacters();
  const character = arc.held.character?.character.document;
  const name = character === undefined ? undefined : characters.names.get(character);
  const title = character === undefined ? t("arc.nobody") : name ?? (characters.status === "off" ? shared("place.arc") : characters.status === "ready" ? t("cast.unnamed") : "…");
  return (
    <div className="h-full min-h-0 overflow-auto">
      <div className="mx-auto flex w-full max-w-[68ch] flex-col gap-8 px-5 py-6 sm:px-8">
        <header className="flex flex-col items-start gap-2">
          {story === null ? null : (
            <Button variant="tertiary" size="sm" className="-ml-2" onClick={() => openDocument(story.id, { intent: { tab: "cast" } })}>
              <ArrowLeft aria-hidden />
              {t("arc.back")}
            </Button>
          )}
          <h1 className="text-title text-balance wrap-anywhere text-foreground">{title}</h1>
          <p className="text-ui text-pretty text-text-secondary">{t(arc.canEdit ? "arc.why" : "readOnly")}</p>
          {character === undefined || name === undefined ? null : <Button variant="link" className="h-auto min-h-7 px-0 text-left whitespace-normal wrap-anywhere" onClick={() => openDocument(character)}>{t("arc.character", { name })}</Button>}
          <SavingStopped document={arc} told={t("arc.stopped")} placeOf={arcPlace} wayTo={() => "here"} />
        </header>
        {character === undefined ? <Whose arc={arc} characters={characters} /> : null}
        {characters.status === "off" || characters.status === "error" ? <CharactersWay characters={characters} canEdit={arc.canEdit} /> : null}
        <RoleChoice arc={arc} />
        {ARC_QUESTIONS.map((question) => (
          <section key={question} aria-labelledby={`${id}-${question}`} className="flex flex-col gap-2">
            <h2 id={`${id}-${question}`} className="text-heading text-balance text-foreground">{t(`${question}.question`)}</h2>
            <p id={`${id}-${question}-hint`} className="text-ui text-pretty text-text-secondary">
              {t(`${question}.hint`)} <span className="font-medium text-foreground">{t("arc.example")}</span> {t(`${question}.example`)}
            </p>
            <TextPlace document={arc} path={[question]} read={(content) => content[question]} write={(content, text) => answerArc(content, question, text)} labelledBy={`${id}-${question}`} describedBy={`${id}-${question}-hint`} changeLabel={t(`${question}.question`)} rows={2} />
          </section>
        ))}
      </div>
    </div>
  );
}

/** The properties of {@link Whose}. */
interface WhoseProps {
  /** The arc, which belongs to nobody yet. */
  readonly arc: DocumentHandle<ArcJson>;
  /** The characters of the project. */
  readonly characters: Characters;
}

/**
 * Asks whose arc it is. Only characters without one are offered, because each has one arc.
 *
 * @param props - the properties
 * @returns the question; nothing for somebody who only reads
 */
function Whose({ arc, characters }: WhoseProps): ReactElement | null {
  const t = castMessages.useT();
  const { byCharacter, status } = useStoryArcs();
  const options = useMemo(() => [...characters.names].filter(([character]) => !byCharacter.has(character)).map(([value, label]) => ({ value, label })), [characters.names, byCharacter]);
  if (!arc.canEdit) return null;
  return (
    <section aria-label={t("arc.whose")} className="flex flex-col items-start gap-2">
      <h2 className="text-heading text-foreground">{t("arc.whose")}</h2>
      {characters.status === "ready" ? <CharactersWay characters={characters} canEdit /> : null}
      {options.length === 0 || status === "loading" ? null : (
        <Combobox value={null} options={options} aria-label={t("arc.whose")} placeholder={t("arc.choose")} emptyText={t("cast.otherEmpty")} className="w-full max-w-sm" onValueChange={(document) => arc.change((content) => setArcCharacter(content, { character: { document } }), { label: t("arc.whoseDid") })} />
      )}
    </section>
  );
}

/**
 * Asks what the character is to the story.
 *
 * @param props - the arc
 * @returns the choices
 */
function RoleChoice({ arc }: { readonly arc: DocumentHandle<ArcJson> }): ReactElement {
  const t = castMessages.useT();
  const id = useId();
  const choices = useRef<HTMLDivElement | null>(null);
  const conflict = arc.conflicts.find((entry) => entry.path.length === 1 && entry.path[0] === "role");
  const chosen = arc.held.role;
  /**
   * Names a role.
   *
   * @param role - its key
   * @returns the name
   */
  const nameOf = (role: unknown): string => {
    const known = ROLES.find((entry) => entry === role);
    return known === undefined ? t("cast.newerRole") : t(`roles.${known}`);
  };
  return (
    <section className="flex flex-col gap-2">
      <h2 id={`${id}-role`} className="text-heading text-foreground">{t("roles.label")}</h2>
      <div ref={choices} role="radiogroup" aria-labelledby={`${id}-role`} className="flex flex-wrap gap-2">
        {ROLES.map((role) => (
          <label key={role} className={cn("text-ui flex min-h-9 items-center gap-2 rounded-md border px-3 py-1.5 text-foreground has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-ring", chosen === role ? "border-primary bg-primary/8" : "border-field-edge", arc.canEdit ? "cursor-pointer" : null)}>
            <input
              type="radio"
              name={`${id}-choice`}
              value={role}
              checked={chosen === role}
              disabled={!arc.canEdit}
              className="size-4 shrink-0 accent-[var(--primary)] outline-none"
              onChange={() => {
                if (conflict === undefined) arc.change((content) => setArcRole(content, role), { label: t("roles.did") });
                else conflict.setMine(role);
              }}
            />
            {t(`roles.${role}`)}
          </label>
        ))}
      </div>
      {ROLES.some((role) => role === chosen) ? null : <p className="text-ui text-text-secondary">{t("cast.newerRole")}</p>}
      <OtherVersion conflict={conflict} theirs={conflict === undefined ? "" : nameOf(conflict.theirs)} canEdit={arc.canEdit} onDecided={() => choices.current?.querySelector<HTMLInputElement>("input:checked")?.focus()} />
    </section>
  );
}
