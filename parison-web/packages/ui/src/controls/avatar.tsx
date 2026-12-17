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
 * A person's mark: their initials on a quiet ground, with a small robot badge where an agent acts for them.
 *
 * @packageDocumentation
 */

import { Bot } from "lucide-react";
import type { ReactElement } from "react";

import { cn } from "../lib/cn.ts";

/**
 * A person as the avatar needs them.
 */
export interface AvatarPerson {
  /** The name people see. */
  readonly displayName: string;
  /** The login name, used when the display name gives no letters. */
  readonly username: string;
  /**
   * The agent that acts for the person, absent for the person themselves: its name (such as `Claude`) and whether it
   * appears as a participant of its own ("Lektor-Bot (for Jonas)") or as a badge on the person ("Aiko (via Claude)").
   * An agent is never shown as its person alone.
   */
  readonly agent?: { readonly name: string; readonly ownParticipant: boolean };
}

/**
 * The properties of {@link Avatar}.
 */
export interface AvatarProps {
  /** The person. */
  readonly person: AvatarPerson;
  /** Extra classes, for example a size. */
  readonly className?: string;
}

/**
 * Splits a text into the characters a reader sees, so that an emoji or a letter with combining marks stays whole.
 *
 * @param text - the text
 * @returns its grapheme clusters
 */
function graphemes(text: string): string[] {
  if (typeof Intl.Segmenter === "function") {
    return Array.from(new Intl.Segmenter(undefined, { granularity: "grapheme" }).segment(text), (part) => part.segment);
  }
  return Array.from(text);
}

/**
 * Two letters standing for a person: the initials of the first two words of the display name, else its first two
 * letters, else the first two letters of the login name.
 *
 * @remarks
 * Spaces around and between the words do not count, and a letter is what the reader sees as one, so an emoji or an
 * accented letter written with a combining mark is never cut in half.
 *
 * @example
 * ```ts
 * initials({ displayName: "Mira Kowalski", username: "mira" }); // "MK"
 * initials({ displayName: "  Erik  ", username: "erik" }); // "ER"
 * ```
 *
 * @param person - the person
 * @returns the initials, upper case
 */
export function initials(person: AvatarPerson): string {
  const words = person.displayName.trim().split(/\s+/).filter((word) => word.length > 0);
  const first = (word: string | undefined): string => graphemes(word ?? "")[0] ?? "";
  const letters = words.length >= 2 ? first(words[0]) + first(words[1]) : graphemes(words[0] ?? "").slice(0, 2).join("");
  return (letters || graphemes(person.username.trim()).slice(0, 2).join("")).toUpperCase();
}

/**
 * Shows a person as their initials on a quiet neutral ground, and an agent so that it can never be taken for a
 * person.
 *
 * @remarks
 * Decoration next to the person's name, which is always written out beside it or in a tooltip, so it is hidden from
 * assistive technology; name an agent there with `actorName` of `@parison/module-sdk` ("Aiko (via Claude)"). It is
 * 32 px by default; pass a size class such as `size-7` to change it. It never shrinks below 24 px, so the 12 px
 * initials always fit, and a smaller size class is held at that floor.
 *
 * An agent shows in two ways, by its {@link AvatarPerson.agent}:
 *
 * - as a badge on its person: the person's round avatar with a small robot mark at its lower end corner;
 * - as a participant of its own: the agent's initials on a rounded square, never the round shape of a person, with
 *   the same robot mark.
 *
 * The mark is drawn in the neutral ink of the avatar, never in a state color: an agent is not a state. The shape and
 * the mark carry the difference without color, and in forced colors both keep their outline.
 *
 * @example
 * ```tsx
 * <Avatar person={{ displayName: "Aiko", username: "aiko", agent: { name: "Claude", ownParticipant: false } }} />
 * <Avatar person={{ displayName: "Jonas", username: "jonas", agent: { name: "Lektor-Bot", ownParticipant: true } }} />
 * ```
 *
 * @param props - the person and extra classes
 * @returns the avatar
 */
export function Avatar({ person, className }: AvatarProps): ReactElement {
  const agent = person.agent;
  const own = agent?.ownParticipant === true;
  // An agent of its own shows its own letters: Lektor-Bot is "LE", never the "JO" of the person it acts for.
  const letters = own ? initials({ displayName: agent.name, username: agent.name }) : initials(person);
  return (
    <span
      aria-hidden
      data-agent={agent === undefined ? undefined : own ? "own" : "badge"}
      className={cn(
        "relative inline-flex size-8 min-h-6 min-w-6 shrink-0 items-center justify-center border border-border bg-secondary "
          + "text-caption leading-none font-semibold tracking-tight text-foreground",
        own ? "rounded-md" : "rounded-full",
        className,
      )}
    >
      {letters}
      {agent === undefined ? null : (
        <span
          data-agent-badge=""
          className={cn(
            "absolute -end-1 -bottom-1 inline-flex size-3.5 items-center justify-center rounded-full border border-border bg-background",
            "text-foreground ring-1 ring-background forced-colors:border-[CanvasText]",
          )}
        >
          <Bot className="size-2.5" strokeWidth={2.25} />
        </span>
      )}
    </span>
  );
}
