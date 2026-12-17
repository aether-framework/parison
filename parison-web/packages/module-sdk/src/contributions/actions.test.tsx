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

import { act, cleanup, fireEvent } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { actionRef } from "../contracts/actions.ts";
import type { DocumentViewDefinition } from "../contracts/module.ts";
import { documentType } from "../define/define.ts";
import { useAction } from "./actions.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";

/** The input of the test action. */
interface Rename {
  /** The old key. */
  readonly from: string;
  /** The new key. */
  readonly to: string;
}

/** The output of the test action. */
interface Renamed {
  /** How many lines changed. */
  readonly changed: number;
}

/** The notes module's document type. */
const NOTE = documentType<{ readonly text: string }>("acme.npc", "note");

/** An action of the notes module. */
const RENAME = actionRef<Rename, Renamed>("acme.npc.key_rename", 2);

/** An action of another module. */
const FOREIGN = actionRef<Rename, Renamed>("acme.tilemap.spot_rename", 1);

/** What the last run of the test view settled with. */
interface Outcome {
  /** The output, or `null`. */
  output: Renamed | null;
  /** The rejection's message, or `null`. */
  rejected: string | null;
}

/**
 * Makes a view with a button that runs an action and shows its state.
 *
 * @param action - the action
 * @param outcome - receives what the run settled with
 * @returns the view definition
 */
function renameView(
  action: typeof RENAME,
  outcome: Outcome,
): DocumentViewDefinition<{ readonly text: string }> {
  /**
   * The view.
   *
   * @returns the button and the state
   */
  function RenameView(): ReactElement {
    const rename = useAction(action);
    const click = () => {
      rename.run({ from: "old", to: "new" }).then(
        (output) => {
          outcome.output = output;
        },
        (error: unknown) => {
          outcome.rejected = error instanceof Error ? error.message : String(error);
        },
      );
    };
    return (
      <>
        <button type="button" onClick={click}>run</button>
        <output aria-label="pending">{rename.pending ? "pending" : "idle"}</output>
        <output aria-label="error">{rename.error?.message ?? "none"}</output>
      </>
    );
  }
  return { id: "notes", documentType: NOTE, load: async () => RenameView };
}

afterEach(() => {
  cleanup();
});

describe("useAction", () => {
  test("runs the module's own action through the host and resolves with its output", async () => {
    const host = createFakeHost();
    let release: () => void = () => undefined;
    host.setAction("acme.npc.key_rename", async (input) => {
      await new Promise<void>((resolve) => {
        release = resolve;
      });
      return { changed: (input as Rename).to.length };
    });
    const outcome: Outcome = { output: null, rejected: null };
    const view = await renderView(renameView(RENAME, outcome), { content: { text: "" }, host });

    await act(async () => fireEvent.click(view.getByText("run")));
    expect(view.getByLabelText("pending").textContent).toBe("pending");
    await act(async () => release());

    expect(view.getByLabelText("pending").textContent).toBe("idle");
    expect(view.getByLabelText("error").textContent).toBe("none");
    expect(outcome.output).toEqual({ changed: 3 });
    expect(host.actionRuns("acme.npc.key_rename")).toEqual([{ from: "old", to: "new" }]);
  });

  test("a refusal rejects the run with the server's sentence and shows as the error", async () => {
    const host = createFakeHost();
    host.setAction("acme.npc.key_rename", () => {
      throw new Error("You may not change documents of the type note here; nothing was changed.");
    });
    const outcome: Outcome = { output: null, rejected: null };
    const view = await renderView(renameView(RENAME, outcome), { content: { text: "" }, host });

    await act(async () => fireEvent.click(view.getByText("run")));

    expect(outcome.rejected).toBe("You may not change documents of the type note here; nothing was changed.");
    expect(view.getByLabelText("error").textContent).toBe(outcome.rejected);
    expect(view.getByLabelText("pending").textContent).toBe("idle");

    host.setAction("acme.npc.key_rename", () => ({ changed: 1 }));
    await act(async () => fireEvent.click(view.getByText("run")));
    expect(view.getByLabelText("error").textContent).toBe("none");
    expect(outcome.output).toEqual({ changed: 1 });
  });

  test("an action of another module is refused in the browser and never reaches the host", async () => {
    const host = createFakeHost();
    host.setAction("acme.tilemap.spot_rename", () => ({ changed: 1 }));
    const outcome: Outcome = { output: null, rejected: null };
    const view = await renderView(renameView(FOREIGN, outcome), { content: { text: "" }, host });

    await act(async () => fireEvent.click(view.getByText("run")));

    expect(outcome.rejected).toContain("may run only its own actions");
    expect(host.actionRuns("acme.tilemap.spot_rename")).toEqual([]);
  });

  test("an action no module offers is refused by the host", async () => {
    const outcome: Outcome = { output: null, rejected: null };
    const view = await renderView(renameView(RENAME, outcome), { content: { text: "" } });

    await act(async () => fireEvent.click(view.getByText("run")));

    expect(outcome.rejected).toBe("The project's modules offer no action acme.npc.key_rename.");
    expect(view.getByLabelText("error").textContent).toBe(outcome.rejected);
  });
});
