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
 * Tests the cost of `useKeptEntries` when a great many entries leave a list at once.
 *
 * @packageDocumentation
 */

import { cleanup } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, expect, test } from "vitest";

import { defineMessages } from "../context/i18n.ts";
import { documentType } from "../define/define.ts";
import { patience } from "../testing/patience.ts";
import { renderView } from "../testing/renderView.ts";
import { useKeptEntries } from "./keptEntries.ts";
import { useDocument } from "./useDocument.ts";

/** An entry. */
interface Item {
  readonly id: string;
}

/** The document. */
interface Plan {
  readonly items: readonly Item[];
}

const PLAN = documentType<Plan>("acme.plans", "plan", { parse: (content) => content as Plan });
const module = { id: "acme.plans", messages: defineMessages({ en: { title: "Plan" } }), views: [] };

/**
 * Calls the hook and shows how many rows it returned, without a row on the page.
 *
 * @returns the view
 */
function Count(): ReactElement {
  const plan = useDocument(PLAN);
  const rows = useKeptEntries(plan, { path: ["items"], read: (content) => content.items });
  return <p>{rows.length}</p>;
}

afterEach(cleanup);

test("ten thousand entries that leave at once cost the hook well under a second, not the seconds a pass per entry costs", async () => {
  const items = Array.from({ length: 10_000 }, (_unused, index) => ({ id: `i${String(index)}` }));
  const view = await renderView<Plan>(Count, { documentType: PLAN, content: { items }, module });
  view.host.server.edit(view.documentId, () => ({ items: [] }));
  const started = performance.now();
  await view.document.refresh();
  expect(performance.now() - started).toBeLessThan(patience(1500));
}, patience(60_000));

/**
 * Calls the hook with a copy of the handle.
 *
 * @returns the view
 */
function Copied(): ReactElement {
  const plan = useDocument(PLAN);
  useKeptEntries({ ...plan }, { path: ["items"], read: (content) => content.items });
  return <p>copied</p>;
}

test("a copied handle is reported on the console once, since it keeps no entry", async () => {
  const errors: string[] = [];
  const original = console.error;
  console.error = (message: unknown) => void errors.push(String(message));
  try {
    const view = await renderView<Plan>(Copied, { documentType: PLAN, content: { items: [{ id: "a" }] }, module });
    view.host.server.edit(view.documentId, () => ({ items: [] }));
    await view.document.refresh();
    expect(errors.filter((message) => message.includes("useKeptEntries needs the handle"))).toHaveLength(1);
  } finally {
    console.error = original;
  }
});
