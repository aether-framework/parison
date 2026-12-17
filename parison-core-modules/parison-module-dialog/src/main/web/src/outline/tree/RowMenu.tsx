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
 * The two menus of a row: what can be added behind it, and everything that can be done with it.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import { DropdownMenu, IconButton } from "@parison/ui";
import { ArrowRight, CircleStop, Clapperboard, Ellipsis, GitFork, MessageCircleQuestionMark, MessageSquare, Plus, Puzzle, WandSparkles } from "lucide-react";
import { useCallback } from "react";
import type { ReactElement, ReactNode } from "react";

import { changeAnswer, innerOfAnswer } from "../../edit/answers.ts";
import type { Spot } from "../../edit/edit.ts";
import { behind, changeNode, dissolveNode } from "../../edit/nodes.ts";
import { withInner } from "../../edit/place.ts";
import { messages } from "../../messages.ts";
import type { Panel } from "../here/here.ts";
import { useHere } from "../here/here.ts";
import type { AnswerRow, PartRow, Row } from "../rows.ts";
import { usePlace } from "../tools.ts";
import type { DialogPlace } from "../tools.ts";
import { inLanguage } from "./telling.ts";
import { useClipActions } from "./useClipActions.ts";

/**
 * Returns the spot right below a row.
 *
 * @param place - the conversation
 * @param row - the row
 * @returns the spot
 */
export function spotBelow(place: Pick<DialogPlace, "dialog">, row: Row): Spot {
  switch (row.is) {
    case "part":
      return behind(place.dialog.nodes, row.node.id);
    case "new":
      return row.place === undefined ? {} : { in: row.place };
    case "answer":
      return { in: { node: row.node.id, outcome: row.answer.id }, after: null };
    case "way":
      return { in: { node: row.node.id, outcome: row.outcome }, after: null };
  }
}

/** The properties of {@link MenuOf}. */
interface MenuOfProps {
  /** The row. */
  readonly row: Row;
  /** Which of the two menus it is. */
  readonly panel: "add" | "more";
  /** What the button is called. */
  readonly label: string;
  /** The picture of the button. */
  readonly icon: ReactNode;
  /** Whether the Tab key reaches the button. */
  readonly tabbable: boolean;
  /** The entries; drawn only while the menu is open. */
  readonly children: () => ReactNode;
}

/**
 * A menu of a row, which the keys can open as well.
 *
 * @param props - the row, the button and the entries
 * @returns the button with its menu
 */
function MenuOf({ row, panel, label, icon, tabbable, children }: MenuOfProps): ReactElement {
  const { tools } = usePlace();
  const { here } = tools;
  const { key } = row;
  const open = useHere(here, (state) => state.at === key && state.panel === panel);
  // An entry that opens something in the row sends the keyboard there only now: until then the menu holds on to it.
  const closed = useCallback(
    (event: Event) => {
      event.preventDefault();
      here.settle(here.state().fresh);
    },
    [here],
  );
  return (
    <DropdownMenu.Root
      open={open}
      onOpenChange={(wanted) => {
        if (wanted) here.open(key, panel);
        else here.close(key, panel);
      }}
    >
      <DropdownMenu.Trigger asChild>
        <IconButton label={label} icon={icon} tabIndex={tabbable ? 0 : -1} className="size-7" />
      </DropdownMenu.Trigger>
      <DropdownMenu.Content align="end" className="max-h-(--radix-dropdown-menu-content-available-height) min-w-56 overflow-y-auto" onCloseAutoFocus={closed}>
        {children()}
      </DropdownMenu.Content>
    </DropdownMenu.Root>
  );
}

/** The properties of {@link Entry}. */
interface EntryProps {
  /** Its picture, or nothing. */
  readonly icon?: ReactNode;
  /** What it does, in words. */
  readonly children: ReactNode;
  /** Does it. */
  readonly onSelect: () => void;
}

/**
 * One entry of a menu.
 *
 * @param props - the words and what it does
 * @returns the entry
 */
function Entry({ icon, children, onSelect }: EntryProps): ReactElement {
  return (
    <DropdownMenu.Item onSelect={onSelect}>
      {icon}
      {children}
    </DropdownMenu.Item>
  );
}

/**
 * The menu with everything that can be added right below a row.
 *
 * @param props - the row
 * @returns the button with its menu
 */
