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
 * The words of the open scene: Translation keeps them in rows that belong to the scene, and the module's own action
 * writes them.
 *
 * @packageDocumentation
 */

import { actionRef, ProvidedOutlet, stableId, useAction, useCurrentUser, useDraft, useEditorContext } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import type { OwnedTextsSource, OwnedTextsStored, OwnedTextsWrite } from "@parison-api/core.translation";
import { useCallback, useEffect, useLayoutEffect, useMemo, useState, useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import type { SceneContent } from "../scene/document.ts";
import { pageBackup } from "./backup.ts";
import type { TextBackup } from "./backup.ts";
import { HandleTexts } from "./handleTexts.ts";
import { KeptFields } from "./keptFields.ts";
import type { SceneText, SceneTexts, TextRow } from "./sceneTexts.ts";

/** A text as the module's action takes it. */
export interface SentText {
  /** Its name, such as `step.4f.text`. */
  readonly name: string;
  /** The words. */
  readonly text: string;
  /** The words the person saw when they began to type; the server writes over no others. */
  readonly shown: string;
  /** Where the words were copied from, so that their translations come along; absent for typed ones. */
  readonly copied?: TextRow;
}

/** What the module's action answers: the texts as the server has them now. */
export interface StoredAnswer {
  /** The texts, with the row each stands in. */
  readonly texts: readonly { readonly name: string; readonly string: TextRow; readonly text: string }[];
}

/** Stores texts of a scene in Translation. */
export const WRITE_TEXTS = actionRef<{ readonly scene: string; readonly texts: readonly SentText[] }, StoredAnswer>("core.cutscene.write_texts", 1);

/** The typing of fields whose place went away, beside the texts of their scene. */
const KEPT = new WeakMap<SceneTexts, KeptFields>();

/** The name of this page: the time it was opened, and a number for two opened at once. */
const PAGE = `${String(Date.now())}-${stableId()}`;

/**
 * Returns the browser's storage for typing whose place went away.
 *
 * @param start - what the names in the storage start with: the person and the scene
 * @returns the backup, or `null` where the browser keeps nothing
 */
function backupOf(start: string): TextBackup | null {
  try {
    const storage = globalThis.localStorage as Storage | undefined;
    return storage === undefined ? null : pageBackup(storage, start, PAGE);
  } catch {
    return null;
  }
}

/**
 * Returns the typing of a scene's fields whose place somebody else took away: names and notes.
 *
 * @param texts - the words of the scene
 * @returns it, the same object for the same texts
 */
export function keptOf(texts: SceneTexts): KeptFields {
  let kept = KEPT.get(texts);
  if (kept === undefined) {
    kept = new KeptFields();
    KEPT.set(texts, kept);
  }
  return kept;
}

/**
 * Says to the texts that Translation is missing, for as long as it is shown.
 *
 * @param props - the texts
 * @returns nothing
 */
function Missing({ texts }: { readonly texts: HandleTexts }): null {
  useEffect(() => {
    texts.setAbsent(true);
    return () => texts.setAbsent(false);
  }, [texts]);
  return null;
}

/** The words of the open scene. */
export interface SceneWords {
  /** The texts, the same object for as long as the scene is open. */
  readonly texts: SceneTexts;
  /**
   * What sends the texts and asks about lines somebody else deleted while the person wrote in them. Render it once,
   * above the lines, for as long as the scene is open.
   */
  readonly outlet: ReactElement;
}

/**
 * Returns the words of the open scene.
 *
 * @param document - the scene's document
 * @param label - names the line or the answer of a text, already translated
 * @returns the texts and what keeps them
 */
export function useSceneTexts(document: DocumentHandle<SceneContent>, label: (name: string) => string): SceneWords {
  const { username } = useCurrentUser();
  const { project, document: open } = useEditorContext();
  const [texts] = useState(() => {
    const made = new HandleTexts(label, backupOf(`parison.cutscene.early:${username}:${project.id}:${open.id}:`));
    const older = backupOf(`parison.cutscene.words:${username}:${project.id}:${open.id}:`);
    KEPT.set(made, new KeptFields(backupOf(`parison.cutscene.lost:${username}:${project.id}:${open.id}:`), older));
    return made;
  });
  useLayoutEffect(() => texts.relabel(label), [texts, label]);
  // First words that wait for Translation are stored nowhere yet: the page says so and asks before it closes.
  const early = useSyncExternalStore(texts.subscribe, texts.waiting);
  useDraft("cutscene:early-texts", early ? { flush: () => (texts.waiting() ? false : undefined) } : null);
  const { run } = useAction(WRITE_TEXTS);
  const { flush } = document;
  const source = useMemo<OwnedTextsSource>(
    () => ({
      document,
      write: async ({ document: scene, texts: typed }: OwnedTextsWrite): Promise<OwnedTextsStored> => {
        // The server learns of a new step before its words; words without their step are stored all the same.
        await flush().catch(() => undefined);
        const sent = typed.map(({ name, text, shown, copyOf }): SentText => ({ name, text, shown, ...(copyOf === undefined ? {} : { copied: { table: { document: copyOf.table }, entry: copyOf.entry } }) }));
        const answer = await run({ scene, texts: sent });
        return { strings: answer.texts.map(({ name, text }) => ({ slot: name, text })) };
      },
    }),
    [document, flush, run],
  );
  const outlet = <ProvidedOutlet slot="core.translation/owned-texts@1" props={{ texts: source, onTexts: texts.connect }} absent={<Missing texts={texts} />} fallback={<Missing texts={texts} />} />;
  return { texts, outlet };
}

/**
 * Follows one text.
 *
 * @param texts - the words of the scene
 * @param name - the name of the text
 * @returns the text
 */
export function useText(texts: SceneTexts, name: string): SceneText {
  return useSyncExternalStore(
    texts.subscribe,
    useCallback(() => texts.read(name), [texts, name]),
  );
}
