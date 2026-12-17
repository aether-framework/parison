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
 * The module data section: what other modules keep on a character. Each aspect shows its module's own section when it
 * has one, otherwise a form built from the module's field schema. Data of a module that is switched off or not
 * installed is shown as kept and offers nothing to change, so it is stored back exactly as it was.
 *
 * @packageDocumentation
 */

import { ContributionOutlet, useDescribedContributions, useDraftPlaces, useFieldSchema, useLanguage, useLeftPlaces, useProblems, useSlot } from "@parison/module-sdk";
import type { DocumentHandle, FieldChange, ListedProblem, ResolvedContribution } from "@parison/module-sdk";
import { Button, FieldForm, Select } from "@parison/ui";
import { CircleArrowUp, History, PowerOff } from "lucide-react";
import { useMemo, useState } from "react";
import type { ComponentType, ReactElement } from "react";

import { useFocusLater } from "../../service/focus.ts";
import type { CharacterJson, JsonValue, StoredAspect } from "../inherit/model/inheritance.ts";
import { parentOf } from "../inherit/model/inheritance.ts";
import { ChangedMeanwhile } from "../inherit/ui/CommitInput.tsx";
import { useGuardedChange } from "../inherit/ui/guarded.ts";
import type { GuardedChange } from "../inherit/ui/guarded.ts";
import { InheritedMark } from "../inherit/ui/Inherited.tsx";
import { sectionMessages } from "../inherit/ui/messages.ts";
import { archetypeName } from "../inherit/ui/section.ts";
import type { SectionProps } from "../inherit/ui/section.ts";

import { addableAspects, addAspect, aspectProblems, aspectRows, aspectTitle, changeAspectField, customizeAspect, dropAspect, readDescription, replaceAspectData, restoreAspect, setAspectData, speaksStored, versionOf, whileOn } from "./model/aspects.ts";
import type { AspectDescription, AspectRow } from "./model/aspects.ts";
import { ASPECT_SECTIONS_SLOT } from "./slots.ts";
import type { AspectSectionContribution, AspectSectionProps } from "./slots.ts";

/** The extension point modules describe their aspects on. */
const ASPECTS_POINT = "core.npc/aspects@1";

/** What the place of text waiting in a module's section starts with, before the aspect's payload type. */
const ASPECT_DRAFT = "aspect:";

/** The own aspects of a document as they were last, by payload type, also those that are gone. */
export type LastAspects = ReadonlyMap<string, StoredAspect>;

/**
 * Remembers the own aspects of the open document, so that one somebody else removes can come back as it was. Call it
 * where the document is open, since an aspect can go while another section is shown.
 *
 * @param content - the document
 * @returns the aspects
 */
export function useLastAspects(content: CharacterJson): LastAspects {
  const own = content.aspects;
  const [last, setLast] = useState<{ readonly own: CharacterJson["aspects"]; readonly byType: LastAspects }>(() => ({ own, byType: new Map((own ?? []).map((aspect) => [aspect.$payload, aspect])) }));
  if (last.own === own) return last.byType;
  const byType = new Map([...last.byType, ...(own ?? []).map((aspect) => [aspect.$payload, aspect] as const)]);
  setLast({ own, byType });
  return byType;
}

/** The properties of {@link Aspects}. */
export interface AspectsProps extends SectionProps {
  /** The document's aspects as they were last, from {@link useLastAspects}. */
  readonly last: LastAspects;
}

/**
 * Shows and edits the module data of a character or archetype.
 *
 * @param props - the section's document, archetypes and access
 * @returns the section
 */
