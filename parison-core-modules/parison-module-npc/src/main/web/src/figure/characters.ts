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
 * Answers the characters and their figures from the module's documents and the project's images: what each character
 * inherits is resolved first, then its look is composed as the look studio and the map compose it.
 *
 * @packageDocumentation
 */

import { documentType } from "@parison/module-sdk";
import type { Loadable, ServiceContext } from "@parison/module-sdk";

import type { AssetRefJson, RigJson } from "../appearance/compose/compose.ts";
import type { AppearanceJson } from "../appearance/studio/model/appearance.ts";
import { previewLook } from "../appearance/studio/model/preview.ts";
import { resolve } from "../editor/inherit/model/inheritance.ts";
import type { CharacterJson, Resolution } from "../editor/inherit/model/inheritance.ts";
import { parseRig } from "../rig/document.ts";
import { faceOf } from "../service/characters.ts";
import type { CastJson } from "../service/documents.ts";
import { repairCharacter } from "../service/repair.ts";
import { stringRef } from "../service/texts.ts";

import { figureOf, withoutPicture } from "./model/figure.ts";
import { planLooks, resolveLooks, rigOf, sheetsOf } from "./model/sprites.ts";
import type { FigureMiss, SheetState, SpriteCache, SpriteIo } from "./model/sprites.ts";
import { DocumentSource, LOADING, UNREADABLE } from "./source.ts";
import type { Parsed, Stored } from "./source.ts";
import type { CharacterExpression, CharacterInfo, CharactersService, Figure, FigureGap } from "./types.ts";

/** The gap a figure reports for each reason a look could not be composed; the others are answers of their own. */
const GAPS: Readonly<Partial<Record<FigureMiss, FigureGap>>> = { noMotion: "animation", noPictures: "pictures", noCanvas: "canvas" };

/**
 * The least time between two reads of every document, in milliseconds: the project also tells of changes to other
 * modules' documents, such as each save of a map, and does not say which document changed.
 */
const REST = 2_000;

/** An answer kept until something changes. */
interface Kept<T> {
  /** The count of changes it was made at. */
  readonly at: number;
  /** What it was made of; an answer made of the same stays the same object. */
  readonly basis: readonly unknown[];
  /** The answer. */
  readonly answer: Loadable<T>;
}

/** An answer with what it was made of. */
type Made<T> = Omit<Kept<T>, "at">;

/**
 * Parses a document without throwing, so a damaged one stays apart from a missing one.
 *
 * @param parse - reads the content of an object
 * @returns the parser
 */
function parsed<T>(parse: (content: unknown) => T): (content: unknown) => Parsed<T> {
  return (content) => {
    if (typeof content !== "object" || content === null || Array.isArray(content)) return { content: null };
    try {
      return { content: parse(content) };
    } catch {
      return { content: null };
    }
  };
}

/**
 * Wraps what stands in for an answer that is not there yet.
 *
 * @param answer - the answer
 * @returns it, made of nothing
 */
function bare<T>(answer: Loadable<T>): Made<T> {
  return { basis: [], answer };
}

/**
 * Creates the answers for one project.
 *
 * @param context - the service's context
 * @param cache - the composed sheets
 * @param io - reads and draws pixels
 * @param rest - the least time between two reads of every document, in milliseconds
 * @returns the service
 */
