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
 * The part of the World module's shared clock (`core.world/clock@1`) this module reads, declared for the SDK so
 * `useService` is typed. The preview only reads the clock; it never sets it.
 *
 * @packageDocumentation
 */

/** A moment of the clock, as far as the preview reads it. */
export interface MomentLike {
  /** The moment. */
  readonly time: {
    /** The game day, counted from 0. */
    readonly day: number;
    /** The minute since the day's midnight, 0 to 2879. */
    readonly minute: number;
  };
  /** Whether the clock runs. */
  readonly playing: boolean;
  /** How many game minutes pass in a second while it runs. */
  readonly speed: number;
  /** Chosen values of situation inputs such as the weather, by input id `<module>/<name>`. */
  readonly inputs: Readonly<Record<string, string>>;
}

/** The project's shared clock, as far as the preview reads it. */
export interface ClockLike {
  /**
   * Returns the moment now; the same object until it changes.
   *
   * @returns the moment
   */
  readonly moment: () => MomentLike;
  /**
   * Listens for every change of the moment.
   *
   * @param listener - called after a change
   * @returns stops listening
   */
  readonly subscribe: (listener: () => void) => () => void;
}

declare module "@parison/module-sdk" {
  interface ServiceTypes {
    /** The project's shared clock, version 1. */
    "core.world/clock@1": ClockLike;
  }
}