export function Aspects(props: AspectsProps): ReactElement {
  const { id, handle, resolution, archetypes, readOnly, last } = props;
  const t = sectionMessages.useT();
  const language = useLanguage();
  const guarded = useGuardedChange();
  const contributions = useDescribedContributions(ASPECTS_POINT);
  const panels = useSlot(ASPECT_SECTIONS_SLOT);
  const listing = useProblems(id);
  const described = useMemo(
    () => (contributions.status === "ready" ? contributions.items.map((item) => readDescription(item.data)).filter((entry): entry is AspectDescription => entry !== null) : []),
    [contributions],
  );
  const content = handle.content;
  const rows = useMemo(() => aspectRows(id, content, resolution, archetypes.lookup, described), [id, content, resolution, archetypes.lookup, described]);
  // What waits in a module's section goes only when the person gives the aspect up themselves. After someone else did,
  // it waits in the section of the archetype's aspect, or is asked about here while there is no such section.
  const left = useLeftPlaces(ASPECT_DRAFT);
  const waiting = contributions.status === "loading" ? [] : left.filter((type) => rows.every((row) => row.type !== type || (!row.own && (row.description === null || !speaksStored(row.aspect, row.description)))));
  const [dropped, setDropped] = useState<Readonly<Record<string, number>>>({});
  const letGo = (type: string): void => setDropped((now) => ({ ...now, [type]: (now[type] ?? 0) + 1 }));
  const focusLater = useFocusLater();
  const addable = addableAspects(rows, described);
  const titleOf = (description: AspectDescription | null): string => (description === null ? t("aspects.offTitle") : (aspectTitle(description, language) ?? t("aspects.offTitle")));
  const on = new Set(described.map((description) => description.type));
  const isOn = (type: string): boolean => on.has(type);
  const parent = parentOf(content);
  const parentName = parent === undefined ? t("inherit.archetype") : archetypeName(archetypes, parent, t("inherit.archetype"));
  const change = (row: AspectRow, edit: (current: CharacterJson) => CharacterJson, label: string): Promise<boolean> =>
    guarded(handle, whileOn(isOn, row.type, edit), { label, describe: () => t("aspects.what", { name: titleOf(row.description) }) });
  const keepOf = (type: string): (() => void) | null => {
    const aspect = last.get(type);
    if (readOnly || aspect === undefined || !isOn(type)) return null;
    return () =>
      void guarded(handle, whileOn(isOn, type, (current) => restoreAspect(current, aspect)), { label: t("aspects.add"), describe: () => "" }).then((done) => {
        if (done) focusLater("aspects-title");
      });
  };
  return (
    <section aria-labelledby="aspects-title" className="flex max-w-2xl flex-col gap-6">
      <header className="flex flex-col gap-1">
        <h2 id="aspects-title" tabIndex={-1} className="outline-none text-heading text-foreground">
          {t("aspects.title")}
        </h2>
        <p className="text-ui text-text-secondary">{t("aspects.intro")}</p>
      </header>
      {contributions.status === "loading" ? <p className="text-ui text-text-secondary">{t("aspects.loading")}</p> : null}
      {rows.length === 0 && contributions.status !== "loading" ? <p className="text-ui text-text-secondary">{described.length === 0 ? t("aspects.emptyNone") : t("aspects.empty")}</p> : null}
      {rows.map((row) => (
        <AspectBlock
          key={row.type}
          row={row}
          title={titleOf(row.description)}
          character={{ id, name: props.name, archetype: props.archetype }}
          handle={handle}
          guarded={guarded}
          panel={panels.find((panel) => panel.value.payload === row.type)}
          problems={aspectProblems(listing.problems, id, row.type)}
          fromName={row.from === undefined ? null : archetypeName(archetypes, row.from, t("inherit.archetype"))}
          parentName={parentName}
          readOnly={readOnly}
          onCustomize={() => void change(row, (current) => customizeAspect(current, resolution, row.type), t("inherit.customize"))}
          drops={dropped[row.type] ?? 0}
          onDrop={() =>
            void change(row, (current) => dropAspect(current, row.type), row.overrides ? t("inherit.reset", { name: parentName }) : t("aspects.remove")).then((done) => {
              if (done) letGo(row.type);
            })
          }
          onEdit={(edit, label) => change(row, edit, label)}
        />
      ))}
      {waiting.map((type) => (
        <RemovedAspect
          key={type}
          type={type}
          title={titleOf(described.find((description) => description.type === type) ?? null)}
          onKeep={keepOf(type)}
          onDiscard={() => {
            letGo(type);
            focusLater("aspects-title");
          }}
        />
      ))}
      {Object.entries(dropped).map(([type, count]) => (
        <LetGo key={`${type} ${count}`} type={type} others={left} />
      ))}
      {readOnly || addable.length === 0 ? null : (
        <div className="flex flex-wrap items-center gap-3">
          <span className="text-ui text-text-secondary" id="aspects-add">
            {t("aspects.add")}
          </span>
          <Select
            value=""
            placeholder={t("aspects.addPick")}
            aria-describedby="aspects-add"
            aria-label={t("aspects.addPick")}
            className="w-64"
            options={addable.map((description) => ({ value: description.type, label: aspectTitle(description, language) ?? t("aspects.offTitle") }))}
            onValueChange={(type) => {
              const description = addable.find((entry) => entry.type === type);
              if (description === undefined) return;
              void guarded(handle, whileOn(isOn, type, (current) => addAspect(current, description)), { label: t("aspects.add"), describe: () => "" });
            }}
          />
        </div>
      )}
    </section>
  );
}

