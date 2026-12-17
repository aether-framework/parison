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
 * Picks who speaks a line.
 *
 * @packageDocumentation
 */

import { Button, cn, DropdownMenu, Input } from "@parison/ui";
import { ChevronDown } from "lucide-react";
import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import type { CastMemberJson } from "../scene/document.ts";
import { isObject } from "../scene/document.ts";
import type { SpeakerName } from "../scene/useSpeakers.ts";
import { NARRATOR } from "./speaker.ts";
import type { Speaker } from "./speaker.ts";

/** The properties of {@link SpeakerPicker}. */
export interface SpeakerPickerProps {
  /** Who speaks now; `null` while nobody was picked. */
  readonly speaker: Speaker | null;
  /** The cast. */
  readonly cast: readonly CastMemberJson[];
  /** Names somebody in the cast. */
  readonly nameOf: (member: unknown) => SpeakerName;
  /** Whether it stands in a row, where it takes no more room than the name alone. */
  readonly inRow?: boolean;
  /** Called with the one picked. */
  readonly onPick: (speaker: Speaker) => void;
  /** Called with a typed name when the field goes away before the name was taken. */
  readonly onLost: (name: string) => void;
  /** Called when the picking is over, so that the keyboard goes back to the words. */
  readonly onDone: () => void;
}

/**
 * Draws the name of who speaks, which opens the choice of everybody else.
 *
 * @param props - who speaks and who could
 * @returns the button, or the field for the name of somebody new
 */
export function SpeakerPicker(props: SpeakerPickerProps): ReactElement {
  const t = messages.useT();
  const [name, setName] = useState<string | null>(null);
  const field = useRef<HTMLInputElement>(null);
  const { speaker, cast, nameOf, onPick, onDone, onLost } = props;
  // What is typed right now, for the moment the field goes away around it.
  const typing = useRef("");
  const type = (next: string | null): void => {
    typing.current = next ?? "";
    setName(next);
  };
  const lose = useRef(onLost);
  useLayoutEffect(() => {
    lose.current = onLost;
  });
  useLayoutEffect(
    () => () => {
      const { current } = typing;
      typing.current = "";
      if (current.trim() !== "") lose.current(current);
    },
    [],
  );
  const naming = name !== null;
  useEffect(() => {
    if (naming) field.current?.focus();
  }, [naming]);
  const shown = speaker === null ? t("list.nobodyYet") : speaker.is === "member" ? nameOf(speaker.id).text : speaker.is === "named" ? speaker.name : t(speaker.is === "player" ? "list.player" : "speaker.narrator");
  if (name !== null) {
    const take = (): void => {
      type(null);
      if (name.trim() !== "") onPick({ is: "named", name: name.trim() });
    };
    return (
      <Input
        ref={field}
        value={name}
        maxLength={80}
        aria-label={t("list.somebodyName")}
        placeholder={t("list.somebodyName")}
        onChange={(event) => type(event.target.value)}
        onBlur={take}
        onKeyDown={(event) => {
          if (event.nativeEvent.isComposing || (event.key !== "Enter" && event.key !== "Escape")) return;
          event.preventDefault();
          event.stopPropagation();
          if (event.key === "Enter") take();
          else type(null);
          onDone();
        }}
        className="h-9 w-48 max-w-full"
      />
    );
  }
  const others = cast.filter((member) => isObject(member) && !(isObject(member.who) && member.who.player === true));
  return (
    <DropdownMenu.Root>
      <DropdownMenu.Trigger asChild>
        <Button variant="tertiary" aria-label={t("list.change", { name: shown })} className={cn("max-w-full min-w-0 justify-start gap-1 px-2", props.inRow === true && "text-caption -my-1 h-7")}>
          <span className="truncate">{shown}</span>
          <ChevronDown aria-hidden className="size-4 shrink-0" />
        </Button>
      </DropdownMenu.Trigger>
      <DropdownMenu.Content
        align="start"
        className="max-h-80 min-w-48 overflow-y-auto"
        onCloseAutoFocus={(event) => {
          event.preventDefault();
          if (field.current === null) onDone();
        }}
      >
        <DropdownMenu.Label>{t("list.speaker")}</DropdownMenu.Label>
        {others.map((member, index) => (
          <DropdownMenu.Item key={`${String(index)}:${member.id}`} onSelect={() => onPick({ is: "member", id: member.id })}>
            {nameOf(member.id).text}
          </DropdownMenu.Item>
        ))}
        {speaker?.is === "named" ? <DropdownMenu.Item onSelect={() => onPick(speaker)}>{speaker.name}</DropdownMenu.Item> : null}
        <DropdownMenu.Item onSelect={() => onPick({ is: "player" })}>{t("list.player")}</DropdownMenu.Item>
        <DropdownMenu.Item onSelect={() => onPick(NARRATOR)}>{t("speaker.narrator")}</DropdownMenu.Item>
        <DropdownMenu.Separator />
        <DropdownMenu.Item onSelect={() => type("")}>{t("list.somebody")}</DropdownMenu.Item>
      </DropdownMenu.Content>
    </DropdownMenu.Root>
  );
}
