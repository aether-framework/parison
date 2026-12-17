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
 * The relations section: who a character knows, read from both sides. A relation is stored once, on the character
 * that states it; the other character shows it with the inverse kind and can change it, which changes the one stored
 * relation. A relation a character inherits whole from an archetype is shown, and changed only after "Customize".
 *
 * @packageDocumentation
 */

import { openDocument, stableId, useConfirm, useDraftPlaces, useKeptEntries, useModuleDocuments } from "@parison/module-sdk";
import { Button, Combobox, IconButton, KeptEntryItem, Select } from "@parison/ui";
import { X } from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import { CHARACTER_DOCUMENT } from "../../service/documents.ts";
import { stringRef, useStoredTexts } from "../../service/texts.ts";
import type { StringRefJson } from "../../service/texts.ts";
import { customize, reset, resolve } from "../inherit/model/inheritance.ts";
import { CommitInput } from "../inherit/ui/CommitInput.tsx";
import { changeNow, useGuardedChange } from "../inherit/ui/guarded.ts";
import type { GuardedOptions } from "../inherit/ui/guarded.ts";
import { InheritedMark, SlotLine } from "../inherit/ui/Inherited.tsx";
import { sectionMessages } from "../inherit/ui/messages.ts";
import { slotState } from "../inherit/ui/model/slots.ts";
import { archetypeName } from "../inherit/ui/section.ts";
import type { SectionProps } from "../inherit/ui/section.ts";

import { addRelation, editTie, existingTie, holderOf, inverseKind, ownRelations, removeTie, ties } from "./model/ties.ts";
import type { Holder, RelationJson, Tie, Write } from "./model/ties.ts";
import { seenWhole } from "./model/tieWrites.ts";
import type { TieField } from "./model/tieWrites.ts";
import { useTieWriteList, useTieWrites } from "./TieWriters.tsx";

/** What the places of the relations' notes start with. */
const NOTE = "relationNote:";

/**
 * Shows and edits the relations of a character or archetype.
 *
 * @param props - the section's document, archetypes, cast and access
 * @returns the section
 */