/** The properties of {@link LetGo}. */
interface LetGoProps {
  /** The payload type the person gave up. */
  readonly type: string;
  /** Every payload type text waits for. */
  readonly others: readonly string[];
}

/**
 * Lets the text waiting for an aspect go, once: what is typed after it waits again.
 *
 * @param props - the aspect
 * @returns nothing to show
 */
function LetGo({ type, others }: LetGoProps): null {
  const [kept] = useState(() => others.filter((other) => other !== type && other.startsWith(type)).map((other) => other.slice(type.length)));
  useDraftPlaces(ASPECT_DRAFT + type, kept);
  return null;
}

/** The properties of {@link RemovedAspect}. */
interface RemovedAspectProps {
  /** The payload type. */
  readonly type: string;
  /** The aspect's title. */
  readonly title: string;
  /** Puts the aspect back as it was, or `null` while that cannot be done. */
  readonly onKeep: (() => void) | null;
  /** Drops what was typed. */
  readonly onDiscard: () => void;
}

/**
 * Says that someone else removed an aspect while the person typed into it. The text is back in its field once the
 * aspect is, which the person can bring about themselves, and goes when they say so.
 *
 * @param props - the aspect and the answer
 * @returns the question
 */
function RemovedAspect({ type, title, onKeep, onDiscard }: RemovedAspectProps): ReactElement {
  const t = sectionMessages.useT();
  const headingId = `${headingOf(type)}-removed`;
  return (
    <section aria-labelledby={headingId} className="flex flex-col gap-3 rounded-xl border border-border p-4" data-aspect="removed">
      <h3 id={headingId} className="text-ui font-medium text-foreground">
        {title}
      </h3>
      <ChangedMeanwhile id={`${headingId}-text`} onStore={onKeep} storeLabel={t("ties.keep")} onDiscard={onDiscard}>
        {t("inherit.emptiedMeanwhile")}
      </ChangedMeanwhile>
    </section>
  );
}

/**
 * Makes the id of an aspect's heading.
 *
 * @param type - the payload type
 * @returns the id
 */
function headingOf(type: string): string {
  return `aspect-${type.replace(/[^a-zA-Z0-9-]/g, "-")}`;
}

/** The properties of {@link AspectBlock}. */
interface AspectBlockProps {
  /** The aspect's row. */
  readonly row: AspectRow;
  /** Its title. */
  readonly title: string;
  /** The character, for a module's section. */
  readonly character: AspectSectionProps["character"];
  /** The open document. */
  readonly handle: DocumentHandle<CharacterJson>;
  /** The guarded change. */
  readonly guarded: GuardedChange;
  /** The module's own section for the aspect, if it adds one. */
  readonly panel: ResolvedContribution<AspectSectionContribution> | undefined;
  /** The problems the checks found at the character's aspects. */
  readonly problems: readonly ListedProblem[];
  /** The name of the archetype an inherited aspect comes from. */
  readonly fromName: string | null;
  /** The name of the archetype a reset brings the aspect back from. */
  readonly parentName: string;
  /** Whether the person may only look. */
  readonly readOnly: boolean;
  /** Copies the inherited aspect into the document. */
  readonly onCustomize: () => void;
  /** How often the person gave the own aspect up here; its section starts anew each time. */
  readonly drops: number;
  /** Removes the own aspect, or resets it to the inherited one. */
  readonly onDrop: () => void;
  /**
   * Changes the own aspect.
   *
   * @param edit - the edit of the document
   * @param label - the undo label
   * @returns whether it was applied
   */
  readonly onEdit: (edit: (current: CharacterJson) => CharacterJson, label: string) => Promise<boolean>;
}

/**
 * One aspect: its title, where it comes from, its section or form, and what can be done with it.
 *
 * @param props - the row and what it may do
 * @returns the block
 */
