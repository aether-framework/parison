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
 * Tests of reading a file for its preview, with the files the server's own tests write.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { test } from "node:test";

import { readBeginning, readLine } from "./markdown.ts";
import type { Line } from "./markdown.ts";

/** Where the files of the server's tests lie. */
const FILES = new URL("../../../../test/resources/story/files/", import.meta.url);

/**
 * Reads a file of the server's tests.
 *
 * @param path - its path
 * @returns its text
 */
function fileOf(path: string): string {
  return readFileSync(new URL(path, FILES), "utf8");
}

/**
 * Returns a line as plain text.
 *
 * @param line - the line
 * @returns the text
 */
function plain(line: Line): string {
  return line.map((piece) => piece.text).join("");
}

test("every file is read whole, and a text that looks like Markdown stays a text", () => {
  for (const story of readdirSync(FILES)) {
    for (const language of ["en", "de", "ja"]) {
      for (const name of ["pitch.md", "story-bible.md", "status.md"]) {
        const markdown = fileOf(`${story}/${language}/${name}`);
        const { blocks, more } = readBeginning(markdown, 1_000_000);
        assert.equal(more, false);
        assert.equal(blocks.length, markdown.trim().split("\n\n").length);
        assert.equal(blocks[0]?.kind, "heading");
      }
    }
  }
  const { blocks } = readBeginning(fileOf("hostile/en/story-bible.md"), 1_000_000);
  assert.ok(blocks.some((block) => block.kind === "paragraph" && block.lines.length === 5 && plain(block.lines[0] ?? []) === "# Not a heading" && plain(block.lines[4] ?? []) === "---"));
  assert.ok(blocks.some((block) => block.kind === "paragraph" && block.lines.length === 1 && plain(block.lines[0] ?? []).startsWith("<script>alert(1)</script> &lt; [link](https://example.org)")));
  assert.ok(blocks.some((block) => block.kind === "heading" && block.level === 3 && plain(block.line) === "**Bold** | `code` ~~gone~~"));
});

test("labels and remarks are told apart from what was typed", () => {
  assert.deepEqual(readLine("**Who is there:** Ada, \\_Bo\\_ &amp;lt; \\*\\*&#32;"), [{ kind: "strong", text: "Who is there:" }, { kind: "text", text: " Ada, _Bo_ &lt; ** " }]);
  assert.deepEqual(readLine("_Not yet written_"), [{ kind: "remark", text: "Not yet written" }]);
  assert.deepEqual(readLine("A & B \\"), [{ kind: "text", text: "A & B \\" }]);
});

test("a table keeps its cells, also with a bar in one", () => {
  assert.deepEqual(readBeginning("| Moment | State |\n| --- | --- |\n| a \\| b \\\\ | Idea |\n", 100).blocks, [{
    kind: "table",
    head: [[{ kind: "text", text: "Moment" }], [{ kind: "text", text: "State" }]],
    rows: [[[{ kind: "text", text: "a | b \\" }], [{ kind: "text", text: "Idea" }]]],
  }]);
});

test("the beginning of a long file ends after a whole part and says that there is more", () => {
  const markdown = fileOf("written/en/story-bible.md");
  const whole = readBeginning(markdown, 1_000_000).blocks;
  for (let most = 1; most < markdown.length + 10; most += 13) {
    const { blocks, more } = readBeginning(markdown, most);
    assert.equal(more, markdown.length - 1 > most);
    if (most > 20) assert.deepEqual(blocks, whole.slice(0, blocks.length));
    assert.ok(blocks.length > 0);
  }
  assert.deepEqual(readBeginning("one\\\ntwo\\\nthree\n", 9), { blocks: [{ kind: "paragraph", lines: [[{ kind: "text", text: "one" }], [{ kind: "text", text: "two" }]] }], more: true });
  assert.deepEqual(readBeginning("", 9), { blocks: [], more: false });
});
