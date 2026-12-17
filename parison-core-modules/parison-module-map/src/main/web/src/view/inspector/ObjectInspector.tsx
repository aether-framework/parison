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
 * The inspector of selected objects for people who may edit: the object's class and name, where it is and how it
 * shows, then its custom properties, typed by its class's schema where one is known and as Tiled's text otherwise.
 *
 * @remarks
 * Every field takes its value on Enter or when it is left, never on each key, and every change is one labeled live
 * object operation ("Changed Facing of Bakery door") that the person's undo takes back. Several selected objects edit
 * together: a field shows the value they share, or "Mixed", and a change sets it on every one. A value that does not
 * fit its field is not sent; the field says why. The schemas come from {@link useObjectSchemas}; the inspector does not
 * know where a schema came from.
 *
 * An inspector belongs to the objects it was opened for: the panel gives another selection an inspector of its own, so
 * a text being typed never lands on the object selected next. Every change goes to those objects as they are stored
 * at that moment; a change for objects that someone removed meanwhile does nothing and says so.
 *
 * @packageDocumentation
 */

import { DECISION_TAG, openDocument, useLanguage, useReferenceUses } from "@parison/module-sdk";
import type { LiveJson } from "@parison/module-sdk";
import { Checkbox, Combobox, IconButton } from "@parison/ui";
import type { ComboboxOption } from "@parison/ui";
import { FileText, X } from "lucide-react";
import { useCallback, useId, useMemo, useSyncExternalStore } from "react";
import type { ReactElement, ReactNode } from "react";

import { propertyAt } from "../../edit/objects/properties.ts";
import type { ObjectRef } from "../../edit/objects/selection.ts";
import type { ObjectChanges } from "../../edit/objects/shapes.ts";
import { tidy } from "../../edit/objects/shapes.ts";
import { useEditingState } from "../../edit/useEditing.ts";
import { walkLayers } from "../../model/head.ts";
import { humanize } from "../../model/objects.ts";
import type { MapObjectInfo } from "../../model/objects.ts";
import { localized, tiledFormOf } from "../../model/schema.ts";
import type { PropertySchema } from "../../model/schema.ts";
import { tileOf } from "../../model/tiles.ts";
import { messages } from "../../messages.ts";
import type { MapT } from "../../messages.ts";
import { useMapView } from "../context.ts";
import { layerName, tileWords } from "./describe.ts";
import { useObjectSchemas } from "./schemas.ts";
import { classLabelOf, kindSchemasOf } from "./kinds.ts";
import { objectViewOf } from "../../extend/actions.ts";
import { ContributedSections } from "../../extend/useMapExtensions.tsx";
import type { ObjectSchemas } from "./schemas.ts";
import { AddProperty, CommitField, fieldOfStored, isTiledType, objectName, propertiesOf, PropertyEditor, Row } from "./PropertyForm.tsx";
import type { CommitOutcome, Done, FormContext } from "./PropertyForm.tsx";
import { FieldConflicts } from "./fieldConflicts.ts";
import { useFieldConflictsOf } from "./objectConflicts.tsx";

/** A selected object as the inspector edits it: where it is, what it shows, and what it stores. */
interface Selected {
  /** The layer and id. */
  readonly ref: ObjectRef;
  /** The object. */
  readonly object: MapObjectInfo;
  /** The object as stored. */
  readonly stored: Readonly<Record<string, LiveJson>>;
}


// ---------------------------------------------------------------------------------------------------------------
// The form

/**
 * A heading of a section of the form.
 *
 * @param props - the words
 * @returns the heading
 */
function SectionHeading({ children }: { readonly children: ReactNode }): ReactElement {
  return <h3 className="text-caption font-medium text-text-secondary">{children}</h3>;
}

/**
 * Returns the value a field of the objects themselves shares across the selection.
 *
 * @param selected - the objects
 * @param read - reads the field of one object as text
 * @returns the shared text, or `null` where they differ
 */
function sharedField(selected: readonly Selected[], read: (object: MapObjectInfo) => string): string | null {
  const values = new Set(selected.map((entry) => read(entry.object)));
  return values.size === 1 ? ([...values][0] as string) : null;
}

