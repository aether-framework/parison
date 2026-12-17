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
 * What is open below a row: one question at a time, with the field that answers it.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, stableId, useLanguage } from "@parison/module-sdk";
import { IconButton } from "@parison/ui";
import { X } from "lucide-react";
import { useMemo } from "react";
import type { ReactElement, ReactNode } from "react";

import { changeAnswer } from "../../edit/answers.ts";
import { speakAs } from "../../edit/cast.ts";
import type { DialogEdit } from "../../edit/edit.ts";
import { changeNode } from "../../edit/nodes.ts";
import { messages } from "../../messages.ts";
import { isObject } from "../../script/document.ts";
import type { NodeJson } from "../../script/document.ts";
import type { Panel } from "../here/here.ts";
import { NameField } from "../NameField.tsx";
import type { Row } from "../rows.ts";
import { usePlace } from "../tools.ts";
import { spotBelow } from "../tree/RowMenu.tsx";
import { inLanguage, wayName } from "../tree/telling.ts";
import { useKnown } from "../useCast.ts";
import { AddedForm } from "./AddedForm.tsx";
import { spotsFor, targetsOf } from "./destinations.ts";
import type { Naming } from "./destinations.ts";
import { Picker } from "./PlacePicker.tsx";

/** The properties of {@link WorldField}. */
interface WorldFieldProps {
  /** Whether it is a condition or a list of changes. */
  readonly of: "condition" | "changes";
  /** The question. */
  readonly question: string;
  /** What is stored. */
  readonly value: unknown;
  /** Stores another value. */
  readonly onChange: (value: unknown) => void;
}

/**
 * A condition or changes of the game, edited by the World module.
 *
 * @param props - the value and where to store it
 * @returns the field, or why there is none
 */
function WorldField({ of, question, value, onChange }: WorldFieldProps): ReactElement {
  const t = messages.useT();
  const shared = { value, onChange, readOnly: false, question };
  const absent = (
    <div className="flex flex-col gap-1">
      <p className="text-ui font-medium text-foreground">{question}</p>
      <p className="text-ui text-text-secondary">{t("panel.world")}</p>
    </div>
  );
  return of === "condition" ? <ProvidedOutlet slot="core.world/condition-field@1" props={shared} absent={absent} /> : <ProvidedOutlet slot="core.world/effect-field@1" props={shared} absent={absent} />;
}

/**
 * Returns what places are named with.
 *
 * @returns the names
 */
function useNaming(): Naming {
  const t = messages.useT();
  const language = useLanguage();
  const { ways, partName, nameOf, kindOf } = usePlace();
  return useMemo(
    () => ({ ways, partName, nameOf, wayName: (node, outcome) => wayName(node, outcome, { t, language, kindOf }), say: (spot, values) => t(`panel.${spot}`, values) }),
    [ways, partName, nameOf, kindOf, t, language],
  );
}

/**
 * Asks at which part the conversation goes on.
 *
 * @param props - the part that leads there, if it is there already, and what to do with the answer
 * @returns the field, or that there is no such part
 */
function TargetField({ jump, onPick }: { readonly jump?: NodeJson; readonly onPick: (target: string) => void }): ReactElement {
  const t = messages.useT();
  const { dialog } = usePlace();
  const naming = useNaming();
  const choices = useMemo(() => targetsOf(dialog, jump?.id, naming), [dialog, jump?.id, naming]);
  const chosen = choices.findIndex((choice) => choice.value === jump?.target);
  if (choices.length === 0) return <p className="text-ui text-text-secondary">{t("panel.noPlace")}</p>;
  return <Picker label={t("panel.jump")} choices={choices} {...(chosen === -1 ? {} : { chosen })} onPick={onPick} />;
}

/**
 * Asks which scene plays, and tells apart that there is none, that they are on their way, and that they did not load.
 *
 * @param props - the scene that is chosen, and what to do with the answer
 * @returns the field, or why there is none
 */
function SceneField({ scene, onPick }: { readonly scene?: unknown; readonly onPick: (scene: string) => void }): ReactElement {
  const t = messages.useT();
  const { status, list } = useKnown("core.cutscene", "scene");
  if (status !== "ready" || list.length === 0) {
    return (
      <p role={status === "failed" ? "alert" : "status"} className="text-ui text-text-secondary">
        {t(status === "loading" ? "panel.scenesLoading" : status === "failed" ? "panel.scenesFailed" : "panel.scenesNone")}
      </p>
    );
  }
  const now = isObject(scene) ? list.findIndex((each) => each.id === scene.document) : -1;
  return <Picker label={t("panel.call")} choices={list.map((each) => ({ value: each.id, label: each.name }))} {...(now === -1 ? {} : { chosen: now })} onPick={onPick} />;
}

/**
 * Asks where a part goes.
 *
 * @param props - the part
 * @returns the field
 */