export function AddMenu({ row, tabbable }: { readonly row: Row; readonly tabbable: boolean }): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const place = usePlace();
  const { tools, kinds, kindsAre } = place;
  const open = (panel: Panel) => (): void => tools.here.open(row.key, panel);
  return (
    <MenuOf row={row} panel="add" label={t("act.add")} icon={<Plus aria-hidden />} tabbable={tabbable}>
      {() => {
        const spot = spotBelow(place, row);
        return (
          <>
            <Entry icon={<MessageSquare aria-hidden className="size-4 text-secondary" />} onSelect={() => tools.add({ is: "line" }, spot)}>
              {t("act.addLine")}
            </Entry>
            <Entry icon={<MessageCircleQuestionMark aria-hidden className="size-4 text-secondary" />} onSelect={() => tools.add({ is: "choice" }, spot)}>
              {t("act.addAnswers")}
            </Entry>
            <Entry icon={<GitFork aria-hidden className="size-4 text-secondary" />} onSelect={() => tools.add({ is: "if" }, spot)}>
              {t("act.addIf")}
            </Entry>
            <Entry icon={<WandSparkles aria-hidden className="size-4 text-secondary" />} onSelect={() => tools.add({ is: "change" }, spot)}>
              {t("act.addChange")}
            </Entry>
            <DropdownMenu.Separator />
            <Entry icon={<ArrowRight aria-hidden className="size-4 text-secondary" />} onSelect={open("jump")}>
              {t("act.addJump")}
            </Entry>
            <Entry icon={<Clapperboard aria-hidden className="size-4 text-secondary" />} onSelect={open("call")}>
              {t("act.addCall")}
            </Entry>
            <Entry icon={<CircleStop aria-hidden className="size-4 text-secondary" />} onSelect={() => tools.add({ is: "end" }, spot)}>
              {t("act.addEnd")}
            </Entry>
            {kindsAre === "ready" ? null : <DropdownMenu.Item disabled>{t(kindsAre === "loading" ? "act.partsLoading" : "act.partsFailed")}</DropdownMenu.Item>}
            {kinds.length === 0 ? null : (
              <>
                <DropdownMenu.Separator />
                <DropdownMenu.Label>{t("act.added")}</DropdownMenu.Label>
                {kinds.map((kind) => (
                  <Entry key={kind.type} icon={<Puzzle aria-hidden className="size-4 text-secondary" />} onSelect={() => tools.add({ is: "added", kind }, spot)}>
                    {inLanguage(kind.title, language) ?? kind.type}
                  </Entry>
                ))}
              </>
            )}
          </>
        );
      }}
    </MenuOf>
  );
}

/**
 * What can be done with a part, by its kind.
 *
 * @param props - the row of the part
 * @returns the entries
 */
function PartEntries({ row }: { readonly row: PartRow }): ReactElement {
  const t = messages.useT();
  const place = usePlace();
  const { tools, dialog, kindOf, ways } = place;
  const clip = useClipActions();
  const { node, key } = row;
  const { id } = node;
  const open = (panel: Panel) => (): void => tools.here.open(key, panel);
  const inner = withInner(dialog.nodes, [id]).size - 1;
  const own = { if: ["when", "act.condition"], change: ["effects", "act.effects"], jump: ["target", "act.target"], call: ["scene", "act.scene"], contributed: ["added", "act.settings"] } as const;
  const main = Object.hasOwn(own, node.kind) && (node.kind !== "contributed" || kindOf(node) !== undefined) ? own[node.kind as keyof typeof own] : undefined;
  return (
    <>
      {main === undefined ? null : <Entry onSelect={open(main[0])}>{t(main[1])}</Entry>}
      {node.kind === "call" ? (
        <DropdownMenu.CheckboxItem checked={node.waits === true} onCheckedChange={(waits) => tools.edit(changeNode(id, "waits", waits))}>
          {t("act.waits")}
        </DropdownMenu.CheckboxItem>
      ) : null}
      {node.kind === "choice" ? <Entry onSelect={() => tools.addAnswer(id)}>{t("act.addAnswer")}</Entry> : null}
      <Entry onSelect={open("name")}>{t("act.name")}</Entry>
      {row.ways === 0 ? null : <Entry onSelect={() => tools.fold(id, !row.folded)}>{t(row.folded ? "act.unfold" : "act.fold")}</Entry>}
      <DropdownMenu.Separator />
      {row.lost ? (
        <Entry onSelect={() => tools.move(id, {}, "bringBack")}>{t("act.bringBack")}</Entry>
      ) : (
        <>
          <Entry onSelect={() => tools.step(key, -1)}>{t("act.up")}</Entry>
          <Entry onSelect={() => tools.step(key, 1)}>{t("act.down")}</Entry>
        </>
      )}
      <Entry onSelect={open("to")}>{t("act.to")}</Entry>
      <DropdownMenu.Separator />
      {row.lost ? null : <Entry onSelect={() => clip.copyFromMenu(id)}>{t("act.copy")}</Entry>}
      <Entry onSelect={() => clip.pasteFromMenu(spotBelow(place, row))}>{t("act.pasteBelow")}</Entry>
      <DropdownMenu.Separator />
      {inner > 0 && dissolveNode(id, ways(node, []).list).refused(dialog) === null ? <Entry onSelect={() => tools.remove(id, "stays")}>{t("act.dissolve", { count: inner })}</Entry> : null}
      <Entry onSelect={() => tools.remove(id, "too")}>{inner > 0 ? t("act.removeWith", { count: inner }) : t("act.remove")}</Entry>
    </>
  );
}

