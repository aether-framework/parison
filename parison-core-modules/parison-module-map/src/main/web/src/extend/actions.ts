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
 * The actions other modules' tools, inspector sections and commands act on the map through: create an object of a
 * kind, set its properties, select, say a hint, end the tool.
 *
 * @remarks
 * Every change goes through the view's object session, so it is one labeled live step with undo, shared with everyone
 * on the map, and refused like the view's own edits on a locked or hidden layer. Values are checked against the
 * kind's schema the way the inspector checks them before anything is sent; a refusal changes nothing, answers the
 * sentence and shows it in the status bar.
 *
 * @packageDocumentation
 */

import type { LiveJson } from "@parison/module-sdk";

import type {
  FieldInput,
  MapActionResult,
  MapToolActions,
  NewObjectShape,
  ObjectRef,
  ObjectUpdate,
  ObjectView,
  WorldPoint,
} from "../api.ts";
import type { ObjectSession } from "../edit/objects/session.ts";
import { ObjectSelection } from "../edit/objects/selection.ts";
import { tidy } from "../edit/objects/shapes.ts";
import type { ObjectChanges } from "../edit/objects/shapes.ts";
import type { MapT } from "../messages.ts";
import { checkValue, localized, tiledFormOf } from "../model/schema.ts";
import type { PropertySchema, SchemaField } from "../model/schema.ts";
import type { MapObjectInfo } from "../model/objects.ts";
import { problemWords } from "../view/inspector/PropertyForm.tsx";
import { kindOfClass } from "../view/inspector/kinds.ts";
import type { ObjectKindInfo } from "../view/inspector/kinds.ts";
import type { LayerContentStore } from "../view/content.ts";

/** What the actions read, the newest of it at every call. */
export interface ActionEnvironment {
  /** The view's object session. */
  readonly session: ObjectSession;
  /** The loaded objects. */
  readonly content: LayerContentStore;
  /** The kinds of the project. */
  readonly kinds: readonly ObjectKindInfo[];
  /** The strings. */
  readonly t: MapT;
  /** The interface language, for kinds' names. */
  readonly language: string;
  /** Whether the person may change the map here. */
  readonly canEdit: boolean;
}

/** What the caller does for the actions that depend on where they are used. */
export interface ActionCallbacks {
  /**
   * Shows a hint in the status bar.
   *
   * @param text - the words, or `null`
   */
  readonly setStatus: (text: string | null) => void;
  /** Ends the tool. */
  readonly finish: () => void;
}

/**
 * Turns a loaded object into what a contribution sees.
 *
 * @param layerId - its layer
 * @param object - the object
 * @param kinds - the kinds, to name the object's kind
 * @returns the view
 */
export function objectViewOf(layerId: string, object: MapObjectInfo, kinds: readonly ObjectKindInfo[]): ObjectView {
  const properties: Record<string, string> = {};
  for (const property of object.properties) {
    if (property.members.length === 0 && property.items.length === 0) {
      properties[property.name] = property.value;
    }
  }
  return Object.freeze({
    ref: Object.freeze({ layerId, id: object.id }),
    kind: kindOfClass(kinds, object.type)?.id ?? null,
    className: object.type ?? "",
    name: object.name ?? "",
    shape: object.gid !== 0 ? "tile" : object.shape,
    x: object.x,
    y: object.y,
    width: object.width,
    height: object.height,
    rotation: object.rotation,
    points: Object.freeze((object.points ?? []).map((point) => Object.freeze({ x: point.x, y: point.y }))),
    properties: Object.freeze(properties),
  });
}

/** A stored property, as the object's bucket keeps it. */
type StoredProperty = Readonly<Record<string, LiveJson>>;

/**
 * Returns the type Tiled gives a plain property of a value no schema names.
 *
 * @param value - the value
 * @returns Tiled's type
 */
function plainType(value: FieldInput): string {
  if (typeof value === "boolean") {
    return "bool";
  }
  if (typeof value === "number") {
    return Number.isInteger(value) ? "int" : "float";
  }
  return "string";
}

/**
 * Makes the actions over an environment read anew at every call.
 *
 * @param read - returns the newest environment
 * @param callbacks - the hint and the end of the tool
 * @returns the actions
 */
