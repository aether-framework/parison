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
 * The shapes of what modules contribute on the server to the extension points another module describes for the
 * browser, as `useDescribedContributions` reads them.
 *
 * @packageDocumentation
 */

/**
 * One module's contribution to a described extension point, as the owning module describes it for the browser.
 *
 * @typeParam T - the description's type, as the owning module documents it with the point
 * @category Contributions
 */
export interface DescribedContribution<T = unknown> {
  /** The id of the contributing module, such as `acme.npc`. */
  readonly contributor: string;
  /** What the owning module tells the browser about the contribution: JSON whose form the owner documents. */
  readonly data: T;
}

/**
 * The contributions to a described extension point, as `useDescribedContributions` returns them.
 *
 * @remarks
 * - `loading`: the server has not answered yet.
 * - `ready`: the contributions of the modules enabled in the project, ordered by contributor id; empty when nobody
 *   contributes, when the owning module is not enabled in the project, or when the host cannot read described points.
 * - `unknown-point`: no installed, active module declares a described point of this id.
 * - `failed`: the server could not be reached or refused; read again when a component mounts after every component
 *   that showed the failure unmounted, or when the project's modules change.
 *
 * @typeParam T - the description's type
 * @category Contributions
 */
export type DescribedContributions<T = unknown> =
  | {
      /** The contributions are on their way. */
      readonly status: "loading";
    }
  | {
      /** The answer is there. */
      readonly status: "ready";
      /** The contributions, ordered by contributor id. */
      readonly items: readonly DescribedContribution<T>[];
    }
  | {
      /** No installed, active module declares a described point of this id. */
      readonly status: "unknown-point";
    }
  | {
      /** The contributions could not be read. */
      readonly status: "failed";
    };