/**
 * The inspector's form for the selected objects.
 *
 * @param props - the selected objects
 * @returns the form
 */
export function ObjectInspector(props: { readonly refs: readonly ObjectRef[] }): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const view = useMapView();
  const editing = useEditingState();
  const kindSchemas = useMemo(() => kindSchemasOf(view.kinds), [view.kinds]);
  const schemas: ObjectSchemas = useObjectSchemas(kindSchemas);
  const { content, head, tilesets } = view;
  useSyncExternalStore(content.subscribe, content.version, content.version);
  const session = editing.objects.session;

  const selected: Selected[] = props.refs.flatMap((ref) => {
    const object = content.objects(ref.layerId).get(ref.id);
    const stored = content.stored(ref.layerId, ref.id) as Readonly<Record<string, LiveJson>> | undefined;
    return object === undefined || stored === undefined ? [] : [{ ref, object, stored }];
  });

  const refs = props.refs;
  const send = useCallback(
    (word: Done, field: string, changes: (entry: Selected, all: readonly Selected[]) => Readonly<Record<string, LiveJson>> | null, decided = false): CommitOutcome => {
      // The inspector's objects as they are stored at this moment, whatever is selected by now: a field that goes
      // away with typed text stores it on its own objects, and never on one that is gone.
      const now: Selected[] = refs.flatMap((ref) => {
        const object = content.objects(ref.layerId).get(ref.id);
        const stored = content.stored(ref.layerId, ref.id) as Readonly<Record<string, LiveJson>> | undefined;
        return object === undefined || stored === undefined ? [] : [{ ref, object, stored }];
      });
      if (now.length === 0) {
        return "gone";
      }
      if (session.changeableOf(now.map((entry) => entry.ref)) === null) {
        return "readOnly";
      }
      const edits = now.flatMap((entry) => {
        const value = changes(entry, now);
        return value === null ? [] : [{ layerId: entry.ref.layerId, id: entry.ref.id, action: "update" as const, value }];
      });
      if (edits.length === 0) {
        return "unchanged";
      }
      const one = now.length === 1 ? now[0] : undefined;
      // A renamed object is named as it is now, not as it was.
      const after = one === undefined ? undefined : ({ ...one.object, ...(edits[0]?.value ?? {}) } as typeof one.object);
      const label = after === undefined ? t(`objectInspector.done.${word}Many`, { field, count: edits.length }) : t(`objectInspector.done.${word}`, { field, object: objectName(t, after) });
      // A value stored over one that changed meanwhile is a decision, which the other person is told of.
      session.send(edits, label, decided ? DECISION_TAG : undefined);
      return "applied";
    },
    [session, t, refs, content],
  );
  // The position, size and turn of the one object the inspector shows, set on that object and no other.
  const setFields = (changes: ObjectChanges, word: "done.moved" | "done.resized" | "done.turned", decided = false): CommitOutcome => {
    const ref = refs.length === 1 ? refs[0] : undefined;
    if (ref === undefined || content.stored(ref.layerId, ref.id) === undefined) {
      return "gone";
    }
    return session.setFieldsOf(ref, changes, word, decided ? DECISION_TAG : undefined) ? "applied" : "readOnly";
  };
  const lone = refs.length === 1 ? refs[0] : undefined;
  // The edits of the one object shown that wait for a decision sit at their fields, as a conflict of a document does.
  const fieldConflicts = useFieldConflictsOf(lone?.layerId ?? null, lone?.id ?? null);
  const form: FormContext = { t, language, selected, mapId: view.documentId, send: send as FormContext["send"], ...(lone === undefined ? {} : { place: [] }) };

  const classId = useId();
  const nameId = useId();
  const opacityId = useId();
  const visibleId = useId();
  const textId = useId();

  if (selected.length === 0) {
    return <p className="text-ui text-text-secondary">{t("inspector.empty")}</p>;
  }
  const single = selected.length === 1 ? (selected[0] as Selected) : null;
  const className = sharedField(selected, (object) => object.type ?? "");
  const schema: PropertySchema | null = className === null || className === "" ? null : schemas.schemaOf(className);
  const typedFields = schema?.fields ?? [];
  // The properties no schema names, those every selected object has, in the first object's order.
  const firstProperties = propertiesOf(selected[0] as Selected);
  const others = firstProperties.filter((property) => {
    const name = typeof property.name === "string" ? property.name : "";
    return !typedFields.some((field) => field.name === name) && selected.every((entry) => propertyAt(propertiesOf(entry), [name]) !== undefined);
  });
  const taken = new Set([...typedFields.map((field) => field.name), ...selected.flatMap((entry) => propertiesOf(entry).map((property) => String(property.name ?? "")))]);
  const classOptions: ComboboxOption[] = schemas.classes.map((entry) => ({
    value: entry.name,
    label: localized(entry.label, language) ?? humanize(entry.name),
    ...(entry.label === undefined && humanize(entry.name) === entry.name ? {} : { description: entry.name }),
  }));
  // A class no types document declares still reads by the name Places gives it, not as the raw text.
  if (className !== null && className !== "" && !classOptions.some((option) => option.value === className)) {
    const label = classLabelOf(view.kinds, className, language);
    classOptions.push({ value: className, label, ...(label === className ? {} : { description: className }) });
  }
  const name = sharedField(selected, (object) => object.name ?? "");
  const visible = sharedField(selected, (object) => String(object.visible));
  const opacity = sharedField(selected, (object) => String(tidy(object.opacity)));
  const object = single?.object;
  const tile = object === undefined || object.gid === 0 ? null : tileOf(head, tilesets, object.gid);
  const layer = single === null ? undefined : walkLayers(head.layers).find((entry) => entry.layer.id === single.ref.layerId)?.layer;
  const step = editing.objects.space === null ? 1 : editing.objects.space.step(editing.objects.snap).x;

  return (
    <FieldConflicts.Provider value={fieldConflicts}>
    <form className="flex flex-col gap-4" onSubmit={(event) => event.preventDefault()} aria-label={t("objectInspector.label")}>
      <div className="flex flex-col gap-1.5">
        <Row label={t("inspector.className")} htmlFor={classId}>
          <Combobox
            id={classId}
            value={className === null || className === "" ? null : className}
            options={classOptions}
            acceptTyped={(text) => (text.trim() === "" ? null : text.trim())}
            placeholder={className === null ? t("objectInspector.mixed") : t("objectInspector.classNone")}
            onValueChange={(next) => send("changed", t("inspector.className"), (entry) => ((entry.object.type ?? "") === next ? null : { type: next }))}
            className="min-w-0 flex-1 [&_input]:h-7"
          />
          {className === "" ? null : (
            <IconButton label={t("objectInspector.clearClass")} icon={<X />} tooltip className="size-7 shrink-0" onClick={() => send("changed", t("inspector.className"), (entry) => (entry.object.type === undefined ? null : { type: "" }))} />
          )}
        </Row>
        <Row label={t("inspector.name")} htmlFor={nameId}>
          <CommitField id={nameId} value={name} placeholder={t("objectInspector.noName")} place={single === null ? undefined : ["name"]} onCommit={(text, decided) => send("changed", t("inspector.name"), (entry) => ((entry.object.name ?? "") === text ? null : { name: text }), decided)} />
        </Row>
        {single === null ? null : <UsedIn mapId={view.documentId} objectId={single.ref.id} />}
      </div>

      <section className="flex flex-col gap-1.5" aria-labelledby={`${classId}-place`}>
        <h3 id={`${classId}-place`} className="text-caption font-medium text-text-secondary">
          {t("objectInspector.place")}
        </h3>
        {layer === undefined ? null : (
          <Row label={t("inspector.layer")}>
            <span className="pt-1 text-ui text-foreground">{layerName(t, layer)}</span>
          </Row>
        )}
        {object === undefined ? null : (
          <>
            <Row label={t("inspector.position")}>
              <span className="grid min-w-0 flex-1 grid-cols-2 gap-1">
                <CommitField id={`${classId}-x`} label={`${t("inspector.position")}: ${t("objectEdit.bar.x")}`} value={String(tidy(object.x))} place={["x"]} inputMode="decimal" figures step={step} check={numberCheck(t)} onCommit={(text, decided) => setFields({ x: tidy(decimal(text)) }, "done.moved", decided)} />
                <CommitField id={`${classId}-y`} label={`${t("inspector.position")}: ${t("objectEdit.bar.y")}`} value={String(tidy(object.y))} place={["y"]} inputMode="decimal" figures step={step} check={numberCheck(t)} onCommit={(text, decided) => setFields({ y: tidy(decimal(text)) }, "done.moved", decided)} />
              </span>
            </Row>
            {object.shape === "point" || object.shape === "polygon" || object.shape === "polyline" ? null : (
              <Row label={t("inspector.size")}>
                <span className="grid min-w-0 flex-1 grid-cols-2 gap-1">
                  <CommitField id={`${classId}-w`} label={`${t("inspector.size")}: ${t("objectEdit.bar.width")}`} value={String(tidy(object.width))} place={["width"]} inputMode="decimal" figures step={step} check={sizeCheck(t)} onCommit={(text, decided) => setFields({ width: tidy(decimal(text)) }, "done.resized", decided)} />
                  <CommitField id={`${classId}-h`} label={`${t("inspector.size")}: ${t("objectEdit.bar.height")}`} value={String(tidy(object.height))} place={["height"]} inputMode="decimal" figures step={step} check={sizeCheck(t)} onCommit={(text, decided) => setFields({ height: tidy(decimal(text)) }, "done.resized", decided)} />
                </span>
              </Row>
            )}
            {object.shape === "point" ? null : (
              <Row label={t("inspector.rotation")} htmlFor={`${classId}-r`}>
                <span className="flex min-w-0 flex-1 items-start gap-1.5">
                  <CommitField id={`${classId}-r`} value={String(tidy(object.rotation))} place={["rotation"]} inputMode="decimal" figures step={15} check={numberCheck(t)} onCommit={(text, decided) => setFields({ rotation: tidy(decimal(text)) }, "done.turned", decided)} />
                  <span className="flex h-7 shrink-0 items-center text-caption text-text-secondary">{t("objectInspector.units.degrees")}</span>
                </span>
              </Row>
            )}
          </>
        )}
        <Row label={t("objectInspector.visible")} htmlFor={visibleId}>
          <div className="flex h-7 items-center">
            <Checkbox
              id={visibleId}
              checked={visible === null ? "indeterminate" : visible === "true"}
              onCheckedChange={(next) => send("changed", t("objectInspector.visible"), (entry) => (entry.object.visible === next ? null : { visible: next }))}
            />
          </div>
        </Row>
        <Row label={t("objectInspector.opacity")} htmlFor={opacityId} hint={t("objectInspector.opacityHint")} hintId={`${opacityId}-hint`}>
          <CommitField
            id={opacityId}
            value={opacity}
            place={single === null ? undefined : ["opacity"]}
            inputMode="decimal"
            figures
            step={0.1}
            describedBy={`${opacityId}-hint`}
            check={(text) => {
              const number = Number(text.replace(",", "."));
              return text.trim() === "" || !Number.isFinite(number) ? t("objectInspector.problem.number") : number < 0 ? t("objectInspector.problem.min", { limit: 0 }) : number > 1 ? t("objectInspector.problem.max", { limit: 1 }) : null;
            }}
            onCommit={(text, decided) => send("changed", t("objectInspector.opacity"), () => ({ opacity: tidy(decimal(text)) }), decided)}
          />
        </Row>
        {tile === null ? null : (
          <Row label={t("inspector.tile")}>
            <span className="pt-1 text-ui text-foreground">{tileWords(t, tile)}</span>
          </Row>
        )}
        {single === null || single.object.shape !== "text" ? null : (
          <Row label={t("objectInspector.text")} htmlFor={textId} wide>
            <CommitField
              id={textId}
              multiline
              value={single.object.text?.text ?? ""}
              onCommit={(text, decided) =>
                send("changed", t("objectInspector.text"), (entry) => {
                  const stored = entry.stored.text;
                  const style = typeof stored === "object" && stored !== null && !Array.isArray(stored) ? stored : {};
                  return { text: { ...style, text } };
                }, decided)
              }
            />
          </Row>
        )}
      </section>

      {typedFields.length === 0 ? null : (
        <section className="flex flex-col gap-1.5" aria-labelledby={`${classId}-typed`}>
          <h3 id={`${classId}-typed`} className="text-caption font-medium text-text-secondary">
            {t("objectInspector.properties.of", { className: classLabelOf(view.kinds, className ?? "", language) })}
          </h3>
          {typedFields.map((field) => (
            <PropertyEditor key={field.name} form={form} field={field} path={[field.name]} shapes={[tiledFormOf(field)]} typed />
          ))}
        </section>
      )}

      {single === null ? null : <ContributedSections object={objectViewOf(single.ref.layerId, single.object, view.kinds)} />}

      <section className="flex flex-col gap-1.5" aria-labelledby={`${classId}-other`}>
        <SectionHeading>
          <span id={`${classId}-other`}>{typedFields.length === 0 ? t("inspector.properties") : t("objectInspector.properties.other")}</span>
        </SectionHeading>
        {others.length === 0 ? (
          <p className="text-caption text-text-secondary">{selected.length > 1 ? t("objectInspector.properties.noneShared") : t("inspector.noProperties")}</p>
        ) : (
          others.map((property) => {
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
          })
        )}
        <AddProperty form={form} taken={taken} />
      </section>
    </form>
    </FieldConflicts.Provider>
  );
}

