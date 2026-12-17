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
 * The characters of the project that are not in the conversation yet, as entries of a menu.
 *
 * @packageDocumentation
 */

import { DropdownMenu } from "@parison/ui";
import type { ReactElement } from "react";

import type { ParticipantJson } from "../api.ts";
import { messages } from "../messages.ts";
import { usePlace } from "./tools.ts";
import { characterOf, useCharacters } from "./useCast.ts";

/** The properties of {@link CharacterItems}. */
interface CharacterItemsProps {
  /** What stands above them. */
  readonly label: string;
  /** Called with the character the person chose. */
  readonly onPick: (who: ParticipantJson["who"]) => void;
}

/**
 * Draws the entries, or says that the characters are on their way or did not load; nothing while there are no others.
 *
 * @param props - what stands above them and what to do with the choice
 * @returns the entries
 */
export function CharacterItems({ label, onPick }: CharacterItemsProps): ReactElement | null {
  const t = messages.useT();
  const { dialog } = usePlace();
  const characters = useCharacters();
  if (characters?.state === "loading") return <DropdownMenu.Item disabled>{t("start.loading")}</DropdownMenu.Item>;
  if (characters?.state === "failed") {
    return (
      <DropdownMenu.Item
        onSelect={(event) => {
          event.preventDefault();
          characters.retry();
        }}
      >
        {`${t("panel.charactersFailed")} ${t("act.retry")}`}
      </DropdownMenu.Item>
    );
  }
  if (characters?.state !== "ready") return null;
  const present = new Set(dialog.cast.map(characterOf));
  const others = characters.value.filter((each) => !present.has(each.id));
  if (others.length === 0) return null;
  return (
    <>
      <DropdownMenu.Label>{label}</DropdownMenu.Label>
      {others.map((each) => (
        <DropdownMenu.Item key={each.id} onSelect={() => onPick({ character: { document: each.id, type: "character" } })}>
          {each.name === "" ? t("speaker.unnamed") : each.name}
        </DropdownMenu.Item>
      ))}
    </>
  );
}
