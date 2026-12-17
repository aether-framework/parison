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
 * Reading parts of one of the module's own documents stored in parts, anywhere module code runs: the hook a module's
 * provided component uses to show a document it does not have open in a view.
 *
 * @packageDocumentation
 */

import { useMemo } from "react";

import type { DocumentTypeRef } from "../contracts/module.ts";
import type { PartsRead, PartsReadRequest } from "../contracts/parts.ts";
import { HostProblemError } from "../contracts/services.ts";
import { useHostBridge } from "../host/bridge-helpers.ts";
import { useOwnDocumentProject } from "./moduleDocuments.ts";
import { readOwnParts } from "../contributions/services.ts";

/**
 * Reads the head and some parts of one of the calling module's documents of a type.
 *
 * @param documentId - the document
 * @param request - the keys, and whether to read the head
 * @returns the head and the parts in the current data version, or `null` when the document does not exist, the person
 *   may not see it, or it is not of the type; it rejects when the read fails otherwise
 *
 * @category Document
 */
export type ModulePartsRead = (documentId: string, request: PartsReadRequest) => Promise<PartsRead | null>;

/**
 * What {@link useModuleParts} gives: reading the parts of the module's own documents of a type, and listing them.
 *
 * @category Document
 */
export interface ModuleParts {
  /** Reads the head and some parts of a document. */
  readonly read: ModulePartsRead;
  /**
   * Lists the keys of a document's parts, every page of its index, sorted by key.
   *
   * @remarks
   * The index names the parts the document has, so a reader asks only for those: the object buckets of a map, say,
   * without guessing where the map has objects. Each page is one request.
   *
   * @param documentId - the document
   * @param prefix - only keys that start with it, such as `objects/`; every key when absent
   * @returns the keys, or `null` when the document does not exist, the person may not see it, or it is not of the type;
   *   it rejects when the read fails otherwise
   */
  readonly keys: (documentId: string, prefix?: string) => Promise<readonly string[] | null>;
}

/**
 * Returns functions that list and read the parts of the calling module's own documents of a type stored in parts,
 * without opening them in a view and without reading them whole.
 *
 * @remarks
 * This is how a module's code outside a view of the document, such as a component it provides for other modules'
 * views, shows a piece of a large document: a map stage reads the chunks in view. It reads exactly as a service's
 * `context.parts` does: as the person signed in, so a document they may not see answers `null` like one that does not
 * exist; at most `PART_LIMITS.maxKeysPerRead` keys at once, with those beyond the size budget listed in `omitted`.
 * The reads are not live: read again when the document's version in `useProjectWork` rises.
 *
 * The functions stay the same while the type and the project do.
 *
 * @example
 * ```tsx
 * function MapPreview({ mapId }: { readonly mapId: string }): ReactElement {
 *   const { read } = useModuleParts(MAP);
 *   const [head, setHead] = useState<unknown>(null);
 *   useEffect(() => {
 *     let live = true;
 *     void read(mapId, { keys: [], head: true }).then((answer) => {
 *       if (live) setHead(answer?.head?.content ?? null);
 *     });
 *     return () => { live = false; };
 *   }, [read, mapId]);
 *   return <MapSummary head={head} />;
 * }
 * ```
 *
 * @param type - one of the calling module's document types, stored in parts
 * @param projectId - the project, when it is not the one the code runs in
 * @returns the functions that list and read parts
 * @throws Error if called outside the host's provider, outside module code, for another module's type, or where no
 *   project is known and `projectId` is not given
 *
 * @category Document
 */
export function useModuleParts(type: DocumentTypeRef<unknown>, projectId?: string): ModuleParts {
  const bridge = useHostBridge("useModuleParts");
  const project = useOwnDocumentProject("useModuleParts", type, projectId);
  return useMemo(
    () =>
      Object.freeze({
        read: (documentId: string, request: PartsReadRequest) => readOwnParts(bridge, project, type, documentId, request),
        keys: async (documentId: string, prefix?: string): Promise<readonly string[] | null> => {
          const keys: string[] = [];
          let after: string | undefined;
          for (;;) {
            const page = await bridge.readPartIndex(project, documentId, after === undefined ? undefined : { after });
            if (page.kind !== "index") {
              if (page.problem === "gone" || page.problem === "forbidden" || page.problem === "rejected") {
                return null;
              }
              throw new HostProblemError(page.problem, page.status, `The parts of document ${documentId} could not be listed: ${page.problem} (${page.status}) ${page.message}`);
            }
            const summary = page.index.summary;
            if (summary.module !== type.module || summary.type !== type.name) {
              return null;
            }
            for (const entry of page.index.parts) {
              if (prefix === undefined || entry.key.startsWith(prefix)) {
                keys.push(entry.key);
              }
            }
            if (page.index.next === null || page.index.next === after) {
              return Object.freeze(keys);
            }
            after = page.index.next;
          }
        },
      }),
    [bridge, project, type],
  );
}
