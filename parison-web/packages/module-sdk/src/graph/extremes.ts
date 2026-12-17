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
 * The largest and smallest of long lists of numbers: `Math.max(...list)` throws for a list of some ten thousand
 * numbers, and a graph has that many.
 *
 * @packageDocumentation
 */

/**
 * Finds the largest of some numbers.
 *
 * @param values - the numbers, as many as there are
 * @param floor - the result when there is nothing larger
 * @returns the largest, or `floor`
 */
export function largest(values: Iterable<number>, floor = -Infinity): number {
  let top = floor;
  for (const value of values) if (value > top) top = value;
  return top;
}

/**
 * Finds the smallest of some numbers.
 *
 * @param values - the numbers, as many as there are
 * @param ceiling - the result when there is nothing smaller
 * @returns the smallest, or `ceiling`
 */
export function smallest(values: Iterable<number>, ceiling = Infinity): number {
  let bottom = ceiling;
  for (const value of values) if (value < bottom) bottom = value;
  return bottom;
}