export function Relations(props: SectionProps): ReactElement {
  const { id, name, handle, resolution, archetypes, cast } = props;
  const t = sectionMessages.useT();
  const guarded = useGuardedChange();
  const characters = useModuleDocuments(CHARACTER_DOCUMENT);
  const confirm = useConfirm();
  const writes = useTieWrites();
  const onTheirWay = useTieWriteList(writes);
  const [problem, setProblem] = useState<string | null>(null);
  const off = cast.relations === false;
  const readOnly = props.readOnly || off;
  const types = useMemo(() => cast.relationTypes ?? [], [cast.relationTypes]);
  const content = handle.content;
  const nameRefs = useMemo(() => {
    const refs = new Map<string, StringRefJson>();
    for (const document of characters.documents) {
      const ref = stringRef(document.content.values?.name);
      if (ref !== null) refs.set(document.id, ref);
    }
    return refs;
  }, [characters.documents]);
  const texts = useStoredTexts(nameRefs);
  const names = useMemo(() => new Map(characters.documents.map((document) => [document.id, texts.get(document.id) || document.name])), [characters.documents, texts]);
  const nameOf = (other: string): string => (other === id ? name : names.get(other) || t("relations.unnamed"));
  const holders = useMemo<readonly Holder[]>(() => {
    const others = props.archetype ? [] : characters.documents.filter((document) => document.id !== id).map((document) => holderOf(document.id, resolve(document.id, writes.overlay(document.id, document.content, onTheirWay), archetypes.lookup)));
    return [holderOf(id, resolution), ...others];
  }, [props.archetype, characters.documents, id, resolution, archetypes.lookup, writes, onTheirWay]);
  const stored = useMemo(() => ties(id, holders, types), [id, holders, types]);
  // The relations this document states, with one someone else removed while its note was typed still among them.
  const rows = useKeptEntries(handle, { path: ["values", "relations"], read: (current) => ownRelations(current) ?? [] });
  const rowOf = new Map(rows.map((row) => [row.entry.id, row]));
  const stated = rows.map(({ entry, removed }): Tie => (removed === null ? stored.find((tie) => tie.relation === entry.id) : undefined) ?? { other: entry.other.character.document, kind: entry.kind, relation: entry.id, holder: id, stated: true, note: entry.note, inheritedFrom: undefined });
  const shown = [...stated, ...stored.filter((tie) => !rowOf.has(tie.relation))];
  const heading = useRef<HTMLHeadingElement>(null);
  const state = slotState(id, content, resolution, archetypes.lookup, "relations");
  const archetypeOf = (archetype: string): string => archetypeName(archetypes, archetype, t("inherit.archetype"));
  const describe = (place: string): string => {
    const relation = place.split("/")[2];
    const tie = shown.find((candidate) => candidate.relation === relation);
    return tie === undefined ? t("relations.list") : t("relations.what", { other: nameOf(tie.other) });
  };
  const apply = (write: Write | null, label: string, options?: Partial<GuardedOptions>): void => {
    if (write === null) return;
    void guarded(handle, write.apply, { label, describe, ...options });
  };
  // A relation another character stores changes in that character's document, which has to be opened first: the change
  // goes to the store above the sections, which keeps it until that document saved it.
  const send = (tie: Tie, field: TieField, value: string, label: string, seen?: string): void => {
    const holder = characters.documents.find((document) => document.id === tie.holder);
    const listed = holder === undefined ? undefined : ownRelations(holder.content)?.find((relation) => relation.id === tie.relation);
    const kind = listed?.kind ?? inverseKind(tie.kind, types);
    const note = listed?.note ?? tie.note;
    const whole = { id: tie.relation, other: { character: { document: id } }, ...listed, kind, note };
    writes.add({ holder: tie.holder, relation: tie.relation, whole, field, value, base: field === "remove" ? seenWhole(kind, note) : field === "kind" ? kind : (seen ?? note), label });
  };
  // The relation the document states now with the same character and kind as one that was removed: the same relation.
  const twinOf = (tie: Tie): RelationJson | undefined => ownRelations(handle.content)?.find((relation) => relation.id !== tie.relation && relation.other.character.document === tie.other && relation.kind === (tie.stated ? tie.kind : inverseKind(tie.kind, types)));
  // Puts a text into a relation the document has: as it is when that one has none of its own, otherwise as a conflict.
  const moveNote = (relation: RelationJson, note: string): boolean => {
    if (relation.note === note) return true;
    const place = ["values", "relations", { id: relation.id, key: "id" }, "note"] as const;
    if (relation.note !== "") return handle.hold([...place], note);
    const write = editTie({ other: relation.other.character.document, kind: relation.kind, relation: relation.id, holder: id, stated: true, note: relation.note, inheritedFrom: undefined }, { note }, types);
    return write !== null && changeNow(handle, (current) => (ownRelations(current) === undefined ? null : write.apply(current)), t("relations.noteLabel", { other: nameOf(relation.other.character.document) }));
  };
  const changeNote = (tie: Tie, note: string, seen: string): boolean => {
    const row = tie.holder === id ? rowOf.get(tie.relation) : undefined;
    const edit = editTie(tie, { note }, types);
    // Someone else removed the relation: the text goes into what the person is asked about.
    if (row !== undefined && row.removed !== null) {
      // A conflict at the whole list (a reset) keeps every relation typed in, so it is not let go for one of them.
      const twin = handle.conflicts.some((conflict) => conflict.path.length <= 2) ? undefined : twinOf(tie);
      // The same relation is stated again: the text goes to that one, and the removed one is let go, so that keeping
      // never brings a second relation of the same kind with the same character.
      if (twin !== undefined) return moveNote(twin, note) && (row.removed.letGo(), true);
      return edit !== null && row.change(edit.apply) !== "readOnly";
    }
    const label = t("relations.noteLabel", { other: nameOf(tie.other) });
    if (tie.inheritedFrom !== undefined) return false;
    if (tie.holder !== id) {
      send(tie, "note", note, label, seen);
      return true;
    }
    const stored = ownRelations(handle.content)?.find((relation) => relation.id === tie.relation)?.note;
    // Someone else stored another note while the person typed: both wait for a decision, neither is written over.
    if (stored !== undefined && stored !== seen && stored !== note && handle.hold(["values", "relations", { id: tie.relation, key: "id" }, "note"], note)) return true;
    return edit !== null && changeNow(handle, (current) => (ownRelations(current) === undefined ? null : edit.apply(current)), label);
  };
  const remove = async (tie: Tie): Promise<void> => {
    const label = t("relations.remove", { other: nameOf(tie.other) });
    if (tie.holder === id) {
      apply(removeTie(tie), label);
      return;
    }
    if (tie.inheritedFrom !== undefined) return;
    const agreed = await confirm({
      title: t("inherit.confirmTitle"),
      description: t("inherit.confirmBody", { what: t("relations.what", { other: nameOf(tie.other) }) }),
      consequence: t("inherit.confirmConsequence"),
      confirmLabel: t("inherit.confirmLabel"),
      destructive: true,
    });
    if (agreed) send(tie, "remove", "", label);
  };
  useEffect(() => () => writes.prepare(null), [writes]);
  useDraftPlaces(NOTE, readOnly || archetypes.loading || characters.status === "loading" || characters.failed.length > 0 ? null : shown.map((tie) => tie.relation));
  const own = state.kind !== "inherited";
  return (
    <section aria-labelledby="relations-title" className="flex max-w-3xl flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h2 ref={heading} id="relations-title" tabIndex={-1} className="text-heading text-foreground outline-none">
          {t("relations.title")}
        </h2>
        <p className="text-ui text-text-secondary">{t("relations.intro", { name })}</p>
      </header>
      {off ? <p className="text-ui text-text-secondary">{t("relations.off")}</p> : null}
      <SlotLine
        state={state}
        nameOf={archetypeOf}
        readOnly={readOnly}
        onCustomize={() => void guarded(handle, (current) => customize(current, resolve(id, current, archetypes.lookup), "relations"), { label: t("inherit.customize"), describe })}
        onReset={() => void guarded(handle, (current) => reset(current, "relations"), { label: t("relations.title"), describe })}
      />
      {shown.length === 0 ? (
        <p className="text-ui text-text-secondary">{t("relations.empty", { name })}</p>
      ) : (
        <ul className="flex flex-col divide-y divide-border" aria-label={t("relations.title")}>
          {shown.map((tie) => {
            const row = tie.holder === id ? rowOf.get(tie.relation) : undefined;
            const removed = row?.removed ?? null;
            const fields = (
              <TieRow
                tie={tie}
                name={name}
                otherName={nameOf(tie.other)}
                holderName={nameOf(tie.holder)}
                fromName={tie.inheritedFrom === undefined ? null : archetypeOf(tie.inheritedFrom)}
                types={types}
                readOnly={readOnly}
                onNear={() => writes.prepare(tie.holder === id || tie.inheritedFrom !== undefined ? null : tie.holder)}
                onKind={(kind) => {
                  if (existingTie(shown, tie.other, kind) !== undefined) {
                    setProblem(t("relations.exists", { other: nameOf(tie.other), name }));
                    return;
                  }
                  setProblem(null);
                  const label = t("relations.kind", { other: nameOf(tie.other), name });
                  const write = editTie(tie, { kind }, types);
                  if (removed !== null) {
                    if (write !== null) row?.change(write.apply);
                  } else if (tie.holder === id) apply(write, label);
                  else if (tie.inheritedFrom === undefined) send(tie, "kind", inverseKind(kind, types), label);
                }}
                onNote={(note, seen) => changeNote(tie, note, seen)}
                onRemove={() => {
                  if (removed === null) {
                    void remove(tie);
                    return;
                  }
                  removed.letGo();
                  heading.current?.focus();
                }}
              />
            );
            return row === undefined ? (
              <li key={tie.relation} className="py-3">
                {fields}
              </li>
            ) : (
              <KeptEntryItem key={tie.relation} row={row} canEdit={handle.canEdit} className="py-3" onGone={() => heading.current?.focus()}>
                {fields}
              </KeptEntryItem>
            );
          })}
        </ul>
      )}
      {problem === null ? null : (
        <p role="status" className="text-caption text-foreground">
          {problem}
        </p>
      )}
      {readOnly || !own ? null : types.length === 0 ? (
        <p className="text-caption text-text-secondary">{t("relations.noTypes")}</p>
      ) : (
        <AddRelation
          id={id}
          name={name}
          candidates={characters.documents.filter((document) => document.id !== id).map((document) => ({ value: document.id, label: document.name || t("relations.unnamed") }))}
          types={types}
          onAdd={(other, kind) => {
            if (existingTie(shown, other, kind) !== undefined) {
              setProblem(t("relations.exists", { other: nameOf(other), name }));
              return;
            }
            setProblem(null);
            apply(addRelation(id, { id: stableId(), other: { character: { document: other } }, kind, note: "" }, archetypes.lookup), t("relations.add"));
          }}
        />
      )}
    </section>
  );
}

