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
 * The inspector: what the selected cell holds, layer by layer, or the selected objects' fields and properties, as a
 * form for people who edit here and read only for everyone else.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import { IconButton } from "@parison/ui";
import { X } from "lucide-react";
import { useSyncExternalStore } from "react";
import type { ReactElement, ReactNode } from "react";

import { walkLayers } from "../../model/head.ts";
import { displayNameOf, humanize } from "../../model/objects.ts";
import type { MapObjectInfo } from "../../model/objects.ts";
import { tileOf } from "../../model/tiles.ts";
import { messages } from "../../messages.ts";
import type { MapT } from "../../messages.ts";
import { useEditingState } from "../../edit/useEditing.ts";
import { ObjectSelection } from "../../edit/objects/selection.ts";
import { useMapView } from "../context.ts";
import { classLabelOf } from "./kinds.ts";
import { KeptDraftList, KeptDrafts } from "./keptDrafts.tsx";
import { ObjectConflictList } from "./objectConflicts.tsx";
import { ObjectInspector } from "./ObjectInspector.tsx";
import { LayerInspector } from "./LayerInspector.tsx";
import { cellContent, layerName, objectWords, tileWords } from "./describe.ts";
import { PropertyList } from "./Properties.tsx";

/**
 * Rounds a number for the inspector: at most two decimals.
 *
 * @param value - the number
 * @returns the number as text
 */
function short(value: number): string {
  return String(Math.round(value * 100) / 100);
}

/**
 * One row of the inspector: a label and its value.
 *
 * @param props - the label and the value
 * @returns the row
 */
function Field({ label, children }: { readonly label: string; readonly children: ReactNode }): ReactElement {
  return (
    <div className="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)] gap-2 text-ui">
      <dt className="text-text-secondary">{label}</dt>
      <dd className="min-w-0 break-words text-foreground">{children}</dd>
    </div>
  );
}

/**
 * The inspector.
 *
 * @returns the panel
 */
export function Inspector(): ReactElement {
  const t = messages.useT();
  const view = useMapView();
  const { head, tilesets, content, shown, stage, selection, select, kinds } = view;
  const language = useLanguage();
  const editing = useEditingState();
  useSyncExternalStore(content.subscribe, content.version, content.version);
  // People who edit here get the form, for one object or several; everyone else reads the fields.
  const refs = editing.enabled ? editing.objects.selection.refs() : [];
  const editable = refs.length > 1 || (refs.length === 1 && selection?.kind === "object");

  // Read again on every render: the content's version re-renders the panel when chunks or objects arrive.
  const body = ((): ReactNode => {
    if (editable) {
      // The form belongs to its objects: another selection gets a form of its own, so a text being typed is never
      // shown, or stored, for the objects selected next.
      return <ObjectInspector key={refs.map((ref) => `${ref.layerId}/${ref.id}`).join(",")} refs={refs} />;
    }
    if (selection === null) {
      return <p className="text-ui text-text-secondary">{t("inspector.empty")}</p>;
    }
    if (selection.kind === "object") {
      const object = content.objects(selection.layerId).get(selection.id);
      const layer = walkLayers(head.layers).find((entry) => entry.layer.id === selection.layerId)?.layer;
      if (object === undefined || layer === undefined) {
        return <p className="text-ui text-text-secondary">{t("inspector.empty")}</p>;
      }
      return <ObjectFields t={t} object={object} layer={layerName(t, layer)} tile={object.gid === 0 ? null : tileOf(head, tilesets, object.gid)} />;
    }
    const cell = selection.cell;
    const found = cellContent(head, tilesets, cell, (id) => content.cells(id), shown, stage.objectsInCell(cell), (layerId, id) => content.objects(layerId).get(id));
    return (
      <div className="flex flex-col gap-3">
        <section className="flex flex-col gap-1.5">
          <h3 className="text-caption font-medium text-text-secondary">{t("inspector.layers")}</h3>
          {found.layers.length === 0 ? (
            <p className="text-ui text-text-secondary">{t("inspector.nothing")}</p>
          ) : (
            <dl className="flex flex-col gap-1">
              {found.layers.map((entry) => (
                <Field key={entry.layer.id} label={layerName(t, entry.layer)}>
                  {entry.kind === "tiles" ? (
                    <>
                      {tileWords(t, entry.tile)}
                      {entry.tile.flippedX || entry.tile.flippedY || entry.tile.flippedDiagonally ? <span className="text-text-secondary">, {t("inspector.flipped")}</span> : null}
                    </>
                  ) : (
                    entry.name ?? t("data.unnamed", { value: entry.value })
                  )}
                </Field>
              ))}
            </dl>
          )}
        </section>
        {found.layers
          .filter((entry) => entry.kind === "tiles" && entry.tile.tile !== undefined && entry.tile.tile.properties.length > 0)
          .map((entry) =>
            entry.kind === "tiles" && entry.tile.tile !== undefined ? (
              <section key={`p-${entry.layer.id}`} className="flex flex-col gap-1.5">
                <h3 className="text-caption font-medium text-text-secondary">
                  {layerName(t, entry.layer)} · {t("inspector.properties")}
                </h3>
                <PropertyList properties={entry.tile.tile.properties} empty={t("inspector.noProperties")} />
              </section>
            ) : null,
          )}
        {found.objects.length > 0 ? (
          <section className="flex flex-col gap-1.5">
            <h3 className="text-caption font-medium text-text-secondary">{t("inspector.objectsHere")}</h3>
            <ul className="flex flex-col">
              {found.objects.map(({ layer, object }) => (
                <li key={`${layer.id}/${object.id}`}>
                  <button
                    type="button"
                    onClick={() => select({ kind: "object", layerId: layer.id, id: object.id, cell })}
                    className="flex h-7 w-full min-w-0 items-center gap-2 rounded-[7px] px-1.5 text-start text-ui text-foreground outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                  >
                    <span className="min-w-0 truncate">{objectWords(t, object)}</span>
                    <span className="ms-auto shrink-0 text-caption text-text-secondary">{layerName(t, layer)}</span>
                  </button>
                </li>
              ))}
            </ul>
          </section>
        ) : null}
      </div>
    );
  })();

  // A layer's properties, asked for in the layers panel, show until the person closes them or picks on the map.
  if (view.inspectedLayer !== null) {
    return (
      <KeptDrafts key={view.inspectedLayer}>
        <LayerInspector layerId={view.inspectedLayer} />
      </KeptDrafts>
    );
  }

  const title =
    editable && refs.length > 1
      ? t("objectInspector.many", { count: refs.length })
      : selection === null
      ? t("dock.inspector")
      : selection.kind === "cell"
        ? t("inspector.cell", { x: selection.cell.x, y: selection.cell.y })
        : objectTitle(t, content.objects(selection.layerId).get(selection.id), (className) => classLabelOf(kinds, className, language));

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="flex min-h-10 items-center gap-2 border-b border-border/70 ps-3 pe-1">
        <h2 className="min-w-0 flex-1 truncate text-ui font-medium text-foreground">{title}</h2>
        {selection === null && !editable ? null : (
          <IconButton
            label={t("inspector.clear")}
            icon={<X />}
            tooltip
            onClick={() => {
              // Closing what the inspector shows takes its mark off the map too: the selection and the cell box.
              editing.objects.select(ObjectSelection.EMPTY);
              select(null);
              stage.setCursor(null);
            }}
          />
        )}
      </div>
      <KeptDrafts>
        <div className="relative flex min-h-0 flex-1 flex-col gap-3 overflow-y-auto px-3 py-3">
          <ObjectConflictList />
          <KeptDraftList />
          {body}
        </div>
      </KeptDrafts>
    </div>
  );
}

