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

import { documentType } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { WorldSettingsJson } from "../api.ts";
import definition from "../index.ts";
import { PLAIN_CALENDAR } from "../model/time.ts";
import { TimeControl } from "./TimeControl.tsx";

/** A world whose day runs from 06:00 to 02:00 the next morning, with seasons and one flag. */
const SETTINGS: WorldSettingsJson = {
  calendar: {
    ...PLAIN_CALENDAR,
    day: { start: 360, end: 1560 },
    periodKind: "SEASONS",
    periods: [
      { key: "spring", name: "Spring", days: 10 },
      { key: "summer", name: "Summer", days: 10 },
    ],
  },
  flags: [{ id: "f1", key: "met_mayor", description: "Met the mayor", start: false }],
  variables: [{ id: "v1", key: "gold", type: "INTEGER", description: "Gold in the chest", start: { integer: 5 } }],
  bindings: [],
};

/** A document type of the World module, for a view of its own. */
const OWN = documentType<unknown>("core.world", "probe");

/**
 * A view with two time controls, so the test sees whether they share one clock.
 *
 * @returns the view
 */
function TwoControls(): ReactElement {
  return (
    <>
      <div data-testid="full">
        <TimeControl />
      </div>
      <div data-testid="compact">
        <TimeControl compact />
      </div>
    </>
  );
}

/**
 * Renders the two controls in a project with the world above.
 *
 * @returns the rendered view
 */
async function renderControls(): Promise<Awaited<ReturnType<typeof renderView>>> {
  const host = createFakeHost({ modules: [definition] });
  const view = await renderView(TwoControls, {
    documentType: OWN,
    content: {},
    module: definition,
    host,
    projectWork: [{ id: "world-1", module: "core.world", type: "world", name: "World", content: SETTINGS }],
  });
  await waitFor(() => expect(view.getByTestId("full").textContent).toContain("Spring 1"));
  return view;
}

/**
 * Reads the time the full control shows.
 *
 * @param view - the rendered view
 * @returns the time text
 */
function shownTime(view: Awaited<ReturnType<typeof renderView>>): string {
  return view.getByTestId("full").querySelector("output")?.textContent ?? "";
}

describe("the time control", () => {
  afterEach(cleanup);

  test("starts at the world's morning, steps days, scrubs, and the compact control shows the same moment", async () => {
    const view = await renderControls();
    expect(shownTime(view)).toBe("06:00");
    expect(view.getByTestId("full").textContent).toContain("Monday, Spring 1");

    await view.user.click(view.getByRole("button", { name: "Next day" }));
    await waitFor(() => expect(view.getByTestId("full").textContent).toContain("Tuesday, Spring 2"));

    const slider = view.getByRole("slider", { name: "Time of day" });
    slider.focus();
    fireEvent.change(slider, { target: { value: "1500" } });
    await waitFor(() => expect(shownTime(view)).toBe("01:00"));
    expect(slider.getAttribute("aria-valuetext")).toBe("01:00");
    expect(view.getByTestId("compact").textContent).toContain("01:00");
    expect(view.getByTestId("full").textContent).toContain("Tuesday, Spring 2");

    await view.user.click(view.getByRole("button", { name: "Previous day" }));
    await waitFor(() => expect(view.getByTestId("full").textContent).toContain("Monday, Spring 1"));
    expect(view.getByRole("button", { name: "Previous day" }).hasAttribute("disabled")).toBe(true);
  });

  test("plays and pauses from the keyboard", async () => {
    const view = await renderControls();
    const full = within(view.getByTestId("full"));
    const play = full.getByRole("button", { name: "Play" });
    play.focus();
    await view.user.keyboard("{Enter}");
    expect(within(view.getByTestId("compact")).getByRole("button", { name: "Pause" })).toBeTruthy();
    await waitFor(() => expect(shownTime(view)).not.toBe("06:00"), { timeout: patience(3000) });
    await view.user.keyboard("{Enter}");
    const paused = shownTime(view);
    expect(full.getByRole("button", { name: "Play" })).toBe(document.activeElement);
    expect(within(view.getByTestId("compact")).getByRole("button", { name: "Play" })).toBeTruthy();
    await new Promise((resolve) => setTimeout(resolve, 600));
    expect(shownTime(view)).toBe(paused);
  });

  test("assumes a flag and a variable for the moment and goes back to the start", async () => {
    const view = await renderControls();
    const full = view.getByTestId("full");
    const gold = view.getByLabelText("Gold in the chest") as HTMLInputElement;
    await view.user.type(gold, "12x");
    expect(full.textContent).toContain("Type a whole number.");
    await view.user.type(gold, "{Backspace}");
    expect(gold.value).toBe("12");
    expect(full.textContent).not.toContain("Type a whole number.");

    await view.user.click(view.getByRole("button", { name: "Next day" }));
    await view.user.click(view.getByRole("button", { name: "Back to the start" }));
    await waitFor(() => expect(full.textContent).toContain("Monday, Spring 1"));
    expect(shownTime(view)).toBe("06:00");
    expect(gold.value).toBe("");
  });
});
