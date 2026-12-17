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
 * Tests that a service's read of the documents of a type, which one unreadable document makes fail, says which
 * document it was.
 *
 * @packageDocumentation
 */

import { cleanup, waitFor } from "@testing-library/react";
import type { ReactElement } from "react";
import { useEffect, useState } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { DocumentViewDefinition } from "../contracts/module.ts";
import { HostProblemError } from "../contracts/services.ts";
import { defineModule, documentType } from "../define/define.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";
import { defineService, useService } from "./services.ts";

/** The test service: reads every board and tells how that went. */
interface Reader {
  /**
   * Reads every board.
   *
   * @returns the problem kind and the document's id when the read failed, `"read"` when it did not
   */
  readonly all: () => Promise<string>;
}

declare module "../contracts/services.ts" {
  interface ServiceTypes {
    "acme.boards/reader@1": Reader;
  }
}

afterEach(() => {
  cleanup();
});

/** The boards' document type. */
const BOARD = documentType<object>("acme.boards", "board");

/** The notes' document type. */
const NOTE = documentType<object>("acme.notes", "note");

/** The module with the service. */
const boards = defineModule({
  id: "acme.boards",
  views: [],
  services: [
    defineService("acme.boards/reader@1", {
      version: "1.0",
      create: (context) => ({
        all: async () => {
          try {
            await context.documents(BOARD);
            return "read";
          } catch (error) {
            return error instanceof HostProblemError ? `${error.problem} ${String(error.documentId)}` : "other";
          }
        },
      }),
    }),
  ],
});

/** A view that shows what the service answered. */
const view: DocumentViewDefinition<object> = {
  id: "notes",
  documentType: NOTE,
  load: async () => function NotesView(): ReactElement {
    const reader = useService("acme.boards/reader@1", "^1.0");
    const [answer, setAnswer] = useState("…");
    useEffect(() => {
      void reader?.all().then(setAnswer);
    }, [reader]);
    return <output aria-label="answer">{answer}</output>;
  },
};

describe("a read of documents that fails for one of them", () => {
  test("rejects with the id of the document that could not be read", async () => {
    const host = createFakeHost({ modules: [boards] });
    const board = host.server.add({ module: "acme.boards", type: "board", content: {} });
    host.server.failNext("read", { problem: "data-version", status: 409 });
    const shown = await renderView(view, { content: {}, host, module: defineModule({ id: "acme.notes", views: [view] }) });
    await waitFor(() => expect(shown.getByLabelText("answer").textContent).toBe(`data-version ${board.summary.id}`));
  });
});