function AspectBlock(props: AspectBlockProps): ReactElement {
  const { row, title, readOnly } = props;
  const t = sectionMessages.useT();
  const headingId = headingOf(row.type);
  const off = row.description === null;
  // The version the module writes now; data stored in another one is kept, never shown to the section or the form.
  const version = versionOf(row.description ?? {});
  const fits = off || speaksStored(row.aspect, row.description ?? {});
  const canEdit = !readOnly && row.own && fits && row.actions.includes("edit");
  const sectionProps: AspectSectionProps = {
    character: props.character,
    aspect: { version: row.aspect.version, data: row.aspect.data },
    inherited: row.own ? null : { from: props.fromName ?? t("inherit.archetype") },
    canEdit,
    problems: props.problems,
    setData: (data, label) => props.onEdit((current) => setAspectData(current, row.type, version, data as JsonValue), label),
    changeData: (update, label) => props.onEdit((current) => replaceAspectData(current, row.type, version, (now) => update(now) as JsonValue), label),
  };
  return (
    <section aria-labelledby={headingId} className="flex flex-col gap-3 rounded-xl border border-border p-4" data-aspect={row.own ? "own" : "inherited"}>
      <header className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
        <h3 id={headingId} className={row.own ? "text-ui font-medium text-foreground" : "text-ui font-medium text-text-secondary"}>
          {title}
        </h3>
        {readOnly || row.actions.length === 0 ? null : (
          <div className="flex flex-wrap items-center gap-2">
            {row.actions.includes("customize") ? (
              <Button variant="secondary" size="sm" onClick={props.onCustomize} title={t("inherit.customizeHint", { name: props.fromName ?? t("inherit.archetype") })}>
                {t("inherit.customize")}
              </Button>
            ) : null}
            {row.actions.includes("reset") ? (
              <Button variant="ghost" size="sm" onClick={props.onDrop}>
                {t("inherit.reset", { name: props.parentName })}
              </Button>
            ) : null}
            {row.actions.includes("remove") ? (
              <Button variant="destructive-inline" size="sm" onClick={props.onDrop}>
                {t("aspects.remove")}
              </Button>
            ) : null}
          </div>
        )}
      </header>
      {off ? (
        <p className="text-caption flex items-start gap-1.5 text-text-secondary">
          <PowerOff aria-hidden className="mt-0.5 size-3.5 shrink-0" />
          <span>
            <span className="font-medium text-foreground">{t("aspects.off")}. </span>
            {t("aspects.offBody")}
          </span>
        </p>
      ) : !row.own && row.from !== undefined ? (
        <InheritedMark from={row.from} name={props.fromName ?? t("inherit.archetype")} />
      ) : null}
      {fits ? null : (
        <p className="text-caption flex items-start gap-1.5 text-text-secondary" data-aspect-version={row.aspect.version < version ? "older" : "newer"}>
          {row.aspect.version < version ? <History aria-hidden className="mt-0.5 size-3.5 shrink-0" /> : <CircleArrowUp aria-hidden className="mt-0.5 size-3.5 shrink-0" />}
          <span>
            <span className="font-medium text-foreground">{t("aspects.kept")}. </span>
            {row.aspect.version < version ? t("aspects.versionOlder") : t("aspects.versionNewer")}
          </span>
        </p>
      )}
      {off || !fits ? null : props.panel !== undefined ? (
        <ContributionOutlet
          key={props.drops}
          contribution={props.panel}
          load={props.panel.value.load as () => Promise<ComponentType<AspectSectionProps>>}
          props={sectionProps}
          fallback={<p className="text-caption text-text-secondary">{t("aspects.failed")}</p>}
        />
      ) : (
        <GenericForm row={row} title={title} canEdit={canEdit} onEdit={props.onEdit} />
      )}
    </section>
  );
}

/** The properties of {@link GenericForm}. */
interface GenericFormProps {
  /** The aspect's row; its description is set. */
  readonly row: AspectRow;
  /** The aspect's title. */
  readonly title: string;
  /** Whether the form may change the data. */
  readonly canEdit: boolean;
  /**
   * Changes the own aspect.
   *
   * @param edit - the edit of the document
   * @param label - the undo label
   * @returns whether it was applied
   */
  readonly onEdit: (edit: (current: CharacterJson) => CharacterJson, label: string) => Promise<boolean>;
}

/**
 * The form the editor builds from an aspect's field schema when its module adds no section of its own.
 *
 * @param props - the row, whether it may change, and how
 * @returns the form, or a note when the module describes no fields
 */
function GenericForm({ row, title, canEdit, onEdit }: GenericFormProps): ReactElement {
  const t = sectionMessages.useT();
  const view = useFieldSchema(row.description?.schema);
  const data = row.aspect.data;
  const values = typeof data === "object" && data !== null && !Array.isArray(data) ? (data as Readonly<Record<string, unknown>>) : {};
  if (view.schema === undefined || view.schema.fields.length === 0) {
    return <p className="text-caption text-text-secondary">{t("aspects.noForm")}</p>;
  }
  return (
    <FieldForm
      schema={view.schema}
      values={values}
      readOnly={!canEdit}
      aria-label={title}
      onChange={(change: FieldChange) => void onEdit((current) => changeAspectField(current, row.type, versionOf(row.description ?? {}), change), title)}
    />
  );
}
