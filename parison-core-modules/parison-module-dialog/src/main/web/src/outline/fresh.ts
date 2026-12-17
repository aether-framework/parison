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
 * New parts of a conversation, each complete from the start.
 *
 * @packageDocumentation
 */

import type { NodeKindJson } from "../api.ts";
import type { NodeJson } from "../script/document.ts";

/** What a person can add. */
export type Addition =
  | { readonly is: "line" | "choice" | "if" | "change" | "end" }
  | { readonly is: "jump"; readonly target: string }
  | { readonly is: "call"; readonly scene: string }
  | { readonly is: "added"; readonly kind: NodeKindJson };

/**
 * Makes a new part.
 *
 * @param what - what it is
 * @param ids - makes a new id, from `stableId()`
 * @param speaker - who speaks, for a line
 * @returns the part, without a place
 */
export function freshNode(what: Addition, ids: () => string, speaker?: string): NodeJson {
  const id = ids();
  const body = ((): Readonly<Record<string, unknown>> => {
    switch (what.is) {
      case "line":
        return { kind: "line", line: speaker === undefined ? {} : { speaker } };
      case "choice":
        return { kind: "choice", choice: { answers: [{ id: ids() }, { id: ids() }] } };
      case "if":
        return { kind: "if", when: { all: [] } };
      case "change":
        return { kind: "change", effects: [] };
      case "jump":
        return { kind: "jump", target: what.target };
      case "call":
        return { kind: "call", scene: { document: what.scene }, waits: true };
      case "end":
        return { kind: "end" };
      case "added":
        return { kind: "contributed", payload: { $payload: what.kind.type, version: what.kind.version, data: {} } };
    }
  })();
  return { id, ...body } as NodeJson;
}