/** The properties of {@link TieRow}. */
interface TieRowProps {
  /** The tie. */
  readonly tie: Tie;
  /** The viewer's name. */
  readonly name: string;
  /** The other character's name. */
  readonly otherName: string;
  /** The name of the character that stores the relation. */
  readonly holderName: string;
  /** The archetype the holder inherits the relation from, if it does. */
  readonly fromName: string | null;
  /** The cast's relation kinds. */
  readonly types: SectionProps["cast"]["relationTypes"] & object;
  /** Whether the row may only be looked at. */
  readonly readOnly: boolean;
  /**
   * Changes the kind.
   *
   * @param kind - what the other character is to the viewer
   */
  readonly onKind: (kind: string) => void;
  /**
   * Changes the note.
   *
   * @param note - the note
   * @param seen - the note as it was when the person began to type
   * @returns whether it was taken
   */
  readonly onNote: (note: string, seen: string) => boolean;
  /** Called when the person turns to the row, before they change anything. */
  readonly onNear: () => void;
  /** Removes the relation. */
  readonly onRemove: () => void;
}

/**
 * One relation: the other character, what they are to the viewer, the note and where it is stored.
 *
 * @param props - the tie and its steps
 * @returns the row
 */
function TieRow(props: TieRowProps): ReactElement {
  const { tie, types } = props;
  const t = sectionMessages.useT();
  const inherited = props.fromName !== null && tie.inheritedFrom !== undefined;
  const locked = props.readOnly || inherited;
  const known = types.some((type) => type.key === tie.kind);
  const options = [...types.map((type) => ({ value: type.key, label: type.name })), ...(known ? [] : [{ value: tie.kind, label: t("relations.unknownKind", { kind: tie.kind }) }])];
  const kindLabel = options.find((option) => option.value === tie.kind)?.label ?? tie.kind;
  return (
    <div className="flex flex-col gap-2" data-relation={inherited ? "inherited" : "own"} onFocus={props.onNear}>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
        <button
          type="button"
          className={`text-ui rounded-sm font-medium underline-offset-4 hover:underline focus-visible:outline-2 focus-visible:outline-ring ${inherited ? "text-text-secondary" : "text-foreground"}`}
          onClick={() => openDocument(tie.other)}
        >
          {props.otherName}
        </button>
        {locked ? (
          <span className={`text-ui ${inherited ? "text-text-secondary" : "text-foreground"}`}>{kindLabel}</span>
        ) : (
          <Select className="w-48" value={tie.kind} options={options} aria-label={t("relations.kind", { other: props.otherName, name: props.name })} onValueChange={props.onKind} />
        )}
        {locked ? null : <IconButton label={t("relations.remove", { other: props.otherName })} icon={<X aria-hidden className="size-4" />} variant="ghost" size="compact" onClick={props.onRemove} className="ml-auto" />}
      </div>
      {locked ? (
        tie.note === "" ? null : <p className={`text-ui ${inherited ? "text-text-secondary" : "text-foreground"}`}>{tie.note}</p>
      ) : (
        <CommitInput value={tie.note} label={t("relations.noteLabel", { other: props.otherName })} placeholder={t("relations.notePlaceholder")} className="w-full" settles="owner" onCommit={props.onNote} draftKey={NOTE + tie.relation} />
      )}
      <div className="flex flex-wrap gap-x-4 gap-y-1">
        {inherited && tie.inheritedFrom !== undefined ? <InheritedMark from={tie.inheritedFrom} name={props.fromName ?? ""} /> : null}
        {tie.stated ? null : <span className="text-caption text-text-secondary">{t("relations.storedOn", { holder: props.holderName })}</span>}
      </div>
    </div>
  );
}

