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
 * The editor of one tile and of the tileset's own class and properties: the class, the probability, the properties
 * typed by the contracts other modules declare for tiles and by the project's class, the data other modules keep on
 * the tile through their panels, the animation and the collision shapes.
 *
 * @remarks
 * Every change is one labeled step of the document's undo ("Changed the class of tile 5"); the tileset is saved after
 * a short pause and reaches everyone who has it open right after. Fields take their value on Enter or when left.
 *
 * @packageDocumentation
 */

import { ContributionOutlet, useContributionT, useLanguage, useSlot } from "@parison/module-sdk";
import type { ChangeOutcome, LiveJson } from "@parison/module-sdk";
import { Combobox, IconButton } from "@parison/ui";
import type { ComboboxOption } from "@parison/ui";
import { X } from "lucide-react";
import { useId } from "react";
import type { ReactElement } from "react";

import type { TilesetPanelProps } from "../../api.ts";
import { readProperties } from "../../model/head.ts";
import type { TilesetJson } from "../../model/head.ts";
import { humanize } from "../../model/objects.ts";
import { localized, tiledFormOf } from "../../model/schema.ts";
import type { SchemaField } from "../../model/schema.ts";
import { messages } from "../../messages.ts";
import { AddProperty, CommitField, fieldOfStored, isTiledType, propertiesOf, PropertyEditor, Row } from "../../view/inspector/PropertyForm.tsx";
import type { CommitOutcome, Done, FormContext, FormEntry } from "../../view/inspector/PropertyForm.tsx";
import { useKeepDraft } from "../../view/inspector/keptDrafts.tsx";
import { PropertyList } from "../../view/inspector/Properties.tsx";
import { AnimationEditor, AnimationPreview } from "./AnimationEditor.tsx";
import { CollisionEditor } from "./CollisionEditor.tsx";
import { useCollisionColor } from "./CollisionColorPicker.tsx";
import { drawTile, tileSize } from "./draw.ts";
import type { ImageOf } from "./draw.ts";
import { animationOf, collisionOf, payloadOf, setAnimation, setCollision, setPayload, setProbability, setTileClass, storedTile, withTile } from "../edits.ts";
import type { Raw, RawFrame } from "../edits.ts";
import type { TileSchemas } from "../schemas.ts";

/** How a change is stored. */
export interface ChangeOptions {
  /** Joins changes with the same key, made within the typing pause, into one undo step. */
  readonly coalesce?: string;
  /**
   * Whether the change takes something away, which the view then offers to undo where the person sees it; a function
   * where that is known only once the change was computed, asked after it.
   */
  readonly removal?: boolean | (() => boolean);
  /** Whether the change is the person's decision against a value another person stored meanwhile; they are told. */
  readonly decided?: boolean;
}

/**
 * Stores a change of the tileset as one labeled step, computed from the content as it is stored at that moment, and
 * answers what became of it: a change an open conflict or a lost right kept out changed nothing.
 */
export type ChangeTileset = (update: (content: Raw) => Raw, label: string, options?: ChangeOptions) => ChangeOutcome;

/** A group of typed fields with its heading. */
interface FieldGroup {
  /** The heading. */
  readonly heading: string;
  /** The fields. */
  readonly fields: readonly SchemaField[];
}

/**
 * The typed and the other properties of an entry, with the form that adds one.
 *
 * @param props - the form, the typed groups, and the heading of the others
 * @returns the fields
 */
