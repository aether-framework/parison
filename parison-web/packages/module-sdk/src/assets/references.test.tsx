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
 * Tests of `useReferenceUses` against the fake host: the documents that refer to a target of a declared kind, an
 * unknown kind, a failing read, targets no reference can name, and a host without a reference index.
 *
 * @packageDocumentation
 */

import { cleanup, render, waitFor } from "@testing-library/react";
import { type ReactElement, useState } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { HostBridge } from "../contracts/host.ts";
import type { ReferenceUses } from "../contracts/references.ts";
import { documentType } from "../define/define.ts";
import { HostProvider } from "../host/provider.ts";
import { SlotsProvider } from "../host/slots.ts";
import { useLayerUses, useReferenceUses } from "./references.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge, fakeHostSlots } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";

afterEach(() => {
  cleanup();
});

/** The test module's document type. */
const QUEST = documentType<{ readonly title: string }>("acme.quest", "quest");

/** The declared kind the tests ask about. */
const LOCATION = "core.map/location";

/**
 * Writes uses as text.
 *
 * @param uses - the uses
 * @returns the status, and for `ready` whether it is used, the names and whether the trash holds one
 */
function text(uses: ReferenceUses): string {
  return uses.status === "ready"
    ? `${String(uses.inUse)}:${uses.documents.map((document) => `${document.name}@${document.location}`).join(",")}:${String(uses.inTrash)}`
    : uses.status;
}

/**
 * Shows the uses of one target.
 *
 * @param props - the label, the kind and the target
 * @returns the line
 */
function Uses(props: { readonly label: string; readonly kind: string; readonly target: string | null }): ReactElement {
  return <output aria-label={props.label}>{text(useReferenceUses(props.kind, props.target))}</output>;
}

describe("useReferenceUses", () => {
  test("lists the documents that refer to a target, and reads an unlisted target of a declared kind as unused", async () => {
    const host = createFakeHost({
      references: {
        [LOCATION]: {
          "map-1#door": {
            inUse: true,
            documents: [{ id: "q1", module: "acme.quest", type: "quest", name: "Bakery", location: "Quests › Act 1" }],
            inTrash: true,
          },
        },
      },
    });
    /**
     * Shows two targets.
     *
     * @returns the lines
     */
    function Both(): ReactElement {
      return (
        <>
          <Uses label="door" kind={LOCATION} target="map-1#door" />
          <Uses label="well" kind={LOCATION} target="map-1#well" />
        </>
      );
    }
    const view = await renderView(Both, { content: { title: "" }, host, documentType: QUEST });
    await waitFor(() => expect(view.getByLabelText("door").textContent).toBe("true:Bakery@Quests › Act 1:true"));
    await waitFor(() => expect(view.getByLabelText("well").textContent).toBe("false::false"));
    expect(host.referenceReads).toEqual([{ kind: LOCATION, target: "map-1#door" }, { kind: LOCATION, target: "map-1#well" }]);
  });

  test("tells an undeclared kind and a failing read, and reads again when the target changes", async () => {
    const host = createFakeHost({ references: { [LOCATION]: "failing" } });
    /**
     * Shows an undeclared kind and a failing one whose target a button changes.
     *
     * @returns the lines and the button
     */
    function Changing(): ReactElement {
      const [target, setTarget] = useState("map-1#door");
      return (
        <>
          <button type="button" onClick={() => setTarget("map-1#well")}>next</button>
          <Uses label="unknown" kind="acme.nobody/thing" target="t1" />
          <Uses label="failing" kind={LOCATION} target={target} />
        </>
      );
    }
    const view = await renderView(Changing, { content: { title: "" }, host, documentType: QUEST });
    await waitFor(() => expect(view.getByLabelText("unknown").textContent).toBe("unknown-kind"));
    await waitFor(() => expect(view.getByLabelText("failing").textContent).toBe("failed"));

    host.setReferences(LOCATION, {});
    await view.user.click(view.getByRole("button", { name: "next" }));
    await waitFor(() => expect(view.getByLabelText("failing").textContent).toBe("false::false"));
  });

  test("answers unused without a request for a target no reference can name", async () => {
    const host = createFakeHost({ references: { [LOCATION]: {} } });
    /**
     * Shows three targets no stored reference can name.
     *
     * @returns the lines
     */
    function None(): ReactElement {
      return (
        <>
          <Uses label="null" kind={LOCATION} target={null} />
          <Uses label="blank" kind={LOCATION} target="  " />
          <Uses label="long" kind={LOCATION} target={"x".repeat(256)} />
        </>
      );
    }
    const view = await renderView(None, { content: { title: "" }, host, documentType: QUEST });
    for (const label of ["null", "blank", "long"]) {
      expect(view.getByLabelText(label).textContent).toBe("false::false");
    }
    expect(host.referenceReads).toEqual([]);
  });

  test("answers failed on a host without a reference index, and refuses a blank kind", () => {
    const host = createFakeHost();
    const bridge: HostBridge = { ...fakeHostBridge(host), readReferenceUses: undefined };
    fakeHostSlots(host).update(FAKE_PROJECT_ID, []);
    const shown = render(
      <HostProvider bridge={bridge}>
        <SlotsProvider registry={fakeHostSlots(host)}>
          <Uses label="plain" kind={LOCATION} target="map-1#door" />
        </SlotsProvider>
      </HostProvider>,
    );
    expect(shown.getByLabelText("plain").textContent).toBe("failed");

    const errors = vi.spyOn(console, "error").mockImplementation(() => undefined);
    expect(() =>
      render(
        <HostProvider bridge={fakeHostBridge(host)}>
          <SlotsProvider registry={fakeHostSlots(host)}>
            <Uses label="blank" kind=" " target="t" />
          </SlotsProvider>
        </HostProvider>,
      ),
    ).toThrow(/is no reference kind/);
    errors.mockRestore();
  });
});

describe("useLayerUses", () => {
  /** A quest that uses an object. */
  const BAKERY = { id: "q1", module: "acme.quest", type: "quest", name: "Bakery", location: "" };

  /**
   * Asks for the uses of two layers when a button is pressed.
   *
   * @returns the button and the answer
   */
  function Asking(): ReactElement {
    const layerUses = useLayerUses();
    const [answer, setAnswer] = useState("");
    return (
      <>
        <button type="button" onClick={() => void layerUses("map-1", "objects", ["a", "b"]).then((uses) => setAnswer(uses === null ? "unknown" : uses.documents.map((document) => document.name).join(",")))}>ask</button>
        <output aria-label="answer">{answer}</output>
      </>
    );
  }

  test("names each document once that uses an object of the layers, and answers null when the server fails", async () => {
    const uses = { inUse: true, documents: [BAKERY], inTrash: false };
    for (const [layerUses, expected] of [[{ a: uses, b: uses }, "Bakery"], ["failing", "unknown"]] as const) {
      const view = await renderView(Asking, { content: { title: "" }, host: createFakeHost({ layerUses }), documentType: QUEST });
      await view.user.click(view.getByRole("button", { name: "ask" }));
      await waitFor(() => expect(view.getByLabelText("answer").textContent).toBe(expected));
      cleanup();
    }
  });
});