export function charactersOf(context: ServiceContext, cache: SpriteCache, io: SpriteIo<ImageBitmap>, rest: number = REST): CharactersService {
  const listeners = new Set<() => void>();
  let changes = 0;
  let stops: readonly (() => void)[] = [];
  let left = false;
  const keepers: Map<string, unknown>[] = [];

  const changed = (): void => {
    changes += 1;
    for (const listener of [...listeners]) {
      try {
        listener();
      } catch (error) {
        // One listener's mistake reaches the browser's error log, not the other listeners.
        reportError(error);
      }
    }
  };
  const source = <T>(name: string, parse: (content: unknown) => T): DocumentSource<T> =>
    new DocumentSource(context, documentType<Parsed<T>>(context.moduleId, name, { parse: parsed(parse) }), changed, rest);
  const characters = source("character", repairCharacter);
  const archetypes = source("archetype", repairCharacter);
  const rigs = source<RigJson>("rig", parseRig);
  const casts = source("cast", (content) => content as CastJson);
  const sources = [characters, archetypes, rigs, casts];
  const catchUp = (): void => {
    for (const each of sources) each.catchUp();
  };

  /** Reads again what was read while somebody listened and nobody did since. */
  const wake = (): void => {
    if (!left) return;
    left = false;
    catchUp();
  };

  /**
   * Keeps answers by key: the same object until something changes, and after a change too when it is made of the same.
   *
   * @param make - makes an answer
   * @returns the keeper
   */
  const keep = <T>(make: (key: string) => Made<T>): ((key: string) => Loadable<T>) => {
    const kept = new Map<string, Kept<T>>();
    keepers.push(kept);
    return (key) => {
      wake();
      const before = kept.get(key);
      if (before?.at === changes) return before.answer;
      let made: Made<T>;
      try {
        made = make(key);
      } catch {
        // Content that parses but has not the shape of its type.
        made = bare<T>(UNREADABLE);
      }
      const same = before !== undefined && before.answer.state === made.answer.state
        && before.basis.length === made.basis.length && before.basis.every((each, index) => each === made.basis[index]);
      // A change on its way leaves what is ready in place, so nothing flickers while it loads.
      const stays = before !== undefined && (made.answer.state === "loading" ? before.answer.state === "ready" : same && made.answer.state === "ready");
      const next = { ...(stays ? before : made), at: changes };
      kept.set(key, next);
      return next.answer;
    };
  };

  /**
   * Resolves what a character inherits.
   *
   * @param id - the character
   * @param content - its content
   * @returns its values, and what became of the archetype where its chain breaks, or `null` for a whole chain
   */
  const inherited = (id: string, content: CharacterJson): { readonly values: Resolution["values"]; readonly broken: Loadable<unknown> | null } => {
    let broken: Loadable<unknown> | null = null;
    const { values } = resolve(id, content, (archetype) => {
      const found = archetypes.get(archetype);
      if (found.state === "ready") return found.value.content;
      broken = found;
      return undefined;
    });
    return { values, broken };
  };

  const info = keep<CharacterInfo>((id) => {
    const found = characters.get(id);
    if (found.state !== "ready") return bare(found);
    const cast = casts.list();
    const { values, broken } = inherited(id, found.value.content);
    if (cast.state === "loading" || broken?.state === "loading") return bare(LOADING);
    const value = infoOf(found.value, values, cast.state === "ready" ? (cast.value[0]?.content ?? {}) : {});
    return { basis: [JSON.stringify(value)], answer: Object.freeze({ state: "ready", value }) };
  });

  const list = keep<readonly CharacterInfo[]>(() => {
    const found = characters.list();
    if (found.state !== "ready") return bare(found);
    const infos = found.value.map((each) => info(each.id));
    if (infos.some((each) => each.state === "loading")) return bare(LOADING);
    const value = infos.flatMap((each) => (each.state === "ready" ? [each.value] : []));
    return { basis: value, answer: Object.freeze({ state: "ready", value: Object.freeze(value) }) };
  });

  const figure = keep<Figure>((key) => {
    const [id, asked] = JSON.parse(key) as [string, string | null];
    const gap = (why: FigureGap, outfit: string | null): Made<Figure> => ({ basis: [why, outfit], answer: Object.freeze({ state: "ready", value: withoutPicture(why, outfit) }) });
    const found = characters.get(id);
    if (found.state !== "ready") return bare(found);
    const { values, broken } = inherited(id, found.value.content);
    const appearance = values.appearance as unknown as AppearanceJson | undefined;
    if (appearance?.look === undefined) {
      // The look may stand in the archetype that could not be read.
      return broken === null || broken.state === "missing" || broken.state === "ready" ? gap("look", null) : bare(broken);
    }
    const outfit = appearance.variants?.some((each) => each.id === asked) ? asked : null;
    const look = previewLook(appearance, outfit);
    const rig = rigs.get(rigOf(look));
    if (rig.state !== "ready") return rig.state === "missing" ? gap("rig", outfit) : bare(rig);
    const plans = planLooks([{ character: id, look, rig: { key: rig.value.key, content: rig.value.content } }]);
    const sheets = new Map(sheetsOf(plans).map((ref) => [sheetKey(ref), context.assets.bitmap(ref)]));
    const states = [...sheets.values()];
    for (const state of ["unreadable", "failed", "loading"] as const) {
      const first = states.find((each) => each.state === state);
      if (first !== undefined && first.state !== "ready") return bare(first);
    }
    if (states.some((each) => each.state === "missing")) return gap("pictures", outfit);
    const drawn = resolveLooks(plans, (ref) => sheetState(sheets.get(sheetKey(ref))), cache, io);
    const composed = drawn.looks.get(id);
    if (composed === undefined) return gap(GAPS[drawn.misses.get(id) ?? "noPictures"] ?? "pictures", outfit);
    return { basis: [composed.image, composed.rig, outfit], answer: Object.freeze({ state: "ready", value: figureOf(composed, outfit) }) };
  });

  return {
    list: () => list(""),
    get: (character) => info(character),
    figure: (character, choice) => figure(JSON.stringify([character, choice?.outfit ?? null])),
    subscribe: (listener) => {
      // Each subscription is its own, also when one function listens twice.
      const entry = (): void => listener();
      if (listeners.size === 0) {
        stops = [context.subscribe(() => sources.forEach((each) => each.refresh())), context.assets.subscribe(changed)];
        catchUp();
        left = false;
      }
      listeners.add(entry);
      return () => {
        if (!listeners.delete(entry) || listeners.size > 0) return;
        for (const stop of stops) stop();
        // Nobody shows them any more, so the pictures are let go.
        for (const kept of keepers) kept.clear();
        left = true;
      };
    },
  };
}