export function PropertyFields(props: { readonly form: FormContext; readonly groups: readonly FieldGroup[]; readonly othersHeading: string }): ReactElement {
  const t = messages.useT();
  const { form, groups } = props;
  const headingId = useId();
  const named = new Set(groups.flatMap((group) => group.fields.map((field) => field.name)));
  // With several entries chosen, every property any of them carries is listed once, the first one's type standing for
  // it; a value the entries do not share, or one only some of them carry, shows as mixed.
  const seen = new Set<string>();
  const stored = form.selected.flatMap((entry) => propertiesOf(entry)).filter((property) => {
    const name = typeof property.name === "string" ? property.name : "";
    if (seen.has(name)) {
      return false;
    }
    seen.add(name);
    return true;
  });
  const others = stored.filter((property) => !named.has(typeof property.name === "string" ? property.name : ""));
  const taken = new Set([...named, ...stored.map((property) => String(property.name ?? ""))]);
  return (
    <>
      {groups
        .filter((group) => group.fields.length > 0)
        .map((group, index) => (
          <section key={`${group.heading}-${String(index)}`} className="flex flex-col gap-1.5" aria-labelledby={`${headingId}-${String(index)}`}>
            <h3 id={`${headingId}-${String(index)}`} className="text-caption font-medium text-text-secondary">
              {group.heading}
            </h3>
            {group.fields.map((field) => (
              <PropertyEditor key={field.name} form={form} field={field} path={[field.name]} shapes={[tiledFormOf(field)]} typed />
            ))}
          </section>
        ))}
      <section className="flex flex-col gap-1.5" aria-labelledby={`${headingId}-other`}>
        <h3 id={`${headingId}-other`} className="text-caption font-medium text-text-secondary">
          {props.othersHeading}
        </h3>
        {others.length === 0 ? <p className="text-caption text-text-secondary">{t("inspector.noProperties")}</p> : null}
        {others.map((property) => {
          const field = fieldOfStored(property);
          const type = typeof property.type === "string" ? property.type : "string";
          return (
            <PropertyEditor
              key={field.name}
              form={form}
              field={field}
              path={[field.name]}
              shapes={[{ type, ...(field.propertyType === undefined ? {} : { propertyType: field.propertyType }) }]}
              typed={false}
              must={1}
              caption={isTiledType(type) ? t(`objectInspector.types.${type}`) : type}
            />
          );
        })}
        {form.selected.length === 0 ? null : <AddProperty form={form} taken={taken} />}
      </section>
    </>
  );
}

/**
 * Returns the options of a class field: the classes a project defines for the use, and the current class when no
 * types document defines it.
 *
 * @param classes - the defined classes
 * @param current - the current class
 * @returns the options
 */
function classOptions(classes: readonly string[], current: string): ComboboxOption[] {
  const options: ComboboxOption[] = classes.map((name) => ({ value: name, label: humanize(name), ...(humanize(name) === name ? {} : { description: name }) }));
  if (current !== "" && !classes.includes(current)) {
    options.push({ value: current, label: humanize(current), ...(humanize(current) === current ? {} : { description: current }) });
  }
  return options;
}

/**
 * A class chooser: the defined classes, or any name typed, with a button that takes the class away.
 *
 * @param props - the label, the classes, the current class and what a choice does
 * @returns the field
 */
function ClassField(props: { readonly label: string; readonly classes: readonly string[]; readonly value: string | null; readonly canEdit: boolean; readonly onChange: (className: string) => void }): ReactElement {
  const t = messages.useT();
  const id = useId();
  if (!props.canEdit) {
    return (
      <Row label={props.label} wide>
        <span className="text-ui text-foreground">{props.value === null ? t("objectInspector.mixed") : props.value === "" ? t("tilesetEdit.tile.classNone") : props.value}</span>
      </Row>
    );
  }
  return (
    <Row label={props.label} htmlFor={id} wide>
      <Combobox
        id={id}
        value={props.value === "" || props.value === null ? null : props.value}
        options={classOptions(props.classes, props.value ?? "")}
        acceptTyped={(text) => (text.trim() === "" ? null : text.trim())}
        placeholder={props.value === null ? t("objectInspector.mixed") : t("tilesetEdit.tile.classNone")}
        onValueChange={(next) => props.onChange(next ?? "")}
        className="min-w-0 flex-1 [&_input]:h-7"
      />
      {props.value === "" ? null : <IconButton label={t("tilesetEdit.tile.clearClass")} icon={<X />} tooltip className="size-7 shrink-0" onClick={() => props.onChange("")} />}
    </Row>
  );
}

/**
 * The words of a change of a property, for the tile or the tileset.
 *
 * @param t - the strings
 * @param word - what the change did
 * @param field - the property's name
 * @param id - the tile, or `null` for the tileset
 * @returns the words
 */
