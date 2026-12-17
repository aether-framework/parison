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
 * Who speaks a line, by the name people know them by.
 *
 * @packageDocumentation
 */

import { useService } from "@parison/module-sdk";
import type { Loadable } from "@parison/module-sdk";
import type { CharacterInfo } from "@parison-api/core.npc";
import { useSyncExternalStore } from "react";

import type { ParticipantJson } from "../api.ts";
import { messages } from "../messages.ts";

/**
 * Stops nothing.
 *
 * @returns nothing
 */
const NOTHING = (): void => undefined;

/**
 * Listens to nothing, while the Characters module is not there.
 *
 * @returns a function that stops nothing
 */
const NEVER = (): (() => void) => NOTHING;

/**
 * Returns the character somebody in the cast is.
 *
 * @param participant - who takes part
 * @returns the id of the character's document, or `null` for anybody else
 */
function characterOf(participant: ParticipantJson): string | null {
  const who: Readonly<Record<string, unknown>> = participant.who;
  const id = (who.character as { readonly document?: unknown } | null | undefined)?.document;
  return typeof id === "string" ? id : null;
}

/**
 * Returns what is told of a character: its state, and its name once it is there.
 *
 * @param found - the answer of the characters service
 * @returns the state and the name
 */
function nameOf(found: Loadable<CharacterInfo> | undefined): readonly (string | null)[] {
  return found === undefined ? [] : [found.state, found.state === "ready" ? found.value.name : null];
}

/** The name of a speaker. */
export interface SpeakerName {
  /** The name, or who it is in words when there is none. */
  readonly text: string;
  /** Whether somebody has to look at it: the speaker is not in the cast, or the character is gone or damaged. */
  readonly broken: boolean;
}

/**
 * Returns a function that names the speakers of a conversation, current while characters are renamed.
 *
 * @param cast - who takes part
 * @returns names a speaker by the id a line has, or the narrator for none
 */
export function useSpeakers(cast: readonly ParticipantJson[]): (speaker: unknown) => SpeakerName {
  const t = messages.useT();
  const characters = useService("core.npc/characters@1", "^1.0");
  // What is read of the cast, as one text: React looks again when a name or the fate of a character changed.
  useSyncExternalStore(characters?.subscribe ?? NEVER, () =>
    JSON.stringify(
      cast.map((participant) => {
        const found = characters === null ? null : characterOf(participant);
        return found === null ? null : nameOf(characters?.get(found));
      }),
    ),
  );
  return (speaker) => {
    if (speaker === undefined) return { text: t("speaker.narrator"), broken: false };
    const participant = cast.find((somebody) => somebody.id === speaker);
    if (participant === undefined) return { text: t("speaker.stranger"), broken: true };
    const who: Readonly<Record<string, unknown>> = participant.who;
    if (who.player === true) return { text: t("speaker.player"), broken: false };
    if (typeof who.extra === "string") return { text: who.extra, broken: false };
    const id = characterOf(participant);
    if (id === null) return { text: t("speaker.unknown"), broken: false };
    if (characters === null) return { text: t("speaker.absent"), broken: false };
    const found = characters.get(id);
    switch (found.state) {
      case "ready":
        return { text: found.value.name === "" ? t("speaker.unnamed") : found.value.name, broken: false };
      case "loading":
        return { text: t("speaker.loading"), broken: false };
      default:
        return { text: t(`speaker.${found.state}`), broken: true };
    }
  };
}