/** The properties of {@link AddRelation}. */
interface AddRelationProps {
  /** The character's id. */
  readonly id: string;
  /** The character's name. */
  readonly name: string;
  /** The characters a relation may name. */
  readonly candidates: readonly { readonly value: string; readonly label: string }[];
  /** The cast's relation kinds. */
  readonly types: TieRowProps["types"];
  /**
   * Adds the relation.
   *
   * @param other - the other character
   * @param kind - what the other character is to this one
   */
  readonly onAdd: (other: string, kind: string) => void;
}

/**
 * The row that adds a relation: the other character, the kind, and the button.
 *
 * @param props - the candidates, kinds and the step
 * @returns the row
 */
function AddRelation({ candidates, types, onAdd }: AddRelationProps): ReactElement {
  const t = sectionMessages.useT();
  const [other, setOther] = useState<string | null>(null);
  const [kind, setKind] = useState(types[0]?.key ?? "");
  return (
    <div className="flex flex-wrap items-end gap-3">
      <Combobox className="w-56" value={other} options={candidates} placeholder={t("relations.addWhoPlaceholder")} aria-label={t("relations.addWho")} onValueChange={setOther} />
      <Select className="w-44" value={kind} options={types.map((type) => ({ value: type.key, label: type.name }))} aria-label={t("relations.addKind")} onValueChange={setKind} />
      <Button
        variant="secondary"
        disabled={other === null || kind === ""}
        onClick={() => {
          if (other === null) return;
          onAdd(other, kind);
          setOther(null);
        }}
      >
        {t("relations.add")}
      </Button>
    </div>
  );
}
