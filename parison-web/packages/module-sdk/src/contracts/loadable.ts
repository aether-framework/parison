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
 * The shape of something a view reads while it may still be on its way, missing or out of reach.
 *
 * @packageDocumentation
 */

/**
 * Where something a view asks for stands, read in a render without waiting.
 *
 * @remarks
 * - `loading`: it is on its way.
 * - `missing`: it does not exist or the person does not see it; the two are one state on purpose, so nothing tells
 *   whether something hidden exists.
 * - `unreadable`: it exists, but it is nothing this page can show: a file of another kind than asked for, damaged
 *   content, or content of a newer version.
 * - `ready`: here it is.
 * - `failed`: it could not be read, as on a lost connection. Nothing is known about it, so never treat it as missing;
 *   `retry` asks again.
 *
 * @example
 * ```tsx
 * const waltz = useAssetSound(step.file);
 * if (waltz.state === "missing") return <p>{t("soundMissing")}</p>;
 * if (waltz.state === "failed") return <Button onClick={waltz.retry}>{t("tryAgain")}</Button>;
 * ```
 *
 * @typeParam T - what it is once it is ready
 * @category Contributions
 */
export type Loadable<T> =
  | {
      /** On its way, not there, or nothing this page can show. */
      readonly state: "loading" | "missing" | "unreadable";
    }
  | {
      /** Here it is. */
      readonly state: "ready";
      /** The value; the same object as long as nothing changed. */
      readonly value: T;
    }
  | {
      /** It could not be read. */
      readonly state: "failed";
      /** Asks for it again; the state reads `loading` from then on. */
      readonly retry: () => void;
    };
