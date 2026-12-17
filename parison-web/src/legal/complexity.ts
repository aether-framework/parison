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
 * Whether a legal text can be laid out: one nested too deeply, or with too many emphasis signs in one paragraph,
 * would stop the page of everyone who reads it.
 *
 * @remarks
 * The server refuses to publish by the same count, so the preview and the refusal agree. Both count generously: no
 * text that people write for reading comes near the limits.
 *
 * @packageDocumentation
 */

/** The deepest nesting of quotes and lists. */
const MAX_NESTING = 100;

/** The most work the emphasis signs of a text may cause: the sum of their squares per paragraph. */
const MAX_EMPHASIS_COST = 4_000_000;

/**
 * Tells whether a text is too complex to be laid out.
 *
 * @example
 * ```ts
 * tooComplex("> ".repeat(5000) + "deep"); // true
 * ```
 *
 * @param text - the text, in Markdown
 * @returns `true` when it must not be given to the Markdown renderer
 */
export function tooComplex(text: string): boolean {
  let cost = 0;
  let marks = 0;
  for (const line of text.replace(/\r\n?/g, "\n").trim().split("\n")) {
    if (line.trim() === "") {
      cost += marks * marks;
      marks = 0;
      continue;
    }
    if (nesting(line) > MAX_NESTING) {
      return true;
    }
    marks += emphasisMarks(line);
  }
  return cost + marks * marks > MAX_EMPHASIS_COST;
}

/**
 * Counts the levels a line can open or continue: its quote and list markers, and one for every two columns of white
 * space before them.
 *
 * @param line - the line
 * @returns the levels, counted no further than just above the limit; `0` for a line without markers
 */
function nesting(line: string): number {
  let markers = 0;
  let columns = 0;
  let at = 0;
  while (at < line.length && markers <= MAX_NESTING) {
    const sign = line.charAt(at);
    if (sign === " " || sign === "\t") {
      columns += sign === " " ? 1 : 4;
      at += 1;
      continue;
    }
    const end = markerEnd(line, at);
    if (end < 0) {
      break;
    }
    markers += 1;
    // The one space after a marker belongs to it.
    at = line.charAt(end) === " " ? end + 1 : end;
  }
  return markers === 0 ? 0 : markers + Math.floor(columns / 2);
}

/**
 * Finds the end of a quote or list marker.
 *
 * @param line - the line
 * @param at - where the marker would begin
 * @returns the place after the marker, or `-1` if there is none
 */
function markerEnd(line: string, at: number): number {
  const sign = line.charAt(at);
  if (sign === ">") {
    return at + 1;
  }
  let end = at;
  if (sign === "-" || sign === "*" || sign === "+") {
    if (sign !== "+" && onlyRule(line, at, sign)) {
      return -1;
    }
    end += 1;
  } else {
    while (end - at < 9 && line.charAt(end) >= "0" && line.charAt(end) <= "9") {
      end += 1;
    }
    if (end === at || (line.charAt(end) !== "." && line.charAt(end) !== ")")) {
      return -1;
    }
    end += 1;
  }
  return ["", " ", "\t"].includes(line.charAt(end)) ? end : -1;
}

/**
 * Tells whether the rest of a line is a thematic break, such as `- - -`, and no list.
 *
 * @param line - the line
 * @param from - where the rest begins
 * @param sign - the sign of the break
 * @returns `true` if nothing but three or more of the sign and white space follows
 */
function onlyRule(line: string, from: number, sign: string): boolean {
  let count = 0;
  for (let at = from; at < line.length; at += 1) {
    const here = line.charAt(at);
    if (here === sign) {
      count += 1;
    } else if (here !== " " && here !== "\t") {
      return false;
    }
  }
  return count >= 3;
}

/**
 * Counts the runs of emphasis signs in a line: `**bold**` has two.
 *
 * @param line - the line
 * @returns the number of runs of `*`, `_` and `~`
 */
function emphasisMarks(line: string): number {
  let runs = 0;
  let before = " ";
  for (let at = 0; at < line.length; at += 1) {
    const sign = line.charAt(at);
    if (sign !== before && (sign === "*" || sign === "_" || sign === "~")) {
      runs += 1;
    }
    before = sign;
  }
  return runs;
}
