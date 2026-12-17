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
 * The condition editor: the tests that must hold, phrased as questions, combined as "all" or "one of", each one able
 * to turn into "unless". It edits the stored condition and never drops what it cannot show.
 *
 * @packageDocumentation
 */

import { applyFieldChange, useConfirm, useKeptItems, useLanguage } from "@parison/module-sdk";
import type { KeptItem } from "@parison/module-sdk";
import { Button, DropdownMenu, FieldForm, IconButton, KeptEntryItem, Select } from "@parison/ui";
import { ArrowDown, ArrowUp, ListPlus, Plus, Trash2 } from "lucide-react";
import { Component, useMemo, useRef, useState } from "react";
import type { ReactElement, ReactNode, RefObject } from "react";

import type { ConditionJson, TermConditionJson, WorldSettingsJson } from "../api.ts";
import { messages } from "../messages.ts";
import {
  conditionAt,
  insertAt,
  isCondition,
  isGroup,
  isTerm,
  moveAt,
  partsOf,
  placeAt,
  removeAt,
  rootGroup,
  setGroupKind,
  toggleNot,
  updateAt,
  type ConditionPath,
  type GroupJson,
} from "../model/condition.ts";
import { carryKeys, keyOf, matchKeys } from "./keys.ts";
import { SubjectPicker, TERM_EDITORS, termTitle } from "./TermEditors.tsx";
import { builtInKind, localized, newContributedTerm, newTerm, type BuiltInKind, type ContributedTerm } from "./terms.ts";

/** The properties of {@link ConditionEditor}. */
export interface ConditionEditorProps {
  /** The stored condition; `undefined` or `null` for none, which holds always. */
  readonly value: unknown;
  /** Stores the changed condition. */
  readonly onChange: (value: ConditionJson) => void;
  /** Whether the editor only shows. */
  readonly readOnly: boolean;
  /** The world settings. */
  readonly settings: WorldSettingsJson;
  /** The world document's id, or `null` when the project has none. */
  readonly worldId: string | null;
  /** The tests other modules describe. */
  readonly terms: readonly ContributedTerm[];
  /** The subjects place tests may ask about. */
  readonly subjects: readonly ("this" | "here" | "player")[];
  /** The id of the editor's group, for a label outside. */
  readonly id?: string;
  /** The ids of elements that describe the editor. */
  readonly describedBy?: string;
  /** The question the condition answers, as the heading; the field's own question without it. */
  readonly question?: string | undefined;
  /** Where a test that waits for an answer stays with the document while the editor is not on the page. */
  readonly place?: string | undefined;
}

/** What every part of the editor shares. */
interface EditorContext {
  /** The editor's properties. */
  readonly props: ConditionEditorProps;
  /** The root group as edited. */
  readonly root: GroupJson;
  /** Applies an edit and carries the row keys along the edited place; tells whether it changed anything. */
  readonly edit: (apply: (root: ConditionJson) => ConditionJson, place: ConditionPath) => boolean;
}

/** The kinds of the world's own tests, in the order the picker offers them. */
const PICKER_ORDER: readonly BuiltInKind[] = ["weekday", "time", "period", "periodDay", "flag", "variable", "at"];

/**
 * Offers the tests to add, each named by its question; Esc closes the list and changes nothing.
 *
 * @param props - the editor, the group to add to and where its button is noted
 * @returns the picker
 */
function AddTest(props: { readonly context: EditorContext; readonly path: ConditionPath; readonly button: RefObject<HTMLButtonElement | null> }): ReactElement {
  const { context, path, button } = props;
  const t = messages.useT();
  const language = useLanguage();
  const { settings, worldId, subjects, terms } = context.props;
  const kinds = PICKER_ORDER.filter((kind) => (kind === "period" || kind === "periodDay" ? settings.calendar.periods.length > 0 : kind !== "at" || subjects.length > 0));
  const canNest = insertAt(context.root, path, { any: [] }) !== context.root;
  const add = (term: ConditionJson): unknown => context.edit((root) => insertAt(root, path, term), path);
  return (
    <div className="flex flex-wrap items-center gap-2">
      <DropdownMenu.Root>
        <DropdownMenu.Trigger asChild>
          <Button ref={button} type="button" variant="secondary" size="sm" className="gap-1.5">
            <Plus aria-hidden className="size-4" />
            {t("condition.add")}
          </Button>
        </DropdownMenu.Trigger>
        <DropdownMenu.Content side="bottom" align="start" className="min-w-56">
          {kinds.map((kind) => (
            <DropdownMenu.Item key={kind} onSelect={() => add(newTerm(kind, settings, worldId, subjects[0] ?? "here"))}>
              {termTitle(kind, settings, t)}
            </DropdownMenu.Item>
          ))}
          {terms.length === 0 ? null : <DropdownMenu.Separator />}
          {terms.map((term) => (
            <DropdownMenu.Item key={term.id} onSelect={() => add(newContributedTerm(term, subjects[0] ?? "here"))}>
              {localized(term.title, language)}
            </DropdownMenu.Item>
          ))}
        </DropdownMenu.Content>
      </DropdownMenu.Root>
      <Button type="button" variant="tertiary" size="sm" className="gap-1.5" disabled={!canNest} title={canNest ? undefined : t("condition.tooDeep")} onClick={() => add({ any: [] })}>
        <ListPlus aria-hidden className="size-4" />
        {t("condition.addAlternatives")}
      </Button>
    </div>
  );
}