function propertyWords(t: ReturnType<typeof messages.useT>, word: Done, field: string, id: number | null): string {
  if (id === null) {
    return t(word === "changed" ? "tilesetEdit.done.tilesetChanged" : word === "added" ? "tilesetEdit.done.tilesetAdded" : "tilesetEdit.done.tilesetRemoved", { field });
  }
  return t(`tilesetEdit.done.${word}`, { field, id });
}

/** The properties of {@link TileEditor}. */
export interface TileEditorProps {
  /** The stored tileset. */
  readonly content: unknown;
  /** The tileset as the views read it. */
  readonly tileset: TilesetJson;
  /** The tileset document's id. */
  readonly documentId: string;
  /** The tiles edited together, at least one; the first is the one the sheet's cursor is on. */
  readonly ids: readonly number[];
  /** Looks up decoded images. */
  readonly image: ImageOf;
  /** What types the tile. */
  readonly schemas: TileSchemas;
  /** Whether the person may change the tileset. */
  readonly canEdit: boolean;
  /** Stores a change. */
  readonly change: ChangeTileset;
  /** Whether clicks in the sheet add frames now. */
  readonly picking: boolean;
  /**
   * Turns adding frames from the sheet on or off.
   *
   * @param on - whether it is on
   */
  readonly onPicking: (on: boolean) => void;
}

/**
 * Edits one tile.
 *
 * @param props - the tileset, the tile, its images and schemas, and how to store a change
 * @returns the editor
 */
