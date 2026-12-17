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
 * Puts a character of the project into an answer, next to what the person types there.
 *
 * @packageDocumentation
 */

import { openDocument } from "@parison/module-sdk";
import type { DocumentHandle, JsonPath } from "@parison/module-sdk";
import { Button, Combobox } from "@parison/ui";
import { useMemo, useState } from "react";
import type { ReactElement } from "react";

import type { StoryJson } from "../api.ts";
import { CharactersWay } from "../cast/CharactersWay.tsx";
import { useCharacters } from "../cast/useCharacters.ts";
import { answerOf, setAnswer } from "../model/story.ts";
import { typeText } from "../service/place.ts";

import { startMessages } from "./messages.ts";
import { withName } from "./withName.ts";

/** The properties of {@link CharacterPick}. */
export interface CharacterPickProps {
  /** The story. */
  readonly story: DocumentHandle<StoryJson>;
  /** The id of the question that is answered. */
  readonly question: string;
  /** Where its answer is in the story. */
  readonly path: JsonPath;
  /** What the change is called in the undo history. */
  readonly changeLabel: string;
}

/**
 * Offers the characters of the project, and the way to a new one. What the person typed always stays; a name is only
 * added to it.
 *
 * @param props - the properties
 * @returns the choice; nothing without the Characters module and for somebody who only reads
 */
export function CharacterPick({ story, question, path, changeLabel }: CharacterPickProps): ReactElement | null {
  const t = startMessages.useT();
  const characters = useCharacters();
  const [told, setTold] = useState("");
  const options = useMemo(() => [...characters.names].map(([value, label]) => ({ value, label })).sort((one, other) => one.label.localeCompare(other.label)), [characters.names]);
  if (!story.canEdit || characters.status === "off" || characters.status === "loading") return null;
  const { list } = characters;
  /**
   * Puts the name of a character into the answer.
   *
   * @param id - the document id of the character
   */
  const pick = (id: string): void => {
    const name = characters.names.get(id);
    if (name === undefined) return;
    const text = answerOf(story.held, question);
    const next = withName(text, name);
    if (next === text) {
      setTold(t("pick.there", { name }));
      return;
    }
    const done = typeText(story, { path, seen: story.held, write: (content, typed) => setAnswer(content, question, typed) }, next, { label: changeLabel });
    setTold(done ? t("pick.added", { name }) : t("pick.notAdded", { name }));
  };
  return (
    <div className="flex flex-col items-start gap-2">
      <CharactersWay characters={characters} canEdit />
      {options.length === 0 ? null : (
        <div className="flex w-full flex-wrap items-center gap-2">
          <Combobox value={null} options={options} aria-label={t("pick.label")} placeholder={t("pick.label")} emptyText={t("pick.empty")} className="w-full max-w-sm" onValueChange={pick} />
          {list === null ? null : <Button variant="tertiary" onClick={() => openDocument(list)}>{t("pick.make")}</Button>}
        </div>
      )}
      <p role="status" className="text-ui text-text-secondary empty:hidden">{told}</p>
    </div>
  );
}