/**
 * What can be done with an answer.
 *
 * @param props - the row of the answer
 * @returns the entries
 */
function AnswerEntries({ row }: { readonly row: AnswerRow }): ReactElement {
  const t = messages.useT();
  const place = usePlace();
  const { tools, dialog } = place;
  const clip = useClipActions();
  const { node, answer, key } = row;
  const inner = innerOfAnswer(dialog.nodes, node.id, answer.id).size;
  const open = (panel: Panel) => (): void => tools.here.open(key, panel);
  return (
    <>
      <Entry onSelect={open("when")}>{t("act.when")}</Entry>
      <DropdownMenu.CheckboxItem checked={answer.once === true} onCheckedChange={(once) => tools.edit(changeAnswer(node.id, answer.id, "once", once ? true : undefined))}>
        {t("act.once")}
      </DropdownMenu.CheckboxItem>
      <Entry onSelect={open("effects")}>{t("act.effects")}</Entry>
      <DropdownMenu.Separator />
      <Entry onSelect={() => tools.addAnswer(node.id, answer.id)}>{t("act.addAnswer")}</Entry>
      <Entry onSelect={() => tools.step(key, -1)}>{t("act.up")}</Entry>
      <Entry onSelect={() => tools.step(key, 1)}>{t("act.down")}</Entry>
      <Entry onSelect={() => clip.pasteFromMenu(spotBelow(place, row))}>{t("act.pasteBelow")}</Entry>
      <DropdownMenu.Separator />
      <Entry onSelect={() => tools.removeAnswer(node.id, answer.id)}>{inner > 0 ? t("act.removeWith", { count: inner }) : t("act.remove")}</Entry>
    </>
  );
}

/**
 * The menu with everything that can be done with a part or an answer.
 *
 * @param props - the row
 * @returns the button with its menu
 */
export function MoreMenu({ row, tabbable }: { readonly row: PartRow | AnswerRow; readonly tabbable: boolean }): ReactElement {
  const t = messages.useT();
  return (
    <MenuOf row={row} panel="more" label={t("act.more")} icon={<Ellipsis aria-hidden />} tabbable={tabbable}>
      {() => (row.is === "part" ? <PartEntries row={row} /> : <AnswerEntries row={row} />)}
    </MenuOf>
  );
}

/**
 * The buttons of a part nobody reaches: what to do with it is the question here, so they are always in view.
 *
 * @param props - the row
 * @returns the buttons
 */
export function LostButtons({ row, tabbable }: { readonly row: PartRow; readonly tabbable: boolean }): ReactElement {
  const t = messages.useT();
  const { tools } = usePlace();
  const shared = { type: "button", tabIndex: tabbable ? 0 : -1, className: "text-ui h-7 cursor-pointer rounded-md px-2 font-medium text-accent-text outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring" } as const;
  return (
    <div className="flex shrink-0 flex-wrap">
      <button {...shared} onClick={() => tools.move(row.node.id, {}, "bringBack")}>
        {t("act.bringBack")}
      </button>
      <button {...shared} onClick={() => tools.remove(row.node.id, "too")}>
        {t("act.letGo")}
      </button>
    </div>
  );
}
