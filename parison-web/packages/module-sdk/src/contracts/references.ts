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
 * The shapes of "used in" for any reference kind a module declares, as `useReferenceUses` reads them.
 *
 * @packageDocumentation
 */

/**
 * The longest reference kind and the longest target the server indexes, in characters.
 *
 * @category Assets
 */
export const REFERENCE_MAX_LENGTH = 255;

/**
 * The most layers one question about the uses of layers names.
 *
 * @category Assets
 */
export const LAYER_USES_MAX = 100;

/**
 * A document that holds a reference, one the person sees.
 *
 * @category Assets
 */
export interface ReferenceUser {
  /** The document id; open it with `openDocument` from the editor context. */
  readonly id: string;
  /** Its module id. */
  readonly module: string;
  /** Its document type. */
  readonly type: string;
  /** Its name. */
  readonly name: string;
  /** The folder names from the top down, joined by " › "; empty at the top. */
  readonly location: string;
}

/**
 * The answer the host gives about the uses of one target.
 *
 * @category Assets
 */
export interface ReferenceUsesAnswer {
  /**
   * Whether any document the person sees refers to the target; any document at all for the core's kind `asset` and for
   * a document that the kind keeps from being deleted and that the person could delete otherwise.
   */
  readonly inUse: boolean;
  /** The documents the person sees that refer to it, each once, ordered by name. */
  readonly documents: readonly ReferenceUser[];
  /** Whether a deleted document that an undo may still bring back refers to it. */
  readonly inTrash: boolean;
}

/**
 * Where a target of a declared reference kind is used, as `useReferenceUses` returns it.
 *
 * @remarks
 * - `loading`: the server has not answered yet.
 * - `ready`: the answer. For a module's own kind the core cannot judge who may see a target, so only documents the
 *   person sees count: a target only hidden documents use reads as unused, exactly like a target nothing uses. The
 *   exception is a document the person could delete if the references of this kind (`heldBy` of its type) did not keep
 *   it: then hidden documents make it used too, and `documents` may be empty although `inUse` is `true`.
 * - `unknown-kind`: no installed module declares the kind.
 * - `failed`: the server could not be reached or refused; read again when the kind or the target changes or the
 *   component mounts anew.
 *
 * @category Assets
 */
export type ReferenceUses =
  | {
      /** The uses are on their way. */
      readonly status: "loading";
    }
  | ({
      /** The answer is there. */
      readonly status: "ready";
    } & ReferenceUsesAnswer)
  | {
      /** No installed module declares the kind. */
      readonly status: "unknown-kind";
    }
  | {
      /** The uses could not be read. */
      readonly status: "failed";
    };
