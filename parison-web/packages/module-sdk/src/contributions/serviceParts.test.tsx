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
 * Tests of a service's reads of parts: a host service answers from one part of its own document stored in parts,
 * never from another module's document, and a document the person cannot read is answered like a missing one.
 *
 * @packageDocumentation
 */

import { cleanup, waitFor } from "@testing-library/react";
import { type ReactElement, useEffect, useState } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { DocumentViewDefinition } from "../contracts/module.ts";
import { defineModule, documentType } from "../define/define.ts";
import { defineService, useService } from "./services.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";

/** The test service: the text of one part of a board. */
interface Pins {
  /**
   * Reads one pin of a board.
   *
   * @param board - the board's id
   * @param pin - the pin's key
   * @returns the pin's text, `"none"` when the part is absent, or `null` when the board cannot be read
   */
  readonly pin: (board: string, pin: string) => Promise<string | null>;
  /**
   * Reads a part of another module's document through the host's context.
   *
   * @param documentId - the document
   * @returns what the context answered
   */
  readonly foreign: (documentId: string) => Promise<unknown>;
}

declare module "../contracts/services.ts" {
  interface ServiceTypes {
    "acme.boards/pins@1": Pins;
  }
}

afterEach(() => {
  cleanup();
});

/** The host's document type, stored in parts. */
const BOARD = documentType<unknown>("acme.boards", "board");

/** The caller's document type. */
const NOTE = documentType<{ readonly text: string }>("acme.notes", "note");

/** The host, whose service reads one part of a board. */
const boards = defineModule({
  id: "acme.boards",
  views: [],
  services: [
    defineService("acme.boards/pins@1", {
      version: "1.0",
      create: (context) => ({
        pin: async (board, pin) => {
          const read = await context.parts(BOARD, board, { keys: [`pins/${pin}`], head: true });
          if (read === null) {
            return null;
          }
          const part = read.parts.find((entry) => entry.key === `pins/${pin}`);
          const title = (read.head?.content as { readonly title?: string } | undefined)?.title ?? "?";
          return part === undefined ? `${title}:none` : `${title}:${String((part.content as { readonly text: string }).text)}`;
        },
        foreign: (documentId) => context.parts(NOTE, documentId, { keys: ["pins/a"], head: false }),
      }),
    }),
  ],
});

/**
 * Makes a notes view that asks the service and shows the answers.
 *
 * @param asks - the questions, each run once the service is there
 * @returns the view definition
 */
function notesView(asks: (pins: Pins) => Promise<readonly unknown[]>): DocumentViewDefinition<{ readonly text: string }> {
  /**
   * The view.
   *
   * @returns the answers
   */
  function NoteView(): ReactElement {
    const pins = useService("acme.boards/pins@1");
    const [answers, setAnswers] = useState<string | null>(null);
    useEffect(() => {
      if (pins === null) {
        return undefined;
      }
      let live = true;
      void asks(pins).then(
        (all) => live && setAnswers(all.map((answer) => JSON.stringify(answer)).join(" ")),
        (error: unknown) => live && setAnswers(`failed: ${error instanceof Error ? error.message : String(error)}`),
      );
      return () => {
        live = false;
      };
    }, [pins]);
    return <output aria-label="answers">{answers ?? "…"}</output>;
  }
  return { id: "notes", documentType: NOTE, load: async () => NoteView };
}

describe("a service's reads of parts", () => {
  test("reads the head and one part of its own document, and answers null for a missing or foreign one", async () => {
    const host = createFakeHost({ modules: [boards] });
    const board = host.server.add({
      module: "acme.boards",
      type: "board",
      name: "Wall",
      parted: true,
      content: { head: { title: "Wall" }, parts: { "pins/a": { text: "Buy milk" } } },
    });
    const note = host.server.add({ module: "acme.notes", type: "note", content: { text: "" } });
    const view = await renderView(
      notesView(async (pins) => [
        await pins.pin(board.summary.id, "a"),
        await pins.pin(board.summary.id, "b"),
        await pins.pin("019a0000-0000-7000-8000-00000000dead", "a"),
        await pins.foreign(note.summary.id),
      ]),
      { content: { text: "" }, host },
    );
    await waitFor(() => expect(view.getByLabelText("answers").textContent).toBe('"Wall:Buy milk" "Wall:none" null null'));
  });

  test("a read the server refuses otherwise fails the call", async () => {
    const host = createFakeHost({ modules: [boards] });
    const board = host.server.add({ module: "acme.boards", type: "board", parted: true, content: { head: {}, parts: {} } });
    host.server.failNext("parts", { problem: "server", status: 500, message: "down" });
    const view = await renderView(notesView(async (pins) => [await pins.pin(board.summary.id, "a")]), { content: { text: "" }, host });
    await waitFor(() => expect(view.getByLabelText("answers").textContent).toContain("failed: The service acme.boards/pins@1 of acme.boards failed in pin"));
    expect(host.contributionFailures.map((failure) => failure.key)).toEqual(["acme.boards:service"]);
  });
});
