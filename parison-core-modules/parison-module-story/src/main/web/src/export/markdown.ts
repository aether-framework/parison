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
 * Reads a file of the story for its preview: exactly the Markdown the server writes, and nothing beyond it.
 *
 * @remarks
 * The preview never turns a text into HTML. What is read here ends up as text on the screen, so a file cannot do
 * anything in the browser, whatever somebody typed into the story.
 *
 * @packageDocumentation
 */

/** A run of text of one kind. */
export interface Piece {
  /** A label, a remark of the file, or typed text. */
  readonly kind: "strong" | "remark" | "text";
  /** The text as it is shown. */
  readonly text: string;
}

/** A line: the runs of text in it. */
export type Line = readonly Piece[];

/** A part of a file. */
export type Block =
  | { readonly kind: "heading"; readonly level: 1 | 2 | 3; readonly line: Line }
  | { readonly kind: "list"; readonly items: readonly Line[] }
  | { readonly kind: "table"; readonly head: readonly Line[]; readonly rows: readonly (readonly Line[])[] }
  | { readonly kind: "paragraph"; readonly lines: readonly Line[] };

/** What the server writes for characters Markdown or HTML would take for their own. */
const ENTITIES: Readonly<Record<string, string>> = { "&lt;": "<", "&gt;": ">", "&amp;": "&" };

/** An entity the server writes. */
const ENTITY = /^&(?:lt|gt|amp|#(?:9|32));/;

/**
 * Reads the runs of one line.
 *
 * @param markdown - the line as it stands in the file
 * @returns its runs, with nothing escaped any more
 */
export function readLine(markdown: string): Line {
  const pieces: Piece[] = [];
  let kind: Piece["kind"] = "text";
  let text = "";
  /**
   * Ends the run. The next one is of the kind the mark stands for, or typed text if the mark ended that kind.
   *
   * @param mark - the kind the mark stands for
   */
  const turn = (mark: Piece["kind"]): void => {
    if (text !== "") pieces.push({ kind, text });
    kind = kind === mark ? "text" : mark;
    text = "";
  };
  for (let index = 0; index < markdown.length; index += 1) {
    const character = markdown.charAt(index);
    if (character === "\\" && index + 1 < markdown.length) {
      index += 1;
      text += markdown.charAt(index);
    } else if (character === "&") {
      const entity = ENTITY.exec(markdown.slice(index, index + 5))?.[0];
      text += entity === undefined ? "&" : ENTITIES[entity] ?? String.fromCharCode(Number(entity.slice(2, -1)));
      index += (entity?.length ?? 1) - 1;
    } else if (character === "*" && markdown.charAt(index + 1) === "*") {
      index += 1;
      turn("strong");
    } else if (character === "_") {
      turn("remark");
    } else {
      text += character;
    }
  }
  turn("text");
  return pieces;
}

/**
 * Reads the cells of a row.
 *
 * @param row - the row as it stands in the file
 * @returns its cells
 */
function readRow(row: string): readonly Line[] {
  return row.slice(2, -2).split(" | ").map(readLine);
}

/**
 * Reads a part of a file.
 *
 * @param part - the part, without the empty lines around it
 * @returns what it is
 */
function readBlock(part: string): Block {
  const heading = /^(#{1,3}) (.*)$/.exec(part);
  if (heading !== null) return { kind: "heading", level: (heading[1] ?? "#").length as 1 | 2 | 3, line: readLine(heading[2] ?? "") };
  const lines = part.split("\n");
  if (part.startsWith("- ")) return { kind: "list", items: lines.map((item) => readLine(item.slice(2))) };
  if (part.startsWith("| ")) return { kind: "table", head: readRow(lines[0] ?? ""), rows: lines.slice(2).map(readRow) };
  return { kind: "paragraph", lines: lines.map((line, index) => readLine(index < lines.length - 1 ? line.slice(0, -1) : line)) };
}

/** The beginning of a file. */
export interface Beginning {
  /** Its parts. */
  readonly blocks: readonly Block[];
  /** Whether the file goes on after them. */
  readonly more: boolean;
}

/**
 * Reads the beginning of a file.
 *
 * @param markdown - the file
 * @param most - how many characters to read at most; the part that crosses the limit is still read, up to it
 * @returns its parts
 */
export function readBeginning(markdown: string, most: number): Beginning {
  const whole = markdown.endsWith("\n") ? markdown.slice(0, -1) : markdown;
  if (whole.length <= most) return { blocks: whole === "" ? [] : whole.split("\n\n").map(readBlock), more: false };
  const end = whole.lastIndexOf("\n\n", most);
  if (end > 0) return { blocks: whole.slice(0, end).split("\n\n").map(readBlock), more: true };
  // Within a single part: up to the last whole line of it, or the beginning of a line without an end.
  const line = whole.lastIndexOf("\n", most);
  const begun = whole.slice(0, line > 0 ? line : most);
  const backslashes = /\\*$/.exec(begun)?.[0].length ?? 0;
  return { blocks: [readBlock(backslashes % 2 === 1 ? begun.slice(0, -1) : begun)], more: true };
}
