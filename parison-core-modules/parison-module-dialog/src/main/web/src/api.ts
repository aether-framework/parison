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
 * The extension API of the Dialogs module in the browser, published as the types-only package
 * `@parison-api/core.dialog`: the stored shapes of who takes part in a conversation, of a line and of a choice, and
 * how the server describes the kinds of nodes other modules add.
 *
 * @remarks
 * The shapes are open: a property or a kind of participant this version does not name is kept and can be met in a
 * stored document. The nodes of a conversation are not part of the API, because modules add kinds of their own.
 *
 * @packageDocumentation
 */

import type { AssetRef } from "@parison/module-sdk";
import type { CharacterRef, ExpressionRef } from "@parison-api/core.npc";
import type { ConditionJson, EffectJson } from "@parison-api/core.world";

/** Who a participant is: a character, the player, or somebody who only has a name, such as a voice. */
export type WhoJson =
  | {
      /** The character. */
      readonly character: CharacterRef["character"];
    }
  | {
      /** The person who plays. */
      readonly player: true;
    }
  | {
      /** The name of somebody without a character. */
      readonly extra: string;
    };

/** Somebody who takes part in a conversation. */
export interface ParticipantJson {
  /** The id lines name the participant by. */
  readonly id: string;
  /** Who it is; a kind this version does not know comes as it is stored. */
  readonly who: WhoJson | Readonly<Record<string, unknown>>;
}

/** One line of a conversation. Its words are a text of Translation. */
export interface LineJson {
  /** The id of the participant who speaks; absent for a narrator. */
  readonly speaker?: string;
  /** The face the speaker makes. */
  readonly expression?: ExpressionRef;
  /** The recording. */
  readonly voice?: AssetRef;
}

/** An answer the player can give. Its words are a text of Translation. */
export interface AnswerJson {
  /** The id, unique in its choice. */
  readonly id: string;
  /** When the answer is offered; absent for always. */
  readonly when?: ConditionJson;
  /** What changes in the game when it is given, in order; absent for nothing. */
  readonly effects?: readonly EffectJson[];
  /** Whether it can be given only once. */
  readonly once?: boolean;
}

/** A question to the player. */
export interface ChoiceJson {
  /** The answers in the order they are offered. */
  readonly answers?: readonly AnswerJson[];
}

/** A way through a node another module adds. */
export interface OutcomeKindJson {
  /** The id nodes inside name the way by. */
  readonly id: string;
  /** What stands above the nodes inside, by language tag, always with `en`; absent when the module names none. */
  readonly title?: Readonly<Record<string, string>>;
}

/**
 * A kind of node another module adds to conversations, as `useDescribedContributions("core.dialog/nodes@1")` returns
 * it.
 *
 * @remarks
 * Texts are maps from language tag to words, always with `en`.
 */
export interface NodeKindJson {
  /** The id of the payload type, `<module id>:<name>`. */
  readonly type: string;
  /** The name people pick the kind by. */
  readonly title: Readonly<Record<string, string>>;
  /** What such a node does, as a sentence with its fields in it. */
  readonly sentence: Readonly<Record<string, string>>;
  /** The data version of the payload. */
  readonly version: number;
  /** Whether nodes can stand inside it. */
  readonly container: boolean;
  /**
   * Whether such a node may have texts people write and translate; `false` for a kind without any. Absent, as from an
   * older server, it counts as `true`.
   */
  readonly texts?: boolean;
  /** The ways such a node can go, in order; absent when it holds no nodes or the ways depend on its data. */
  readonly outcomes?: readonly OutcomeKindJson[];
  /** The fields, as a field schema of `@parison/module-sdk`. */
  readonly schema: unknown;
}
