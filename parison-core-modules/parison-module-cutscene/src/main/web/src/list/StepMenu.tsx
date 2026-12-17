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
 * What a person can do with the marked steps, in the menu of a row and behind a right click.
 *
 * @packageDocumentation
 */

import type { ContextMenu, DropdownMenu } from "@parison/ui";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import type { StepRow } from "./rows.ts";

/** What can be done with the marked steps. */
export type StepAction = "write" | "details" | "up" | "down" | "together" | "apart" | "cut" | "copy" | "paste" | "double" | "dissolve" | "remove";

/** The properties of {@link StepMenu}. */
export interface StepMenuProps {
  /** The parts to build it from. */
  readonly parts: Pick<typeof DropdownMenu, "Item" | "Separator"> | Pick<typeof ContextMenu, "Item" | "Separator">;
  /** The step marked last. */
  readonly row: StepRow;
  /** Whether it has words to write. */
  readonly words: boolean;
  /** Does something with the marked steps. */
  readonly act: (action: StepAction) => void;
}

/**
 * Draws the entries of the menu.
 *
 * @param props - the step
 * @returns the entries
 */
export function StepMenu({ parts, row, words, act }: StepMenuProps): ReactElement {
  const t = messages.useT();
  const { Item, Separator } = parts;
  return (
    <>
      {words ? <Item onSelect={() => act("write")}>{t("list.edit")}</Item> : null}
      <Item onSelect={() => act("details")}>{t("list.open")}</Item>
      <Separator />
      <Item onSelect={() => act("up")}>{t("list.moveUp")}</Item>
      <Item onSelect={() => act("down")}>{t("list.moveDown")}</Item>
      {row.together ? <Item onSelect={() => act("apart")}>{t("list.startAlone")}</Item> : row.above === null ? null : <Item onSelect={() => act("together")}>{t("list.startTogether")}</Item>}
      <Separator />
      <Item onSelect={() => act("cut")}>{t("list.cut")}</Item>
      <Item onSelect={() => act("copy")}>{t("list.copy")}</Item>
      <Item onSelect={() => act("paste")}>{t("list.paste")}</Item>
      <Item onSelect={() => act("double")}>{t("list.double")}</Item>
      <Separator />
      {row.ways.length > 0 ? <Item onSelect={() => act("dissolve")}>{t("list.dissolve")}</Item> : null}
      <Item className="text-state-problem-text" onSelect={() => act("remove")}>
        {t("list.remove")}
      </Item>
    </>
  );
}