/**
 * Edits a test of another module with the fields it describes, or keeps a test nobody describes as it is.
 *
 * @param props - the test, its place and the editor
 * @returns the editor
 */
function OtherTerm(props: { readonly context: EditorContext; readonly term: TermConditionJson; readonly path: ConditionPath }): ReactElement {
  const t = messages.useT();
  const { readOnly, subjects, terms } = props.context.props;
  const described = terms.find((each) => each.id === props.term.term);
  if (described === undefined) {
    return <p className="text-ui text-text-secondary">{t("condition.kept")}</p>;
  }
  if (described.parameters === null) {
    return <p className="text-ui text-text-secondary">{t("condition.undescribed")}</p>;
  }
  const schema = described.parameters;
  const store = (next: TermConditionJson): unknown => props.context.edit((root) => updateAt(root, props.path, () => next), props.path);
  return (
    <div className="flex flex-col gap-2">
      <SubjectPicker subject={props.term.subject} subjects={subjects} readOnly={readOnly} onChange={(subject) => store({ ...props.term, subject })} />
      <FieldForm
        schema={schema}
        values={props.term.params ?? {}}
        readOnly={readOnly}
        onChange={(change) => store({ ...props.term, params: applyFieldChange(props.term.params ?? {}, change) })}
      />
    </div>
  );
}

/** The properties of {@link TermBoundary}. */
interface TermBoundaryProps {
  /** What the row shows instead of a term editor that fails. */
  readonly fallback: ReactNode;
  /** The stored term as text; once it changes, a failed editor is tried again. */
  readonly value: string;
  /** The term editor. */
  readonly children: ReactNode;
}

/**
 * Keeps a term editor that fails on a stored value it does not expect inside its row: the row shows that the test is
 * kept and stays removable, and the rest of the condition stays editable.
 */
class TermBoundary extends Component<TermBoundaryProps, { readonly failed: string | null }> {
  /** Starts without a failure. */
  override state: { readonly failed: string | null } = { failed: null };

  /**
   * Notes that the editor failed.
   *
   * @returns the failed state, without the value yet
   */
  static getDerivedStateFromError(): { readonly failed: string } {
    return { failed: "" };
  }

  /**
   * Notes the value the editor failed on, so another value tries it again.
   *
   * @param props - the properties
   * @param state - the state
   * @returns the state with the failed value
   */
  static getDerivedStateFromProps(props: TermBoundaryProps, state: { readonly failed: string | null }): { readonly failed: string | null } {
    return state.failed === "" ? { failed: props.value } : state.failed !== null && state.failed !== props.value ? { failed: null } : state;
  }

  /**
   * Shows the editor, or the fallback once it failed.
   *
   * @returns the content
   */
  override render(): ReactNode {
    return this.state.failed === null ? this.props.children : this.props.fallback;
  }
}

/**
 * Returns the editor a part that someone else deleted is shown in: the condition as it would be with the part, in which
 * only the part can change. What changes goes into the part that waits, and the condition itself stays as it is.
 *
 * @param context - the editor
 * @param path - the place of the part's group
 * @param row - the part
 * @param index - where it is shown
 * @param over - whether the group has a part with its key again
 * @returns the editor for the part
 */
function editorOfKept(context: EditorContext, path: ConditionPath, row: KeptItem<ConditionJson>, index: number, over: boolean): EditorContext {
  let root = placeAt(context.root, path, row.entry, index, over) as GroupJson;
  return {
    props: context.props,
    root,
    edit: (apply, place) => {
      const after = apply(root);
      const part = conditionAt(after, [...path, index]);
      if (after === root || part === null || row.change === null) {
        return false;
      }
      carryKeys(root, after, place);
      root = after as GroupJson;
      row.change(part);
      return true;
    },
  };
}

/** The properties of {@link Row}. */
interface RowProps {
  /** The editor. */
  readonly context: EditorContext;
  /** The part's group. */
  readonly group: GroupJson;
  /** The group's place. */
  readonly path: ConditionPath;
  /** The part's index in the group. */
  readonly index: number;
  /** The part as shown, with the question about it if someone else deleted it. */
  readonly row: KeptItem<ConditionJson>;
  /** Whether the part is one of the condition; one that someone else deleted cannot be moved or removed. */
  readonly there: boolean;
  /** Gives the keyboard a place once the person left the part deleted. */
  readonly onGone: () => void;
}