export function makeMapActions(read: () => ActionEnvironment, callbacks: ActionCallbacks): MapToolActions {
  /**
   * Refuses with a sentence, showing it in the status bar.
   *
   * @param text - the sentence
   * @returns the refusal
   */
  const refuse = (text: string): { readonly ok: false; readonly refusal: string } => {
    read().session.host.refuse(text);
    return Object.freeze({ ok: false, refusal: text });
  };

  /**
   * Turns values into stored properties, checked against a schema, replacing those of the same name.
   *
   * @param env - the environment
   * @param schema - the schema of the object's kind, or `null`
   * @param kindName - the kind's name for words
   * @param existing - the stored properties
   * @param values - the values
   * @returns the properties, or the refusal
   */
  const withValues = (
    env: ActionEnvironment,
    schema: PropertySchema | null,
    kindName: string,
    existing: readonly StoredProperty[],
    values: Readonly<Record<string, FieldInput>>,
  ): StoredProperty[] | { readonly refusal: string } => {
    const out = [...existing];
    for (const [name, value] of Object.entries(values)) {
      if (typeof value !== "string" && typeof value !== "number" && typeof value !== "boolean") {
        return { refusal: env.t("extend.refused.value", { name }) };
      }
      if (typeof value === "number" && !Number.isFinite(value)) {
        return { refusal: env.t("extend.refused.value", { name }) };
      }
      const field: SchemaField | undefined = schema?.fields.find((candidate) => candidate.name === name);
      if (field === undefined && schema?.closed === true) {
        return { refusal: env.t("extend.refused.unknownField", { kind: kindName, name }) };
      }
      if (field !== undefined && (field.type === "class" || field.type === "list")) {
        return { refusal: env.t("extend.refused.structured", { name }) };
      }
      const text = String(value);
      if (field !== undefined) {
        const problem = checkValue(field, text);
        if (problem !== null) {
          return { refusal: env.t("extend.refused.field", { name: localized(field.label, env.language) ?? name, problem: problemWords(env.t, problem) }) };
        }
      }
      const form = field === undefined ? { type: plainType(value) } : tiledFormOf(field);
      const index = out.findIndex((property) => property.name === name);
      const before = index < 0 ? {} : out[index];
      const next: StoredProperty = { ...before, name, type: form.type, value: text, ...(form.propertyType === undefined ? {} : { propertyType: form.propertyType }) };
      if (index < 0) {
        out.push(next);
      } else {
        out[index] = next;
      }
    }
    return out;
  };

  /**
   * Returns the shape fields of a new object, or `null` when the shape has no room.
   *
   * @param shape - the shape
   * @returns the fields
   */
  const shapeFields = (shape: NewObjectShape): ObjectChanges | null => {
    const finite = (point: WorldPoint): boolean => Number.isFinite(point.x) && Number.isFinite(point.y);
    switch (shape.shape) {
      case "point":
        return finite(shape.at) ? { x: tidy(shape.at.x), y: tidy(shape.at.y), shape: "point" } : null;
      case "rectangle":
      case "ellipse": {
        const rect = shape.rect;
        if (!finite(rect) || !(rect.width > 0) || !(rect.height > 0) || !Number.isFinite(rect.width) || !Number.isFinite(rect.height)) {
          return null;
        }
        const box = { x: tidy(rect.x), y: tidy(rect.y), width: tidy(rect.width), height: tidy(rect.height) };
        return shape.shape === "ellipse" ? { ...box, shape: "ellipse" } : box;
      }
      case "polygon":
      case "polyline": {
        const points = shape.points;
        const first = points[0];
        if (first === undefined || points.length < (shape.shape === "polygon" ? 3 : 2) || !points.every(finite)) {
          return null;
        }
        return { x: tidy(first.x), y: tidy(first.y), shape: shape.shape, points: points.flatMap((point) => [tidy(point.x - first.x), tidy(point.y - first.y)]) };
      }
      default:
        return null;
    }
  };

  /**
   * Finds a loaded object that may be changed.
   *
   * @param env - the environment
   * @param ref - the object
   * @returns the object, or the refusal
   */
  const changeable = (env: ActionEnvironment, ref: ObjectRef): MapObjectInfo | { readonly refusal: string } => {
    if (!env.canEdit) {
      return { refusal: env.t("extend.refused.readOnly") };
    }
    const object = typeof ref?.layerId === "string" && typeof ref.id === "string" ? env.content.objects(ref.layerId).get(ref.id) : undefined;
    if (object === undefined) {
      return { refusal: env.t("objectEdit.refused.gone") };
    }
    const locked = env.session.host.lockedWhy(ref.layerId);
    return locked === null ? object : { refusal: locked };
  };

  const updateObject = (ref: ObjectRef, update: ObjectUpdate): MapActionResult<ObjectRef> => {
    const env = read();
    const found = changeable(env, ref);
    if ("refusal" in found) {
      return refuse(found.refusal);
    }
    const changes: ObjectChanges = {};
    if (update.name !== undefined) {
      if (typeof update.name !== "string") {
        return refuse(env.t("extend.refused.value", { name: "name" }));
      }
      changes.name = update.name;
    }
    for (const key of ["x", "y", "rotation"] as const) {
      const value = update[key];
      if (value !== undefined) {
        if (typeof value !== "number" || !Number.isFinite(value)) {
          return refuse(env.t("extend.refused.value", { name: key }));
        }
        changes[key] = tidy(value);
      }
    }
    for (const key of ["width", "height"] as const) {
      const value = update[key];
      if (value !== undefined) {
        if (found.shape === "point") {
          return refuse(env.t("extend.refused.pointSize"));
        }
        if (typeof value !== "number" || !Number.isFinite(value) || value <= 0) {
          return refuse(env.t("extend.refused.value", { name: key }));
        }
        changes[key] = tidy(value);
      }
    }
    const kind = kindOfClass(env.kinds, found.type);
    if (update.fields !== undefined && Object.keys(update.fields).length > 0) {
      const stored = env.content.stored(ref.layerId, ref.id) as Readonly<Record<string, LiveJson>> | undefined;
      const existing = Array.isArray(stored?.properties) ? (stored.properties.filter((entry) => typeof entry === "object" && entry !== null && !Array.isArray(entry)) as StoredProperty[]) : [];
      const properties = withValues(env, kind?.schema ?? null, kind === undefined ? (found.type ?? "") : (localized(kind.displayName, env.language) ?? kind.name), existing, update.fields);
      if (!Array.isArray(properties)) {
        return refuse(properties.refusal);
      }
      changes.properties = properties as LiveJson;
    }
    if (Object.keys(changes).length === 0) {
      return Object.freeze({ ok: true, value: Object.freeze({ layerId: ref.layerId, id: ref.id }) });
    }
    const name = found.name !== undefined && found.name !== "" ? found.name : kind === undefined ? env.t("extend.anObject") : (localized(kind.displayName, env.language) ?? kind.name);
    env.session.send([{ layerId: ref.layerId, id: ref.id, action: "update", value: changes }], env.t("extend.done.changed", { object: name }));
    return Object.freeze({ ok: true, value: Object.freeze({ layerId: ref.layerId, id: ref.id }) });
  };

  const actions: MapToolActions = {
    createObject: (kindId, shape, options) => {
      const env = read();
      if (!env.canEdit) {
        return refuse(env.t("extend.refused.readOnly"));
      }
      const kind = env.kinds.find((candidate) => candidate.id === kindId);
      if (kind === undefined) {
        return refuse(env.t("extend.refused.unknownKind", { kind: String(kindId) }));
      }
      const kindName = localized(kind.displayName, env.language) ?? kind.name;
      if (typeof shape !== "object" || shape === null || !kind.shapes.includes(shape.shape)) {
        return refuse(env.t("extend.refused.shape", { kind: kindName }));
      }
      const fields = shapeFields(shape);
      if (fields === null) {
        return refuse(env.t("extend.refused.noRoom"));
      }
      const target = env.session.host.target();
      if ("refusal" in target) {
        return refuse(target.refusal);
      }
      const given = options?.fields ?? {};
      const properties = withValues(env, kind.schema, kindName, [], given);
      if (!Array.isArray(properties)) {
        return refuse(properties.refusal);
      }
      const missing = kind.schema.fields.find((field) => field.required && field.default === undefined && !Object.hasOwn(given, field.name));
      if (missing !== undefined) {
        return refuse(env.t("extend.refused.required", { name: localized(missing.label, env.language) ?? missing.name }));
      }
      const name = options?.name;
      if (name !== undefined && typeof name !== "string") {
        return refuse(env.t("extend.refused.value", { name: "name" }));
      }
      const value: ObjectChanges = {
        ...fields,
        order: env.session.nextOrder(target.layerId),
        type: kind.tmxType,
        ...(name === undefined || name === "" ? {} : { name }),
        ...(properties.length === 0 ? {} : { properties: properties as LiveJson }),
      };
      const ref = Object.freeze({ layerId: target.layerId, id: env.session.host.newId() });
      env.session.send([{ ...ref, action: "create", value }], env.t("extend.done.placed", { kind: kindName, layer: target.name }));
      env.session.host.select(ObjectSelection.of([ref]), true);
      return Object.freeze({ ok: true, value: ref });
    },
    setProperty: (ref, name, value) => updateObject(ref, { fields: { [name]: value } }),
    updateObject,
    select: (refs) => {
      const env = read();
      const loaded = (Array.isArray(refs) ? refs : []).filter((ref) => env.content.objects(ref.layerId).has(ref.id)).map((ref) => ({ layerId: ref.layerId, id: ref.id }));
      env.session.host.select(ObjectSelection.of(loaded));
    },
    setStatus: (text) => callbacks.setStatus(typeof text === "string" && text.trim() !== "" ? text : null),
    finish: () => callbacks.finish(),
    objectsAt: (point) => {
      const env = read();
      if (typeof point !== "object" || point === null || !Number.isFinite(point.x) || !Number.isFinite(point.y)) {
        return Object.freeze([]);
      }
      return Object.freeze(
        env.session.host.hits(point).flatMap((ref) => {
          const object = env.content.objects(ref.layerId).get(ref.id);
          return object === undefined ? [] : [objectViewOf(ref.layerId, object, env.kinds)];
        }),
      );
    },
    object: (ref) => {
      const env = read();
      const object = typeof ref?.layerId === "string" ? env.content.objects(ref.layerId).get(ref.id) : undefined;
      return object === undefined ? null : objectViewOf(ref.layerId, object, env.kinds);
    },
  };
  return Object.freeze(actions);
}