export function TileEditor(props: TileEditorProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const { content, tileset, documentId, ids, image, schemas, canEdit, change } = props;
  const id = ids[0] ?? 0;
  const single = ids.length === 1;
  const storedOf = (tile: number): Raw => storedTile(content, tile) ?? { id: tile, properties: [] };
  const stored = storedOf(id);
  // A value the tiles share, or `null` where they differ ("Mixed").
  const shared = <T,>(read: (tile: Raw) => T): T | null => {
    const values = ids.map((tile) => read(storedOf(tile)));
    return values.every((value) => value === values[0]) ? (values[0] as T) : null;
  };
  const className = shared((tile) => (typeof tile.type === "string" ? tile.type : ""));
  const probability = shared((tile) => (typeof tile.probability === "number" ? tile.probability : 1));
  const probabilityId = useId();
  const onAll = (update: (current: unknown, tile: number) => Raw) => (current: Raw): Raw => ids.reduce<Raw>((next, tile) => update(next, tile), current);

  const form: FormContext = {
    t,
    language,
    selected: canEdit ? ids.map((tile): FormEntry => ({ stored: storedOf(tile) as Readonly<Record<string, LiveJson>> })) : [],
    mapId: null,
    ...(single ? { place: ["tiles", { id }] } : {}),
    send: (word, field, changes, decided) =>
      change(
        (current) => {
          // Every tile as it is stored now, so a change never writes what an editor showed earlier.
          const all = ids.map((tile): FormEntry => ({ stored: (storedTile(current, tile) ?? { id: tile, properties: [] }) as Readonly<Record<string, LiveJson>> }));
          return onAll((content, tile) =>
            withTile(content, tile, (stored) => {
              const next = changes({ stored: stored as Readonly<Record<string, LiveJson>> }, all);
              return next === null ? stored : { ...stored, ...next };
            }),
          )(current);
        },
        single ? propertyWords(t, word, field, id) : t(`tilesetEdit.done.${word}Many`, { field, count: ids.length }),
        { removal: word === "removed", decided: decided === true },
      ),
  };
  // A change of one list of the tile, made from the list as it is stored at that moment; `null` from the update means
  // the element it is about is gone, and nothing changes.
  const editList = <T,>(read: (current: Raw) => readonly T[], write: (current: Raw, next: readonly T[]) => Raw, update: (now: readonly T[]) => readonly T[] | null, label: string, removal: boolean, decided = false): CommitOutcome => {
    let gone = false;
    const outcome = change(
      (current) => {
        const now = read(current);
        const next = update(now);
        if (next === null) {
          gone = true;
          return current;
        }
        return next === now ? current : write(current, next);
      },
      label,
      { removal, decided },
    );
    return gone ? "gone" : outcome;
  };
  const contractGroups: FieldGroup[] = schemas.tileContracts.map((contract) => ({
    heading: localized(contract.group, language) ?? t("tilesetEdit.tile.properties"),
    fields: contract.schema.fields,
  }));
  const dataGroups: FieldGroup[] = schemas.tileData
    .filter((kind) => kind.form === "properties")
    .map((kind) => ({ heading: localized(kind.displayName, language) ?? kind.name, fields: kind.schema.fields }));
  const classSchema = className === null || className === "" ? null : schemas.schemaOf(className);
  const groups: FieldGroup[] = [
    ...contractGroups,
    ...dataGroups,
    ...(classSchema === null || className === null ? [] : [{ heading: t("tilesetEdit.tile.propertiesOf", { className }), fields: classSchema.fields }]),
  ];
  const shapes = ((stored.collision as Raw | undefined)?.objects ?? []) as Raw[];
  const maxTile = tileset.columns > 0 ? Math.max(0, tileset.tileCount - 1) : Math.max(0, ...tileset.tiles.keys());

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-col gap-1.5">
        <h2 className="text-ui font-medium text-foreground">{single ? t("tilesetEdit.tile.heading", { id }) : t("tilesetEdit.tile.headingMany", { count: ids.length })}</h2>
        <ClassField
          label={t("tilesetEdit.tile.className")}
          classes={schemas.tileClasses}
          value={className}
          canEdit={canEdit}
          onChange={(next) => change(onAll((current, tile) => setTileClass(current, tile, next)), single ? t("tilesetEdit.done.tileClass", { id }) : t("tilesetEdit.done.manyClass", { count: ids.length }))}
        />
        <Row label={t("tilesetEdit.tile.probability")} htmlFor={probabilityId} hint={t("tilesetEdit.tile.probabilityHint")} hintId={`${probabilityId}-hint`} wide>
          {canEdit ? (
            <CommitField
              id={probabilityId}
              value={probability === null ? null : String(probability)}
              inputMode="decimal"
              figures
              step={0.1}
              describedBy={`${probabilityId}-hint`}
              {...(single ? { place: ["tiles", { id }, "probability"] } : {})}
              check={(text) => {
                const value = Number(text.replace(",", "."));
                return text.trim() !== "" && Number.isFinite(value) && value >= 0 ? null : t("tilesetEdit.tile.probabilityProblem");
              }}
              onCommit={(text, decided) => change(onAll((current, tile) => setProbability(current, tile, Number(text.replace(",", ".")))), single ? t("tilesetEdit.done.probability", { id }) : t("tilesetEdit.done.manyProbability", { count: ids.length }), { decided })}
            />
          ) : (
            <span className="figures text-ui text-foreground">{probability === null ? t("objectInspector.mixed") : String(probability)}</span>
          )}
        </Row>
      </div>

      {canEdit ? (
        <PropertyFields form={form} groups={groups} othersHeading={groups.length === 0 ? t("tilesetEdit.tile.properties") : t("tilesetEdit.tile.otherProperties")} />
      ) : (
        <section className="flex flex-col gap-1.5">
          <h3 className="text-caption font-medium text-text-secondary">{t("tilesetEdit.tile.properties")}</h3>
          <PropertyList properties={tileset.tiles.get(id)?.properties ?? []} empty={t("inspector.noProperties")} />
        </section>
      )}

      {!single ? (
        <p className="text-caption text-text-secondary">{t("tilesetEdit.tile.oneForTheRest")}</p>
      ) : (
        <>
          <section className="flex flex-col gap-1.5" aria-label={t("tilesetEdit.animation.heading")}>
            <h3 className="text-caption font-medium text-text-secondary">{t("tilesetEdit.animation.heading")}</h3>
            {canEdit ? (
              <AnimationEditor
                tileset={tileset}
                id={id}
                image={image}
                maxTile={maxTile}
                exists={(tile) => (tileset.columns > 0 ? tile >= 0 && tile <= maxTile : (tileset.tiles.get(tile)?.image ?? null) !== null)}
                picking={props.picking}
                onPicking={props.onPicking}
                onEdit={(update, removal, decided) =>
                  editList<RawFrame>(
                    (current) => animationOf(current, id),
                    (current, frames) => setAnimation(current, id, frames),
                    update,
                    removal === null ? t("tilesetEdit.done.animation", { id }) : t("tilesetEdit.done.frameRemoved", { number: removal, id }),
                    removal !== null,
                    decided,
                  )
                }
              />
            ) : (tileset.tiles.get(id)?.animation.length ?? 0) === 0 ? (
              <p className="text-caption text-text-secondary">{t("tilesetEdit.animation.none")}</p>
            ) : (
              <AnimationPreview key={id} tileset={tileset} id={id} image={image} />
            )}
          </section>

          <section className="flex flex-col gap-1.5" aria-label={t("tilesetEdit.collision.heading")}>
            <h3 className="text-caption font-medium text-text-secondary">{t("tilesetEdit.collision.heading")}</h3>
            <p className="text-caption text-text-secondary">{t("tilesetEdit.collision.about")}</p>
            <CollisionEditor
              tileset={tileset}
              id={id}
              image={image}
              shapes={shapes}
              canEdit={canEdit}
              onEdit={(update, removed, decided) =>
                editList<Raw>(
                  (current) => collisionOf(current, id),
                  (current, next) => setCollision(current, id, next, () => newLayerId(id)),
                  update,
                  removed === null ? t("tilesetEdit.done.collision", { id }) : t("tilesetEdit.done.shapeRemoved", { shape: removed, id }),
                  removed !== null,
                  decided,
                )
              }
            />
          </section>

          <TilesetPanels content={content} tileset={tileset} documentId={documentId} id={id} image={image} canEdit={canEdit} change={change} schemas={schemas} />
        </>
      )}
    </div>
  );
}