/**
 * Shows one part of a group: a test or a nested group, with its "when / unless" choice and its moves.
 *
 * @param props - the group, the part's index and the editor
 * @returns the row
 */
function Row(props: RowProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const { readOnly, settings, worldId, subjects, terms } = props.context.props;
  const parts = partsOf(props.group);
  const part = parts[props.index] as ConditionJson;
  const negated = "not" in part;
  const inner = negated ? part.not : part;
  const rowPath = [...props.path, props.index];
  const innerPath = negated ? [...rowPath, "not" as const] : rowPath;
  const edit = props.context.edit;
  const kind = isTerm(inner) ? builtInKind(inner.term) : null;
  const title = isGroup(inner)
    ? t("all" in inner ? "condition.everything" : "condition.alternatives")
    : isTerm(inner)
      ? kind !== null
        ? termTitle(kind, settings, t)
        : localized(terms.find((each) => each.id === inner.term)?.title ?? { text: inner.term, translations: {} }, language)
      : t("condition.unreadable");
  const Editor = kind === null ? null : TERM_EDITORS[kind];
  return (
    <KeptEntryItem row={props.row} canEdit={!readOnly} onGone={props.onGone} className="py-3 first:pt-0 last:pb-0" fieldsClassName="flex flex-col gap-2">
      <div className="flex flex-wrap items-center gap-2">
        <Select
          aria-label={t("condition.polarity")}
          value={negated ? "unless" : "when"}
          disabled={readOnly || "not" in inner}
          options={[
            { value: "when", label: t("condition.when") },
            { value: "unless", label: t("condition.unless") },
          ]}
          onValueChange={(value) => (value === "unless") !== negated && edit((root) => toggleNot(root, rowPath), rowPath)}
          className="w-32"
        />
        <span className="min-w-0 flex-1 text-ui font-medium text-foreground">{title}</span>
        {readOnly || !props.there ? null : (
          <span className="flex items-center gap-0.5">
            <IconButton label={t("condition.moveUp")} icon={<ArrowUp />} disabled={props.index === 0} onClick={() => edit((root) => moveAt(root, rowPath, -1), props.path)} />
            <IconButton label={t("condition.moveDown")} icon={<ArrowDown />} disabled={props.index === parts.length - 1} onClick={() => edit((root) => moveAt(root, rowPath, 1), props.path)} />
            <IconButton
              label={t(isGroup(inner) ? "condition.removeGroup" : "condition.remove")}
              icon={<Trash2 />}
              onClick={() => edit((root) => removeAt(root, rowPath), props.path)}
            />
          </span>
        )}
      </div>
      {isGroup(inner) ? (
        <div className="flex flex-col gap-3 rounded-xl bg-muted/50 p-3">
          <Select
            aria-label={t("condition.mode")}
            value={"all" in inner ? "all" : "any"}
            disabled={readOnly}
            options={[
              { value: "any", label: t("condition.any") },
              { value: "all", label: t("condition.all") },
            ]}
            onValueChange={(value) => edit((root) => setGroupKind(root, innerPath, value === "all" ? "all" : "any"), innerPath)}
            className="w-48"
          />
          <Group context={props.context} group={inner} path={innerPath} />
        </div>
      ) : isTerm(inner) ? (
        <TermBoundary value={JSON.stringify(inner)} fallback={<p className="text-ui text-text-secondary">{t("condition.broken")}</p>}>
          {Editor !== null ? (
            <Editor
          term={inner}
          settings={settings}
          worldId={worldId}
          readOnly={readOnly}
          subjects={subjects}
              onChange={(next) => edit((root) => updateAt(root, innerPath, () => next), innerPath)}
            />
          ) : (
            <OtherTerm context={props.context} term={inner} path={innerPath} />
          )}
        </TermBoundary>
      ) : (
        <p className="text-ui text-text-secondary">{t("condition.kept")}</p>
      )}
    </KeptEntryItem>
  );
}

/**
 * Shows the parts of a group and the picker that adds to it.
 *
 * @param props - the group, its place and the editor
 * @returns the group
 */
