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
 * "Used in" for any reference kind a module declares: which documents refer to a location on a map, a character or
 * anything else a module lets others point at.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useState } from "react";

import { LAYER_USES_MAX, REFERENCE_MAX_LENGTH, type ReferenceUses, type ReferenceUsesAnswer } from "../contracts/references.ts";
import { useScopeProject } from "../contributions/extensions.ts";
import { useHostBridge } from "../host/bridge-helpers.ts";

/** The uses while they are on their way. */
const USES_LOADING: ReferenceUses = Object.freeze({ status: "loading" });

/** The uses of a target no stored reference can name. */
const USES_NONE: ReferenceUses = Object.freeze({ status: "ready", inUse: false, documents: Object.freeze([]), inTrash: false });

/** The uses of a kind no installed module declares. */
const USES_UNKNOWN_KIND: ReferenceUses = Object.freeze({ status: "unknown-kind" });

/** The uses that could not be read. */
const USES_FAILED: ReferenceUses = Object.freeze({ status: "failed" });

/**
 * Tells whether a text is a kind or a target the server indexes.
 *
 * @param text - the text
 * @returns `true` for 1 to {@link REFERENCE_MAX_LENGTH} characters that are not all white space
 */
function indexable(text: string): boolean {
  return text.length <= REFERENCE_MAX_LENGTH && text.trim() !== "";
}

/**
 * Returns which documents the person sees refer to a target of a declared reference kind, such as the documents that
 * point at one location of a map.
 *
 * @remarks
 * The kind is one a module declares on the server, `<module id>/<name>`, such as `core.map/location`; the target is
 * the text its codec indexes, such as `<map id>#<object id>`. For files use `useAssetUses`, which also tells whether
 * the file exists.
 *
 * Read when the component mounts and again when the kind or the target changes. A `null` target, and a blank one or
 * one over 255 characters, which no stored reference can name, answer `ready` and unused without asking the server.
 * For a module's own kind only documents the person sees count: a target only hidden documents use reads as unused.
 * A host without a reference index answers `failed`.
 *
 * @example
 * ```tsx
 * const uses = useReferenceUses("core.map/location", `${spot.map.document}#${spot.object}`);
 * if (uses.status === "ready" && uses.inUse) {
 *   return <p>{t("usedIn", { names: uses.documents.map((document) => document.name).join(", ") })}</p>;
 * }
 * ```
 *
 * @param kind - the reference kind, 1 to 255 characters, not blank
 * @param target - the target, or `null` for none
 * @returns the uses
 * @throws Error if the kind is blank or longer than 255 characters, or the component works in no project
 * @category Assets
 */
export function useReferenceUses(kind: string, target: string | null): ReferenceUses {
  if (typeof kind !== "string" || !indexable(kind)) {
    throw new Error(`useReferenceUses: ${JSON.stringify(kind) ?? String(kind)} is no reference kind such as core.map/location`);
  }
  const bridge = useHostBridge("useReferenceUses");
  const projectId = useScopeProject("useReferenceUses");
  const asks = target !== null && indexable(target);
  const key = asks ? `${projectId}\u0000${kind}\u0000${target}` : null;
  const [answer, setAnswer] = useState<{ readonly key: string; readonly uses: ReferenceUses } | null>(null);
  useEffect(() => {
    if (key === null || target === null) {
      return undefined;
    }
    const read = bridge.readReferenceUses;
    if (typeof read !== "function") {
      return undefined;
    }
    const controller = new AbortController();
    let request: Promise<unknown>;
    try {
      request = read.call(bridge, projectId, kind, target, controller.signal).then((uses) => {
        if (!controller.signal.aborted) {
          setAnswer({
            key,
            uses: uses === null
              ? USES_UNKNOWN_KIND
              : Object.freeze({
                  status: "ready",
                  inUse: uses.inUse,
                  documents: Object.freeze(uses.documents.map((document) => Object.freeze({ ...document }))),
                  inTrash: uses.inTrash,
                }),
          });
        }
      });
    } catch (error) {
      request = Promise.reject(error);
    }
    request.catch(() => {
      if (!controller.signal.aborted) {
        setAnswer({ key, uses: USES_FAILED });
      }
    });
    return () => controller.abort();
  }, [bridge, projectId, kind, target, key]);
  if (key === null) {
    return USES_NONE;
  }
  if (typeof bridge.readReferenceUses !== "function") {
    return USES_FAILED;
  }
  return answer?.key === key ? answer.uses : USES_LOADING;
}

/**
 * Returns a reader that tells which documents use the objects of some layers, to name them before a person deletes
 * the layers.
 *
 * @remarks
 * The answer follows the rule the server applies when the layers are deleted: an object is in use while a document the
 * person sees refers to it with the reference kind that guards the object kind (`DocumentParts.withGuard`), and
 * references held by objects of the same layers do not count, since they go along. An object kind without a guard is
 * never in use. The reader asks the server on every call; it answers `null` when the uses cannot be read, and the
 * server still refuses to delete a layer in use.
 *
 * @example
 * ```ts
 * const layerUses = useLayerUses();
 * const uses = await layerUses(mapId, "objects", [layerId]);
 * if (uses?.inUse) {
 *   show(uses.documents.map((document) => document.name));
 * }
 * ```
 *
 * @returns the reader: the document, the object kind's name and the layer ids, at most {@link LAYER_USES_MAX}; its
 *   identity is stable while the project stays
 * @throws Error if the component works in no project
 * @category Assets
 */
export function useLayerUses(): (documentId: string, kind: string, layers: readonly string[]) => Promise<ReferenceUsesAnswer | null> {
  const bridge = useHostBridge("useLayerUses");
  const projectId = useScopeProject("useLayerUses");
  return useCallback(
    async (documentId: string, kind: string, layers: readonly string[]) => {
      if (layers.length === 0) {
        return { inUse: false, documents: [], inTrash: false };
      }
      if (typeof bridge.readLayerUses !== "function" || layers.length > LAYER_USES_MAX) {
        return null;
      }
      try {
        return await bridge.readLayerUses(projectId, documentId, kind, layers);
      } catch {
        return null;
      }
    },
    [bridge, projectId],
  );
}
