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
 * What is open and broken, in words.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";

import { messages } from "../../messages.ts";
import { isObject } from "../../scene/document.ts";
import { inLanguage } from "../../scene/sentence.ts";
import type { PlaceProps } from "../../frame/places.ts";
import type { Hole } from "./problems.ts";

/**
 * Returns a function that asks for what is open.
 *
 * @param props - the scene and the kinds of steps
 * @returns asks for a hole, such as "Who?"
 */
export function useAsked({ scene, kinds }: Pick<PlaceProps, "scene" | "kinds">): (hole: Hole) => string {
  const t = messages.useT();
  const language = useLanguage();
  return (hole) => {
    if (hole.asks !== "field") return t(`problems.${hole.asks}`);
    const step = scene.steps.find((each) => isObject(each) && each.id === hole.step);
    const schema = kinds.get(step?.step?.$payload ?? "")?.schema;
    const fields = isObject(schema) && Array.isArray(schema.fields) ? (schema.fields as unknown[]).filter(isObject) : [];
    const label = fields.find((field) => field.id === hole.field)?.label;
    const words = isObject(label) ? { en: label.text, ...(isObject(label.translations) ? label.translations : {}) } : { en: hole.field };
    const name = inLanguage(words as Readonly<Record<string, string>>, language);
    return t("problems.whom", { field: name.replace(/[?？]$/u, "") });
  };
}
