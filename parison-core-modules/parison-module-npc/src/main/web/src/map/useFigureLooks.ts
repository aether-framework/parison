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
 * The composed looks of characters, as a map draws them: from their usual look, composed in the browser once and
 * shared by every map on the page.
 *
 * @packageDocumentation
 */

import { useAssetBitmaps, useModuleDocuments } from "@parison/module-sdk";
import { useMemo } from "react";

import type { LookJson, RigJson } from "../appearance/compose/compose.ts";
import { RIG_DOCUMENT } from "../appearance/studio/data.ts";
import type { AppearanceJson } from "../appearance/studio/model/appearance.ts";
import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";
import { CANVAS, SPRITES } from "../figure/canvas.ts";
import { planLooks, resolveLooks, rigOf, sheetsOf } from "../figure/model/sprites.ts";
import type { FigureLooks, FigureWant } from "../figure/model/sprites.ts";

/**
 * Reads the usual look of a character's own appearance.
 *
 * @param content - the character's stored content
 * @returns the look, or `undefined` without one
 */
export function lookOf(content: CharacterJson): LookJson | undefined {
  const appearance = content.values?.appearance as unknown as AppearanceJson | undefined;
  return typeof appearance === "object" && appearance !== null && "look" in appearance ? appearance.look : undefined;
}

/**
 * Composes the usual looks of characters, and says for each one without a drawable look why.
 *
 * @remarks
 * Each distinct look is composed once for the whole page, as the look studio composes it, and kept while the budget
 * allows; a map with many characters of a few looks stays cheap. A look appears once all its pictures have arrived.
 *
 * @param characters - the characters' stored contents by document id, only those to draw
 * @returns the composed looks and the reasons for the dots
 */
export function useFigureLooks(characters: ReadonlyMap<string, CharacterJson>): FigureLooks {
  const rigs = useModuleDocuments(RIG_DOCUMENT);
  const plans = useMemo(() => {
    const byId = new Map(rigs.documents.map((document) => [document.id, document]));
    const wants: FigureWant[] = [];
    for (const [character, content] of characters) {
      const look = lookOf(content);
      const rig = look === undefined ? undefined : byId.get(rigOf(look));
      wants.push({
        character,
        look,
        rig: rig !== undefined ? { key: `${rig.id}@${rig.version}`, content: rig.content as RigJson } : rigs.status === "loading" ? "loading" : undefined,
      });
    }
    return planLooks(wants);
  }, [characters, rigs]);
  const bitmaps = useAssetBitmaps(useMemo(() => sheetsOf(plans), [plans]));
  return useMemo(() => resolveLooks(plans, (ref) => bitmaps.get(ref), SPRITES, CANVAS), [plans, bitmaps]);
}