/**
 * Returns the stable id of a new collision group of a tile.
 *
 * @remarks
 * The id follows from the tile, in the form of a UUID: two people who each give the same tile its first shape create
 * the same group, so their shapes merge into it instead of meeting as two groups. Groups read from a file keep the ids
 * the server gave them.
 *
 * @param tile - the tile's id
 * @returns the id
 */
function newLayerId(tile: number): string {
  return `00000000-0000-4000-8000-${tile.toString(16).padStart(12, "0")}`;
}

/**
 * The panels other modules add for the chosen tile, each contained; and for data a module keeps on the tile without a
 * panel, a line that says it is kept.
 *
 * @param props - the tileset, the tile and how to store a change
 * @returns the panels, or nothing
 */
function TilesetPanels(props: {
  readonly content: unknown;
  readonly tileset: TilesetJson;
  readonly documentId: string;
  readonly id: number;
  readonly image: ImageOf;
  readonly canEdit: boolean;
  readonly change: ChangeTileset;
  readonly schemas: TileSchemas;
}): ReactElement | null {
  const t = messages.useT();
  const language = useLanguage();
  const contributorT = useContributionT();
  const contributions = useSlot("core.map/tileset-panels@1");
  const keepDraft = useKeepDraft();
  const [collisionColor] = useCollisionColor();
  const { content, tileset, documentId, id, image, canEdit, change, schemas } = props;
  const stored = storedTile(content, id) ?? {};
  const size = tileSize(tileset, id);
  const properties: Record<string, string> = {};
  for (const property of (Array.isArray(stored.properties) ? stored.properties : []) as Raw[]) {
    if (typeof property.name === "string" && typeof property.value === "string" && property.type !== "class" && property.type !== "list") {
      properties[property.name] = property.value;
    }
  }
  const tile = { id, className: typeof stored.type === "string" ? stored.type : "", properties, width: size.width, height: size.height };
  const shown = new Set(contributions.map((contribution) => contribution.value.payload).filter((payload) => payload !== undefined));
  const kept = schemas.tileData.filter((kind) => kind.form === "payload" && kind.payload !== null && !shown.has(kind.payload) && payloadOf(content, id, kind.payload) !== undefined);
  if (contributions.length === 0 && kept.length === 0) {
    return null;
  }
  return (
    <>
      {contributions.map((contribution) => {
        const type = contribution.value.payload;
        const version = contribution.value.version ?? 1;
        const stored = type === undefined ? undefined : payloadOf(content, id, type);
        const panelProps: TilesetPanelProps = {
          tileset: { documentId, name: tileset.name, tileWidth: tileset.tileWidth, tileHeight: tileset.tileHeight },
          tile,
          payload: stored === undefined ? null : { version: typeof stored.version === "number" ? stored.version : 1, data: stored.data ?? null },
          canEdit,
          collisionColor,
          drawTile: (context, x, y, width, height) => drawTile(context, tileset, id, image, x, y, width, height),
          setPayload: (data, label) => (canEdit && type !== undefined ? change((current) => setPayload(current, id, type, version, data), label, { removal: data === null }) : "readOnly"),
          changePayload: (update, label) => {
            if (!canEdit || type === undefined) {
              return "readOnly";
            }
            let removal = false;
            return change(
              (current) => {
                const now = payloadOf(current, id, type);
                const data = update(now === undefined ? null : { version: typeof now.version === "number" ? now.version : 1, data: now.data ?? null });
                if (data === undefined) {
                  return current;
                }
                removal = data === null;
                return setPayload(current, id, type, version, data);
              },
              label,
              { removal: () => removal },
            );
          },
          keepDraft: (draft) => keepDraft(draft, "info"),
        };
        const headingId = `panel-${contribution.key.replace(/[^a-zA-Z0-9-]/g, "-")}`;
        return (
          <section key={contribution.key} className="flex flex-col gap-1.5" aria-labelledby={headingId} data-tileset-panel={contribution.key}>
            <h3 id={headingId} className="text-caption font-medium text-text-secondary">
              {contributorT(contribution, contribution.value.title)}
            </h3>
            <ContributionOutlet contribution={contribution} load={contribution.value.load} props={panelProps} fallback={<p className="text-caption text-text-secondary">{t("tilesetEdit.panels.failed")}</p>} />
          </section>
        );
      })}
      {kept.map((kind) => (
        <p key={`${kind.contributor}:${kind.name}`} className="text-caption text-text-secondary">
          {t("tilesetEdit.tile.kept", { name: localized(kind.displayName, language) ?? kind.name })}
        </p>
      ))}
    </>
  );
}