/**
 * Names the selected object for the inspector's title.
 *
 * @param t - the strings
 * @param object - the object, or `undefined` when it is not loaded
 * @param classLabel - the name people read for a class
 * @returns the title
 */
function objectTitle(t: MapT, object: MapObjectInfo | undefined, classLabel: (className: string) => string): string {
  return object === undefined ? t("inspector.object") : objectWords(t, object, classLabel);
}

/**
 * The fields of an object.
 *
 * @param props - the strings, the object, its layer's name and its tile
 * @returns the fields
 */
function ObjectFields(props: { readonly t: MapT; readonly object: MapObjectInfo; readonly layer: string; readonly tile: ReturnType<typeof tileOf> }): ReactElement {
  const { t, object, layer, tile } = props;
  const shape = t(`inspector.shapes.${object.gid !== 0 ? "tile" : object.shape}`);
  return (
    <div className="flex flex-col gap-3">
      <dl className="flex flex-col gap-1">
        <Field label={t("inspector.name")}>{displayNameOf(object) ?? "—"}</Field>
        <Field label={t("inspector.className")}>{object.type === undefined ? "—" : humanize(object.type)}</Field>
        <Field label={t("inspector.shape")}>{shape}</Field>
        <Field label={t("inspector.layer")}>{layer}</Field>
        <Field label={t("inspector.position")}>
          <span className="figures">{t("inspector.positionValue", { x: short(object.x), y: short(object.y) })}</span>
        </Field>
        {object.width > 0 || object.height > 0 ? (
          <Field label={t("inspector.size")}>
            <span className="figures">{t("inspector.sizeValue", { width: short(object.width), height: short(object.height) })}</span>
          </Field>
        ) : null}
        {object.rotation !== 0 ? (
          <Field label={t("inspector.rotation")}>
            <span className="figures">{t("inspector.rotationValue", { degrees: short(object.rotation) })}</span>
          </Field>
        ) : null}
        {tile === null ? null : <Field label={t("inspector.tile")}>{tileWords(t, tile)}</Field>}
        {object.visible ? null : <Field label="">{t("inspector.hidden")}</Field>}
      </dl>
      <details className="group">
        <summary className="cursor-pointer rounded-[6px] text-caption font-medium text-text-secondary outline-none focus-visible:ring-2 focus-visible:ring-ring">{t("inspector.technical")}</summary>
        <dl className="mt-1.5 flex flex-col gap-1">
          {object.name === undefined ? null : (
            <Field label={t("inspector.key")}>
              <span className="figures">{object.name}</span>
            </Field>
          )}
          {object.type === undefined ? null : (
            <Field label={t("inspector.classKey")}>
              <span className="figures">{object.type}</span>
            </Field>
          )}
          {object.template === "" ? null : <Field label={t("inspector.template")}>{object.template}</Field>}
          {object.tmxId > 0 ? (
            <Field label={t("inspector.tmxId")}>
              <span className="figures">{object.tmxId}</span>
            </Field>
          ) : null}
          <Field label={t("inspector.id")}>
            <span className="figures break-all">{object.id}</span>
          </Field>
        </dl>
      </details>
      <section className="flex flex-col gap-1.5">
        <h3 className="text-caption font-medium text-text-secondary">{t("inspector.properties")}</h3>
        <PropertyList properties={object.properties} empty={t("inspector.noProperties")} />
      </section>
    </div>
  );
}