/** The reference kind of locations, which other documents and this map's own location fields use. */
const LOCATION_KIND = "core.map/location";

/**
 * Where an object is used as a location: the documents that point at it, this map's own objects included, each
 * openable. Shows nothing while it is unused or the answer is not in yet, so it never claims an object is free.
 *
 * @param props - the map and the object
 * @returns the row, or `null`
 */
function UsedIn(props: { readonly mapId: string; readonly objectId: string }): ReactElement | null {
  const t = messages.useT();
  const labelId = useId();
  const uses = useReferenceUses(LOCATION_KIND, `${props.mapId}#${props.objectId}`);
  if (uses.status !== "ready" || uses.documents.length === 0) {
    return null;
  }
  return (
    <div role="group" aria-labelledby={labelId} className="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)] items-start gap-2" data-used-in="">
      <span id={labelId} className="min-w-0 truncate pt-1 text-ui text-text-secondary">
        {t("objectInspector.usedIn.label")}
      </span>
      <div className="flex min-w-0 flex-col gap-0.5">
        <span className="pt-1 text-ui text-foreground">{t("objectInspector.usedIn.count", { count: uses.documents.length })}</span>
        <ul className="flex min-w-0 flex-col">
          {uses.documents.map((document) => {
            const name = document.id === props.mapId ? t("objectInspector.usedIn.thisMap", { name: document.name }) : document.name;
            return (
              <li key={document.id} className="min-w-0">
                <button
                  type="button"
                  aria-label={t("objectInspector.usedIn.open", { name: document.name })}
                  title={name}
                  className="inline-flex h-7 max-w-full items-center gap-1.5 rounded-[7px] px-1.5 text-ui text-foreground outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                  onClick={() => openDocument(document.id)}
                >
                  <FileText aria-hidden className="size-4 shrink-0 text-text-secondary" />
                  <span className="min-w-0 truncate">{name}</span>
                </button>
              </li>
            );
          })}
        </ul>
      </div>
    </div>
  );
}

/**
 * Reads a number typed with a point or a comma.
 *
 * @param text - the text
 * @returns the number, `NaN` when it is none
 */
function decimal(text: string): number {
  return text.trim() === "" ? Number.NaN : Number(text.replace(",", "."));
}

/**
 * Returns the check of a coordinate or angle field.
 *
 * @param t - the strings
 * @returns the check
 */
function numberCheck(t: MapT): (text: string) => string | null {
  return (text) => {
    const number = Number(text.replace(",", "."));
    return text.trim() === "" || !Number.isFinite(number) ? t("objectInspector.problem.number") : null;
  };
}

/**
 * Returns the check of a width or height field.
 *
 * @param t - the strings
 * @returns the check
 */
function sizeCheck(t: MapT): (text: string) => string | null {
  return (text) => {
    const number = Number(text.replace(",", "."));
    return text.trim() === "" || !Number.isFinite(number) ? t("objectInspector.problem.number") : number <= 0 ? t("objectInspector.problem.positive") : null;
  };
}
