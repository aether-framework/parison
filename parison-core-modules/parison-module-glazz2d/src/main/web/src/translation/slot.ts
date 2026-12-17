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
 * Structural copies of the shapes the Translation module documents for its context blocks, with the slot declared
 * for the SDK, so this module contributes a typed block without depending on the Translation module's package.
 *
 * @packageDocumentation
 */

import type { ComponentType } from "react";

/** The string in focus, as far as this module reads it. */
export interface EntryLike {
  /** The string's id. */
  readonly id: string;
  /** The key the game looks the string up by. */
  readonly key: string;
  /**
   * The document and text the string belongs to, for strings another module owns, such as a character's name;
   * absent for the translator's own strings and while the Translation module does not hand it over.
   */
  readonly owner?: {
    /** The owning document's id. */
    readonly document: string;
    /** The text's name in that document, such as `name`. */
    readonly slot: string;
  } | null;
}

/** What a context block's component receives. */
export interface EntryContextLike {
  /** The string in focus. */
  readonly entry: EntryLike;
  /** The language the person works in on this string, as a BCP 47 tag. */
  readonly language: string;
}

/** A block shown in the context of the string in focus. */
export interface EntryContextBlockLike {
  /**
   * Loads the component that renders the block.
   *
   * @returns the component
   */
  readonly load: () => Promise<ComponentType<EntryContextLike>>;
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    /** Blocks shown in the context of the string a translator works on, version 1. */
    "core.translation/context@1": EntryContextBlockLike;
  }
}
