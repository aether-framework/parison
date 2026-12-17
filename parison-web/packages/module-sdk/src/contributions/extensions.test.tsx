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
 * Tests of `useDescribedContributions` against the fake host: the states, one read per project and point for the
 * whole page, a new read when the project's modules change, and a host without described points.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, waitFor } from "@testing-library/react";
import { type ReactElement, useState } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { DescribedContributions } from "../contracts/extensions.ts";
import type { HostBridge } from "../contracts/host.ts";
import type { DocumentViewDefinition } from "../contracts/module.ts";
import { defineModule, documentType } from "../define/define.ts";
import { useDescribedContributions } from "./extensions.ts";
import { HostProvider } from "../host/provider.ts";
import { SlotsProvider } from "../host/slots.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge, fakeHostSlots } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";

afterEach(() => {
  cleanup();
});

/** What the owner of the point describes about each object kind. */
interface KindView {
  /** The kind's id. */
  readonly id: string;
  /** Its name. */
  readonly name: string;
}

/** The point the tests read. */
const POINT = "core.map/object-kinds@1";

/** The test module's document type. */
const NOTE = documentType<{ readonly text: string }>("acme.notes", "note");

/**
 * Writes a state as text.
 *
 * @param state - the state
 * @returns the status, and for `ready` the names
 */
function text(state: DescribedContributions<KindView>): string {
  return state.status === "ready" ? `ready:${state.items.map((item) => `${item.contributor}=${item.data.name}`).join(",")}` : state.status;
}

/**
 * Shows the kinds, twice when asked, so two components share one read.
 *
 * @param props - how many components show the kinds
 * @returns the kinds
 */
function Kinds(props: { readonly copies: number }): ReactElement {
  return (
    <>
      {Array.from({ length: props.copies }, (_, index) => (
        <KindList key={index} label={`kinds-${index}`} point={POINT} />
      ))}
    </>
  );
}

/**
 * Shows one point's contributions.
 *
 * @param props - the label and the point
 * @returns the line
 */
function KindList(props: { readonly label: string; readonly point: string }): ReactElement {
  const kinds = useDescribedContributions<KindView>(props.point);
  return <output aria-label={props.label}>{text(kinds)}</output>;
}

/**
 * Makes a view that shows the kinds and can hide them.
 *
 * @param copies - how many components show the kinds
 * @returns the view
 */
function viewOf(copies: number): DocumentViewDefinition<{ readonly text: string }> {
  /**
   * The view.
   *
   * @returns the kinds and a switch that hides them
   */
  function View(): ReactElement {
    const [shown, setShown] = useState(true);
    return (
      <>
        <button type="button" onClick={() => setShown((now) => !now)}>toggle</button>
        {shown ? <Kinds copies={copies} /> : null}
      </>
    );
  }
  return { id: "note", documentType: NOTE, load: async () => View };
}

describe("useDescribedContributions", () => {
  test("answers the contributions ordered by contributor, read once for every component of the page", async () => {
    const host = createFakeHost({
      extensions: {
        [POINT]: [
          { contributor: "acme.quest", data: { id: "acme.quest:goal", name: "Goal" } },
          { contributor: "acme.npc", data: { id: "acme.npc:spot", name: "Spot" } },
        ],
      },
    });
    const view = await renderView(viewOf(2), { content: { text: "" }, host });
    await waitFor(() => expect(view.getByLabelText("kinds-0").textContent).toBe("ready:acme.npc=Spot,acme.quest=Goal"));
    expect(view.getByLabelText("kinds-1").textContent).toBe("ready:acme.npc=Spot,acme.quest=Goal");
    expect(host.extensionReads).toEqual([POINT]);

    await view.user.click(view.getByRole("button", { name: "toggle" }));
    await view.user.click(view.getByRole("button", { name: "toggle" }));
    expect(view.getByLabelText("kinds-0").textContent).toBe("ready:acme.npc=Spot,acme.quest=Goal");
    expect(host.extensionReads).toEqual([POINT]);
  });

  test("reads again when a module is turned on or off in the project, not when nothing changed", async () => {
    const notes = defineModule({ id: "acme.notes", views: [] });
    const host = createFakeHost({ modules: [notes], extensions: { [POINT]: [] } });
    const view = await renderView(viewOf(1), { content: { text: "" }, host });
    await waitFor(() => expect(view.getByLabelText("kinds-0").textContent).toBe("ready:"));

    host.setExtensions(POINT, [{ contributor: "acme.npc", data: { id: "acme.npc:spot", name: "Spot" } }]);
    act(() => host.addModule(defineModule({ id: "acme.npc", views: [] })));
    await waitFor(() => expect(view.getByLabelText("kinds-0").textContent).toBe("ready:acme.npc=Spot"));
    expect(host.extensionReads).toEqual([POINT, POINT]);

    host.setExtensions(POINT, []);
    act(() => host.setModuleEnabled("acme.npc", false));
    await waitFor(() => expect(view.getByLabelText("kinds-0").textContent).toBe("ready:"));
    expect(host.extensionReads).toHaveLength(3);
  });

  test("tells an unknown point, and reads a failed point again once nothing shows the failure", async () => {
    const host = createFakeHost({ extensions: { [POINT]: "failing" } });
    /**
     * Shows a point nobody declares beside the failing one.
     *
     * @returns the lines
     */
    function Both(): ReactElement {
      const [shown, setShown] = useState(true);
      return (
        <>
          <button type="button" onClick={() => setShown((now) => !now)}>toggle</button>
          <KindList label="unknown" point="acme.nobody/things@1" />
          {shown ? <KindList label="failing" point={POINT} /> : null}
        </>
      );
    }
    const view = await renderView(Both, { content: { text: "" }, host, documentType: NOTE });
    await waitFor(() => expect(view.getByLabelText("unknown").textContent).toBe("unknown-point"));
    await waitFor(() => expect(view.getByLabelText("failing").textContent).toBe("failed"));

    host.setExtensions(POINT, [{ contributor: "acme.npc", data: { id: "acme.npc:spot", name: "Spot" } }]);
    await view.user.click(view.getByRole("button", { name: "toggle" }));
    await view.user.click(view.getByRole("button", { name: "toggle" }));
    await waitFor(() => expect(view.getByLabelText("failing").textContent).toBe("ready:acme.npc=Spot"));
    expect(host.extensionReads.filter((point) => point === POINT)).toHaveLength(2);
  });

  test("answers ready with no items on a host that cannot read described points, and refuses a malformed id", () => {
    const host = createFakeHost();
    const bridge: HostBridge = { ...fakeHostBridge(host), readExtensions: undefined };
    // The shell's registry knows the open project; shell code outside a view reads in it.
    fakeHostSlots(host).update(FAKE_PROJECT_ID, []);
    const shown = render(
      <HostProvider bridge={bridge}>
        <SlotsProvider registry={fakeHostSlots(host)}>
          <KindList label="plain" point={POINT} />
        </SlotsProvider>
      </HostProvider>,
    );
    expect(shown.getByLabelText("plain").textContent).toBe("ready:");
    expect(host.extensionReads).toEqual([]);

    const errors = vi.spyOn(console, "error").mockImplementation(() => undefined);
    expect(() =>
      render(
        <HostProvider bridge={fakeHostBridge(host)}>
          <SlotsProvider registry={fakeHostSlots(host)}>
            <KindList label="malformed" point="object-kinds" />
          </SlotsProvider>
        </HostProvider>,
      ),
    ).toThrow(/is not a point id/);
    errors.mockRestore();
  });
});