function MoveField({ id }: { readonly id: string }): ReactElement {
  const t = messages.useT();
  const { dialog, tools } = usePlace();
  const naming = useNaming();
  const choices = useMemo(() => spotsFor(dialog, id, naming), [dialog, id, naming]);
  if (choices.length === 0) return <p className="text-ui text-text-secondary">{t("edit.refused.edge")}</p>;
  return (
    <Picker
      label={t("panel.to")}
      choices={choices}
      onPick={(spot) => {
        tools.here.open(id, null);
        tools.move(id, spot);
      }}
    />
  );
}

/** The properties of {@link RowPanel}. */
export interface RowPanelProps {
  /** The row it is open below. */
  readonly row: Row;
  /** What is open; the two menus are drawn by the row itself. */
  readonly panel: Exclude<Panel, "add" | "more">;
}

/**
 * Draws what is open below a row.
 *
 * @param props - the row and what is open
 * @returns the field, or nothing when the row has no such thing
 */
export function RowPanel({ row, panel }: RowPanelProps): ReactElement | null {
  const t = messages.useT();
  const language = useLanguage();
  const place = usePlace();
  const { tools, kindOf } = place;
  const { here, edit } = tools;
  const close = (): void => {
    here.open(row.key, null);
    here.settle();
  };
  const store = (wanted: DialogEdit): boolean => {
    const refusal = edit(wanted);
    return refusal === null || refusal === "nothing";
  };
  const node = row.is === "part" ? row.node : undefined;
  const own = ((): ReactNode => {
    switch (panel) {
      case "when":
        if (row.is === "answer") return <WorldField of="condition" question={t("panel.whenAnswer")} value={row.answer.when} onChange={(when) => edit(changeAnswer(row.node.id, row.answer.id, "when", when))} />;
        if (node?.kind !== "if") return null;
        return <WorldField of="condition" question={t("panel.whenIf")} value={node.when} onChange={(when) => edit(changeNode(node.id, "when", when ?? { all: [] }))} />;
      case "effects":
        if (row.is === "answer") {
          return (
            <WorldField
              of="changes"
              question={t("panel.effects")}
              value={row.answer.effects ?? []}
              onChange={(effects) => edit(changeAnswer(row.node.id, row.answer.id, "effects", Array.isArray(effects) && effects.length === 0 ? undefined : effects))}
            />
          );
        }
        if (node?.kind !== "change") return null;
        return <WorldField of="changes" question={t("panel.effects")} value={node.effects} onChange={(effects) => edit(changeNode(node.id, "effects", effects ?? []))} />;
      case "name":
        if (node === undefined) return null;
        return (
          <NameField
            draft={node.id}
            label={t("panel.name")}
            hint={t("panel.nameHint")}
            value={typeof node.name === "string" ? node.name : ""}
            canBeEmpty
            onStore={(name) => store(changeNode(node.id, "name", name === "" ? undefined : name, "name"))}
            onDone={close}
          />
        );
      case "somebody":
        if (node === undefined) return null;
        return <NameField draft={`${node.id}/speaker`} label={t("panel.somebody")} hint={t("panel.somebodyHint")} value="" onStore={(name) => store(speakAs(node.id, { extra: name }, stableId()))} onDone={close} />;
      case "added": {
        const kind = node === undefined ? undefined : kindOf(node);
        return node === undefined || kind === undefined ? null : <AddedForm node={node} kind={kind} label={inLanguage(kind.title, language) ?? t("act.settings")} />;
      }
      case "jump":
        return <TargetField onPick={(target) => tools.add({ is: "jump", target }, spotBelow(place, row))} />;
      case "target":
        return node === undefined ? null : (
          <TargetField
            jump={node}
            onPick={(target) => {
              if (store(changeNode(node.id, "target", target))) close();
            }}
          />
        );
      case "call":
        return <SceneField onPick={(scene) => tools.add({ is: "call", scene }, spotBelow(place, row))} />;
      case "scene":
        return node === undefined ? null : (
          <SceneField
            scene={node.scene}
            onPick={(scene) => {
              if (store(changeNode(node.id, "scene", { document: scene }))) close();
            }}
          />
        );
      case "to":
        return node === undefined ? null : <MoveField id={node.id} />;
    }
  })();
  if (own === null) return null;
  return (
    <div
      data-panel=""
      tabIndex={-1}
      className="mt-1 mb-2 flex min-w-0 items-start gap-2 rounded-[10px] border border-border bg-card px-4 py-3 outline-none focus-visible:ring-2 focus-visible:ring-ring"
      onKeyDown={(event) => {
        // A list or a menu that is open in front takes the key first; its own part of the page is elsewhere.
        if (event.key !== "Escape" || event.defaultPrevented || !(event.target instanceof Node) || !event.currentTarget.contains(event.target)) return;
        event.preventDefault();
        close();
      }}
    >
      <div className="min-w-0 flex-1">{own}</div>
      <IconButton label={t("act.close")} icon={<X aria-hidden />} className="size-7 shrink-0" data-close="" onClick={close} />
    </div>
  );
}
