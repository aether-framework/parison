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
 * An API file with a value export, which the build refuses.
 *
 * @packageDocumentation
 */

/** A limit. */
export interface Limit {
  /** The largest value. */
  readonly max: number;
}

/** A value, which an API package must not export. */
export const DEFAULT_LIMIT: Limit = { max: 3 };

/**
 * A function, which an API package must not export.
 *
 * @param value - the largest value
 * @returns the limit
 */
export function limitOf(value: number): Limit {
  return { max: value };
}
