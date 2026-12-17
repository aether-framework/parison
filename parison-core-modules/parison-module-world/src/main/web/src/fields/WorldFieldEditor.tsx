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
 * The editors of the World module's field types (`core.world/field-editor@1`), so a field of another module's schema
 * can hold a condition, weekdays, seasons or months, a flag, a variable, a variable's value or a place on a map.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet } from "@parison/module-sdk";
import { Select } from "@parison/ui";
import type { ReactElement } from "react";

import type { TermConditionJson, VariableValueJson, WorldFieldEditorProps, WorldSettingsJson } from "../api.ts";
import { ConditionField } from "../condition/ConditionField.tsx";
import { DraftBox, nameOf, refId, TERM_EDITORS, valueReader, valueText } from "../condition/TermEditors.tsx";
import { BUILT_IN } from "../condition/terms.ts";
import { messages } from "../messages.ts";
import { isVariableValue } from "../model/world.ts";
import { useWorld } from "../world.ts";

/** What every editor here takes: the field's properties and the project's world. */
interface EditorProps extends WorldFieldEditorProps {
  /** The world settings. */
  readonly settings: WorldSettingsJson;
  /** The world document's id, or `null` while there is none. */
  readonly worldId: string | null;
}

/**
 * Edits a value the way a built-in test edits one of its parameters, by lending the value to that test's editor.
 *
 * @param props - the field and the world
 * @param kind - the test whose editor to lend
 * @param param - the parameter the value stands in for
 * @returns the editor
 */
function asParameter(props: EditorProps, kind: "weekday" | "period" | "flag", param: string): ReactElement {
  const Editor = TERM_EDITORS[kind];
  const term: TermConditionJson = { term: BUILT_IN[kind], subject: "here", params: props.value === undefined || props.value === null ? {} : { [param]: props.value } };
  return (
    <Editor
      term={term}
      onChange={(next) => props.onChange((next.params as Readonly<Record<string, unknown>> | undefined)?.[param] ?? null)}
      settings={props.settings}
      worldId={props.worldId}
      readOnly={props.readOnly === true}
      subjects={["here"]}
    />
  );
}

/**
 * Edits a reference to a variable of the world.
 *
 * @param props - the field and the world
 * @returns the editor
 */
function VariableField(props: EditorProps): ReactElement {
  const t = messages.useT();
  const chosen = refId(props.value, "variable");
  if (props.settings.variables.length === 0 && chosen === "") {
    return <span className="text-ui text-text-secondary">{t("condition.pick.noVariables")}</span>;
  }
  const options = props.settings.variables.map((each) => ({ value: each.id, label: nameOf(each) }));
  const known = props.settings.variables.some((each) => each.id === chosen);
  return (
    <Select
      aria-label={t("condition.term.variableQuestion")}
      value={chosen}
      placeholder={t("condition.pick.variable")}
      disabled={props.readOnly === true || props.worldId === null}
      options={known || chosen === "" ? options : [...options, { value: chosen, label: t("condition.pick.missing") }]}
      onValueChange={(variable) => props.worldId !== null && props.onChange({ world: { document: props.worldId }, variable })}
      className="w-64"
    />
  );
}

/**
 * Edits a variable's value. Without another field to say the variable, the value keeps its kind: a whole number stays
 * one, a number stays one, text stays text; an empty field starts as text.
 *
 * @param props - the field
 * @returns the editor
 */
function VariableValueField(props: EditorProps): ReactElement {
  const t = messages.useT();
  const value: VariableValueJson = isVariableValue(props.value) ? props.value : { text: "" };
  const type = "integer" in value ? "INTEGER" : "decimal" in value ? "DECIMAL" : "TEXT";
  return (
    <DraftBox
      key={type}
      label={t("condition.compare.value")}
      value={value}
      format={valueText}
      parse={valueReader(type)}
      unreadable={t(type === "INTEGER" ? "settings.memory.badWhole" : "settings.memory.badNumber")}
      onCommit={(next) => props.onChange(next)}
      readOnly={props.readOnly === true}
      inputMode={type === "TEXT" ? "text" : type === "INTEGER" ? "numeric" : "decimal"}
      className={type === "TEXT" ? "w-64" : "w-28"}
    />
  );
}

/**
 * Edits a place on a map with the Map module's place field.
 *
 * @param props - the field
 * @returns the editor
 */
function LocationField(props: EditorProps): ReactElement {
  const t = messages.useT();
  const raw = props.value as { readonly map?: unknown; readonly object?: unknown } | null | undefined;
  const document = refId(raw?.map, "document");
  const value = document !== "" && typeof raw?.object === "string" ? { map: { document }, object: raw.object } : null;
  return (
    <ProvidedOutlet
      slot="core.map/location-field@1"
      props={{ value, label: t("fields.place"), disabled: props.readOnly === true, onChange: (next) => props.onChange(next) }}
      absent={<span className="text-ui text-text-secondary">{t("fields.needsMap")}</span>}
    />
  );
}

/**
 * Picks the editor of the field's world type.
 *
 * @param props - the field's properties
 * @returns the editor, or a note when the type is not one of the world's
 */
export function WorldFieldEditor(props: WorldFieldEditorProps): ReactElement {
  const t = messages.useT();
  const world = useWorld();
  const editor: EditorProps = { ...props, settings: world.settings, worldId: world.documentId };
  switch (props.type.custom) {
    case "core.world/condition":
      return <ConditionField {...props} />;
    case "core.world/weekdays":
      return asParameter(editor, "weekday", "weekdays");
    case "core.world/periods":
      return asParameter(editor, "period", "periods");
    case "core.world/flag":
      return asParameter(editor, "flag", "flag");
    case "core.world/variable":
      return <VariableField {...editor} />;
    case "core.world/variable-value":
      return <VariableValueField {...editor} />;
    case "core.world/location":
      return <LocationField {...editor} />;
    default:
      return <span className="text-ui text-text-secondary">{t("fields.notEditable")}</span>;
  }
}
