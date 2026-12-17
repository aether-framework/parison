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
 * The extension API of the Cutscenes module in the browser, published as the types-only package
 * `@parison-api/core.cutscene`: how a step is stored and how the server describes a kind of step.
 *
 * @remarks
 * The shapes are open: a property this version does not name is kept and can be met in a stored scene.
 *
 * @packageDocumentation
 */

/** What a step does, as it is stored: the data of one kind of step. */
export interface StepPayloadJson {
  /** The id of the kind, `<module id>:<name>`. */
  readonly $payload: string;
  /** The data version. */
  readonly version: number;
  /** The fields of the kind. */
  readonly data?: unknown;
}

/** A step of a scene. The steps are in one list, in the order in which they happen. */
export interface SceneStepJson {
  /**
   * The id, unique in its scene. It stays the same for the whole life of the step. It has 1 to 36 lower-case letters,
   * digits, underscores and hyphens and starts with a letter or a digit; a new one comes from `stableId()` of
   * `@parison/module-sdk`, so that two people who are offline never pick the same.
   */
  readonly id: string;
  /** The way through another step it lies in; absent at the top of the scene. */
  readonly in?: {
    /** The id of the step that holds it. */
    readonly step: string;
    /** The way through that step: the id of an answer, `then`, `else` or `inside`. */
    readonly outcome: string;
  };
  /** What somebody noted beside it. */
  readonly note?: string;
  /** What it does. */
  readonly step?: StepPayloadJson;
  /** What else is stored with it. */
  readonly [field: string]: unknown;
}

/** How long a step takes, as its kind says it. */
export interface StepLengthJson {
  /** Where the length comes from: `instant`, `millis`, `field`, `way`, `until-player` or `unknown`. */
  readonly kind: string;
  /** The milliseconds of a kind that always takes the same time. */
  readonly millis?: number;
  /** The fields the length comes from: the one with the milliseconds, or who goes where at what pace. */
  readonly fields?: readonly string[];
  /** The text that says how long the player reads. */
  readonly slot?: string;
}

/**
 * A kind of step, as `useDescribedContributions("core.cutscene/steps@1")` returns those of other modules.
 *
 * @remarks
 * Texts are maps from language tag to words, always with `en`.
 */
export interface StepKindJson {
  /** The id of the kind, `<module id>:<name>`. */
  readonly type: string;
  /** The data version a new step is stored with. */
  readonly version: number;
  /** The name people pick the kind by. */
  readonly title: Readonly<Record<string, string>>;
  /** What such a step does, as a sentence with its fields in braces. */
  readonly sentence: Readonly<Record<string, string>>;
  /** Whether steps can lie inside it. */
  readonly container: boolean;
  /** The fields, as a field schema of `@parison/module-sdk`. */
  readonly schema: unknown;
  /** How long it takes. */
  readonly length: StepLengthJson;
}