/**
 * Describes a character for other modules.
 *
 * @param document - its document
 * @param values - its values, inherited ones included
 * @param cast - the cast
 * @returns the description
 */
function infoOf(document: Stored<CharacterJson>, values: Resolution["values"], cast: CastJson): CharacterInfo {
  const portraits = (typeof values.portraits === "object" && values.portraits !== null ? values.portraits : {}) as Readonly<Record<string, unknown>>;
  const expression = (id: string, name: string | null): CharacterExpression => ({ id, name, portrait: Object.hasOwn(portraits, id) ? faceOf({ [id]: portraits[id] }, {}) : null });
  const listed = (cast.expressions ?? []).map((each) => expression(each.id, each.name));
  const others = Object.keys(portraits).filter((id) => !listed.some((each) => each.id === id)).map((id) => expression(id, null));
  const appearance = values.appearance as unknown as AppearanceJson | undefined;
  return Object.freeze({
    id: document.id,
    name: document.name.trim(),
    nameText: stringRef(values.name),
    face: faceOf(portraits, cast),
    expressions: Object.freeze([...listed, ...others]),
    outfits: Object.freeze((appearance?.variants ?? []).map(({ id, name }) => ({ id, name }))),
  });
}

/**
 * Names an image as a look draws from it.
 *
 * @param ref - the reference
 * @returns its key
 */
function sheetKey(ref: AssetRefJson): string {
  return `${ref.asset}@${String(ref.revision ?? "")}`;
}

/**
 * Reads an image's answer as the composition takes it.
 *
 * @param found - the answer
 * @returns the state
 */
function sheetState(found: ReturnType<ServiceContext["assets"]["bitmap"]> | undefined): SheetState<ImageBitmap> {
  return found?.state === "ready" ? { status: "available", bitmap: found.value.bitmap, revision: found.value.revision } : { status: "loading" };
}
