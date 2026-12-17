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
 * What starts a scene: what is stored of it and how it changes.
 *
 * @packageDocumentation
 */

import { edit } from "../edit/edit.ts";
import type { SceneEdit } from "../edit/edit.ts";
import { changeSetting } from "../edit/scene.ts";
import { without } from "../edit/without.ts";
import { isObject } from "../scene/document.ts";
import type { SceneContent } from "../scene/document.ts";

/** The ways a scene starts that the editor knows, in the order people choose from. */
export const TRIGGERS = ["enter", "arrive", "talk", "after", "named"] as const;

/** One of the ways a scene starts. */
export type TriggerKind = (typeof TRIGGERS)[number];

/** The field that says what exactly a way to start waits for. */
const DETAIL = { enter: "place", talk: "who", after: "scene" } as const;

/** What starts a scene, as it is stored. */
export interface TriggerJson {
  /** The way it starts; one the editor does not know is kept. */
  readonly kind: string;
  /** Where somebody has to arrive. */
  readonly place?: unknown;
  /** Who is talked to, by the id in the cast. */
  readonly who?: unknown;
  /** The scene before it. */
  readonly scene?: unknown;
  /** What has to hold as well. */
  readonly when?: unknown;
  /** Whether it starts only once in a game. */
  readonly once?: unknown;
}

/**
 * Returns what starts a scene.
 *
 * @param scene - the scene
 * @returns what starts it, or `null` while nobody decided
 */
export function triggerOf(scene: SceneContent): TriggerJson | null {
  const { trigger } = scene as SceneContent & { readonly trigger?: unknown };
  return isObject(trigger) && typeof trigger.kind === "string" ? (trigger as unknown as TriggerJson) : null;
}

/**
 * Tells whether the editor knows a way to start.
 *
 * @param kind - the way
 * @returns whether it does
 */
export function isTriggerKind(kind: unknown): kind is TriggerKind {
  return TRIGGERS.includes(kind as TriggerKind);
}

/**
 * Returns the field a way to start still needs.
 *
 * @param trigger - what starts the scene
 * @returns the name of the empty field, or `null` when nothing is open
 */
export function openIn(trigger: TriggerJson): "place" | "who" | "scene" | null {
  const field = isTriggerKind(trigger.kind) && trigger.kind in DETAIL ? DETAIL[trigger.kind as keyof typeof DETAIL] : undefined;
  return field === undefined || trigger[field] !== undefined ? null : field;
}

/**
 * Chooses the way a scene starts. Under which condition and whether only once stays; what only the old way needed goes.
 *
 * @param kind - the way, or `null` for not decided yet
 * @returns the edit
 */
export function chooseTrigger(kind: TriggerKind | null): SceneEdit {
  return edit({ name: "trigger" }, (scene) => {
    const now = triggerOf(scene);
    if ((now?.kind ?? null) === kind) return "nothing";
    const next = kind === null ? undefined : { ...(now === null ? {} : without(now, "place", "who", "scene")), kind };
    return changeSetting("trigger", next).apply(scene);
  });
}

/**
 * Changes one thing about what starts a scene.
 *
 * @param kind - the way to start the form shows
 * @param field - the field
 * @param value - the value; `undefined` takes it away
 * @returns the edit; refused when somebody chose another way meanwhile, so a value never lands in one it was not meant
 *   for
 */
export function changeTrigger(kind: string, field: "place" | "who" | "scene" | "when" | "once", value: unknown): SceneEdit {
  return edit({ name: "trigger", coalesce: `trigger.${field}` }, (scene) => {
    const now = triggerOf(scene);
    if (now?.kind !== kind) return "changed";
    if (JSON.stringify(now[field]) === JSON.stringify(value)) return "nothing";
    return changeSetting("trigger", value === undefined ? without(now, field) : { ...now, [field]: value }).apply(scene);
  });
}
