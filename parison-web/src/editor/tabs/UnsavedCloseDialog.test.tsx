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
 * Tests of the question before closing tabs with unsaved work: it names conflicts, and asks about them alone when
 * nothing else is left to save.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";

import "@/i18n/i18n";
import { UnsavedCloseDialog, type UnsavedDocument } from "@/editor/tabs/UnsavedCloseDialog";

/**
 * Renders the question for documents.
 *
 * @param documents - the documents
 */
function ask(documents: readonly UnsavedDocument[]): void {
  render(
    <UnsavedCloseDialog
      documents={documents}
      open
      busy={false}
      failed={0}
      onSave={() => undefined}
      onDiscard={() => undefined}
      onCancel={() => undefined}
      returnFocus={() => null}
    />,
  );
}

afterEach(() => {
  cleanup();
});

describe("UnsavedCloseDialog", () => {
  it("asks about the conflict, not about saving, when nothing else is unsaved", () => {
    ask([{ id: "d1", name: "ground", mark: "unsaved", conflicts: 1, pending: false }]);
    expect(screen.getByText("Close “ground” before deciding its conflict?")).toBeTruthy();
    expect(screen.queryByText(/have not reached the server/)).toBeNull();
    expect(screen.getByText(/1 conflict waits for your decision/)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Close and decide later" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Drop my versions" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Save and close" })).toBeNull();
  });

  it("asks about saving, and names the conflicts, when there is more to save", () => {
    ask([{ id: "d1", name: "ground", mark: "unsaved", conflicts: 1, pending: true }]);
    expect(screen.getByText("Save “ground” before closing?")).toBeTruthy();
    expect(screen.getByText(/1 conflict waits for your decision/)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Save and close" })).toBeTruthy();
  });
});
