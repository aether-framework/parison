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
 * Who speaks a line and with which face, to read and to choose.
 *
 * @packageDocumentation
 */

import { stableId } from "@parison/module-sdk";
import { cn, DropdownMenu } from "@parison/ui";
import { ChevronDown, CircleAlert } from "lucide-react";
import { useCallback } from "react";
import type { ReactElement, ReactNode } from "react";

import { speakAs } from "../../edit/cast.ts";
import { changeExpression, changeSpeaker } from "../../edit/nodes.ts";
import { messages } from "../../messages.ts";
import { isObject } from "../../script/document.ts";
import { CharacterItems } from "../CharacterItems.tsx";
import { usePlace } from "../tools.ts";
import { characterOf, useCharacters, useKnown } from "../useCast.ts";

/** How the name of a speaker looks, whether it can be changed or not, so that nothing moves between the two. */
const NAME = "text-ui flex h-7 max-w-full min-w-0 items-center gap-1 rounded-md px-1.5 font-medium text-foreground";

/** How something to choose shows that it can be chosen. */
const CHOOSE = "cursor-pointer outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring";

/** The properties of {@link Chooser}. */
interface ChooserProps {
  /** What the button is called. */
  readonly label: string;
  /** Whether the Tab key reaches the button. */
  readonly tabbable: boolean;
  /** How the button looks. */
  readonly className: string;
  /** What stands in the button. */
  readonly shown: ReactNode;
  /** The entries. */
  readonly children: ReactNode;
}

/**
 * A button that shows what is chosen and offers the rest.
 *
 * @param props - the button and the entries
 * @returns the button with its menu
 */
function Chooser(props: ChooserProps): ReactElement {
  const { here } = usePlace().tools;
  const closed = useCallback(
    (event: Event) => {
      event.preventDefault();
      here.settle();
    },
    [here],
  );
  return (
    <DropdownMenu.Root>
      <DropdownMenu.Trigger asChild>
        <button type="button" aria-label={props.label} tabIndex={props.tabbable ? 0 : -1} className={cn(props.className, CHOOSE)}>
          {props.shown}
          <ChevronDown aria-hidden className="size-3.5 shrink-0 text-text-secondary" />
        </button>
      </DropdownMenu.Trigger>
      <DropdownMenu.Content align="start" className="max-h-80 min-w-56 overflow-y-auto" onCloseAutoFocus={closed}>
        {props.children}
      </DropdownMenu.Content>
    </DropdownMenu.Root>
  );
}

/** The properties of {@link Speaker}. */
interface SpeakerProps {
  /** The name. */
  readonly name: string;
  /** Whether somebody has to look at it. */
  readonly broken: boolean;
}

/**
 * The name of who speaks.
 *
 * @param props - the name
 * @returns the name
 */
export function Speaker({ name, broken }: SpeakerProps): ReactElement {
  return (
    <span className={NAME}>
      {broken ? <CircleAlert aria-hidden className="size-4 shrink-0 text-state-problem-text" /> : null}
      <span className="truncate">{name}</span>
    </span>
  );
}

/**
 * The name of who speaks, as a button to choose somebody else: from the cast first, then from the project.
 *
 * @param props - the line and the name
 * @returns the button with its menu
 */
export function SpeakerMenu({ line, name, broken, tabbable }: SpeakerProps & { readonly line: string; readonly tabbable: boolean }): ReactElement {
  const t = messages.useT();
  const { dialog, nameOf, tools } = usePlace();
  const shown = (
    <>
      {broken ? <CircleAlert aria-hidden className="size-4 shrink-0 text-state-problem-text" /> : null}
      <span className="truncate">{name}</span>
    </>
  );
  return (
    <Chooser label={t("act.speaker", { name })} tabbable={tabbable} className={NAME} shown={shown}>
      {dialog.cast
        .filter((member) => isObject(member) && typeof member.id === "string")
        .map((member) => (
          <DropdownMenu.Item key={member.id} onSelect={() => tools.edit(changeSpeaker(line, member.id))}>
            {nameOf(member.id).text}
          </DropdownMenu.Item>
        ))}
      <DropdownMenu.Item onSelect={() => tools.edit(changeSpeaker(line, undefined))}>{t("speaker.narrator")}</DropdownMenu.Item>
      <CharacterItems label={t("act.notYet")} onPick={(who) => tools.edit(speakAs(line, who, stableId()))} />
      <DropdownMenu.Separator />
      <DropdownMenu.Item onSelect={() => tools.here.open(line, "somebody")}>{t("act.somebody")}</DropdownMenu.Item>
    </Chooser>
  );
}

/**
 * The face a speaker makes, as a button to choose another; nothing while the speaker has no other faces.
 *
 * @param props - the line, its speaker and the face
 * @returns the button with its menu, or nothing
 */
export function FaceMenu({ line, speaker, face, tabbable }: { readonly line: string; readonly speaker: unknown; readonly face: string | undefined; readonly tabbable: boolean }): ReactElement | null {
  const t = messages.useT();
  const { dialog, tools } = usePlace();
  const characters = useCharacters();
  const member = dialog.cast.find((each) => isObject(each) && each.id === speaker);
  const id = member === undefined ? undefined : characterOf(member);
  const found = characters?.state === "ready" ? characters.value.find((each) => each.id === id) : undefined;
  // The project's cast declares the faces, so one can be pointed at only once its document is known.
  const declared = useKnown("core.npc", "cast").list[0]?.id;
  const faces = declared === undefined ? [] : (found?.expressions ?? []);
  if (typeof speaker !== "string" || (faces.length === 0 && face === undefined)) return null;
  const shown = face ?? t("outline.faceUsual");
  return (
    <Chooser label={t("act.face", { name: shown })} tabbable={tabbable} className="text-caption flex h-7 max-w-48 min-w-0 items-center gap-1 rounded-md px-1.5 text-text-secondary" shown={<span className="truncate">{shown}</span>}>
      <DropdownMenu.Item onSelect={() => tools.edit(changeExpression(line, speaker, undefined))}>{t("outline.faceUsual")}</DropdownMenu.Item>
      {faces.map((each) => (
        <DropdownMenu.Item key={each.id} onSelect={() => tools.edit(changeExpression(line, speaker, { cast: { document: declared }, expression: each.id }))}>
          {each.name ?? t("outline.faceUnnamed")}
        </DropdownMenu.Item>
      ))}
    </Chooser>
  );
}
