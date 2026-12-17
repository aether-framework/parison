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
 * The card of the character who says the string in focus, in Translation's context: who speaks, in what role, with
 * the face to picture them by.
 *
 * @packageDocumentation
 */

import { openDocument } from "@parison/module-sdk";
import type { EntryContextProps } from "@parison-api/core.translation";
import { Button } from "@parison/ui";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import { Face } from "../service/Face.tsx";
import { useRoster } from "./roster.ts";

/**
 * Shows the character a string names as its speaker; nothing for a string without one, or whose character is gone.
 *
 * @param props - the string in focus
 * @returns the card, or `null`
 */
export function SpeakerCard(props: EntryContextProps): ReactElement | null {
  const t = messages.useT();
  const roster = useRoster();
  const ref = props.entry.speakerRef;
  const character = ref === null ? undefined : roster.byId.get(ref);
  if (character === undefined) {
    return null;
  }
  const name = character.name || props.entry.speaker || t("cast.unnamed");
  return (
    <div className="flex items-center gap-3">
      <Face portrait={character.portrait} name={name} />
      <div className="flex min-w-0 flex-col items-start gap-0.5">
        <p className="truncate text-ui font-medium text-foreground">{name}</p>
        {character.role === null ? null : <p className="truncate text-caption text-text-secondary">{character.role}</p>}
        <Button type="button" variant="link" size="sm" className="h-auto px-0" onClick={() => openDocument(character.id)}>
          {t("cast.open", { name })}
        </Button>
      </div>
    </div>
  );
}