function Group(props: { readonly context: EditorContext; readonly group: GroupJson; readonly path: ConditionPath }): ReactElement {
  const { context, path } = props;
  const parts = partsOf(props.group);
  const adding = useRef<HTMLButtonElement>(null);
  const rows = useKeptItems(parts, {
    keyOf,
    place: path.length === 0 ? context.props.place : undefined,
    restore: (part, at) => {
      const old = parts[at];
      return context.edit((root) => placeAt(root, path, part, at, old !== undefined && keyOf(old) === keyOf(part)), path);
    },
  });
  return (
    <div className="flex flex-col gap-3">
      {rows.length === 0 ? null : (
        <ol className="flex flex-col divide-y divide-border">
          {rows.map((row, shown) => {
            const at = parts.findIndex((part) => keyOf(part) === row.key);
            const there = at >= 0 && row.change === null;
            const index = at >= 0 ? at : Math.min(shown, parts.length);
            const inside = there ? context : editorOfKept(context, path, row, index, at >= 0);
            const group = there ? props.group : conditionAt(inside.root, path);
            return group === null || !isGroup(group) ? null : (
              <Row key={row.key} context={inside} group={group} path={path} index={index} row={row} there={there} onGone={() => adding.current?.focus()} />
            );
          })}
        </ol>
      )}
      {context.props.readOnly ? null : <AddTest context={context} path={path} button={adding} />}
    </div>
  );
}

/** The condition an editor shows, up to the last edit, whose rows stay the same whoever changes it. */
interface ShownCondition {
  /** Takes the condition the embedder hands over. */
  readonly show: (root: GroupJson) => void;
  /** Applies an edit, stores the result and tells whether it changed anything. */
  readonly edit: (apply: (root: ConditionJson) => ConditionJson, place: ConditionPath, store: (value: ConditionJson) => void) => boolean;
}

/**
 * Creates what one editor shows.
 *
 * @returns the condition, empty until the first one is shown
 */
function createShownCondition(): ShownCondition {
  let root: ConditionJson | null = null;
  const removed: ConditionJson[] = [];
  return {
    show: (next) => {
      if (root !== null && root !== next) {
        matchKeys(root, next, removed);
      }
      root = next;
    },
    edit: (apply, place, store) => {
      const before = root;
      const after = before === null ? null : apply(before);
      if (before === null || after === null || after === before) {
        return false;
      }
      carryKeys(before, after, place);
      root = after;
      store(after);
      return true;
    },
  };
}

/**
 * Edits a condition.
 *
 * @remarks
 * Every row keeps what was typed into it while other rows are added, moved or removed, also by someone else. A test
 * someone else deletes while the person types in it stays with the question whether to keep it. A stored value this
 * editor does not know is shown as kept and stays stored until the author confirms "Start over". Tests of modules that are not
 * here stay as they are. Edits that would nest deeper than storage allows are not offered.
 *
 * @param props - the condition, where to store it and the world
 * @returns the editor
 */
export function ConditionEditor(props: ConditionEditorProps): ReactElement {
  const t = messages.useT();
  const confirm = useConfirm();
  const [shown] = useState(createShownCondition);
  const value = props.value === null ? undefined : props.value;
  const readable = value === undefined || isCondition(value);
  const root = useMemo(() => rootGroup(readable ? (value as ConditionJson | undefined) : undefined), [readable, value]);
  shown.show(root);
  const context: EditorContext = { props, root, edit: (apply, place) => !props.readOnly && shown.edit(apply, place, props.onChange) };
  const parts = partsOf(root);
  return (
    <fieldset id={props.id} aria-describedby={props.describedBy} className="flex min-w-0 flex-col gap-3">
      <legend className="mb-2 text-heading text-foreground">{props.question ?? t("condition.question")}</legend>
      {!readable ? (
        <div className="flex flex-col items-start gap-2">
          <p className="text-ui text-text-secondary">{t("condition.unreadable")}</p>
          {props.readOnly ? null : (
            <Button
              type="button"
              variant="destructive-inline"
              size="sm"
              onClick={() =>
                void confirm({ title: t("condition.startOverTitle"), description: t("condition.startOverBody"), confirmLabel: t("condition.startOver"), destructive: true }).then(
                  (yes) => yes && props.onChange({ all: [] }),
                )
              }
            >
              {t("condition.startOver")}
            </Button>
          )}
        </div>
      ) : (
        <>
          {parts.length === 0 ? (
            <p className="text-ui text-text-secondary">
              <span className="font-medium text-foreground">{t("condition.always")}</span> · {t("condition.alwaysHint")}
            </p>
          ) : parts.length > 1 ? (
            <Select
              aria-label={t("condition.mode")}
              value={"all" in root ? "all" : "any"}
              disabled={props.readOnly}
              options={[
                { value: "all", label: t("condition.all") },
                { value: "any", label: t("condition.any") },
              ]}
              onValueChange={(kind) => context.edit((current) => setGroupKind(current, [], kind === "any" ? "any" : "all"), [])}
              className="w-48"
            />
          ) : null}
          {props.readOnly ? <p className="text-caption text-text-secondary">{t("condition.readOnly")}</p> : null}
          <Group context={context} group={root} path={[]} />
        </>
      )}
    </fieldset>
  );
}