/**
 * Edits the tileset's own class and properties.
 *
 * @param props - the stored tileset, its schemas, and how to store a change
 * @returns the editor
 */
export function TilesetPropertiesEditor(props: { readonly content: unknown; readonly schemas: TileSchemas; readonly canEdit: boolean; readonly change: ChangeTileset }): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const { content, schemas, canEdit, change } = props;
  const stored = (typeof content === "object" && content !== null ? content : {}) as Readonly<Record<string, LiveJson>>;
  const className = typeof stored.className === "string" ? stored.className : "";
  const form: FormContext = {
    t,
    language,
    selected: [{ stored }],
    mapId: null,
    place: [],
    send: (word, field, changes, decided) =>
      change((current) => {
        const entry: FormEntry = { stored: current as Readonly<Record<string, LiveJson>> };
        const next = changes(entry, [entry]);
        return next === null ? current : { ...current, ...next };
      }, propertyWords(t, word, field, null), { decided: decided === true }),
  };
  const classSchema = className === "" ? null : schemas.schemaOf(className);
  const groups: FieldGroup[] = [
    ...schemas.tilesetContracts.map((contract) => ({ heading: localized(contract.group, language) ?? t("tilesetEdit.tile.properties"), fields: contract.schema.fields })),
    ...(classSchema === null ? [] : [{ heading: t("tilesetEdit.tile.propertiesOf", { className: humanize(className) }), fields: classSchema.fields }]),
  ];
  return (
    <div className="flex flex-col gap-3">
      <ClassField
        label={t("tilesetEdit.tile.className")}
        classes={schemas.tilesetClasses}
        value={className}
        canEdit={canEdit}
        onChange={(next) => change((current) => (current.className === next ? current : { ...current, className: next }), t("tilesetEdit.done.tilesetClass"))}
      />
      {canEdit ? (
        <PropertyFields form={form} groups={groups} othersHeading={groups.length === 0 ? t("tilesetEdit.tile.properties") : t("tilesetEdit.tile.otherProperties")} />
      ) : (
        <PropertyList properties={readProperties(stored.properties)} empty={t("inspector.noProperties")} />
      )}
    </div>
  );
}
