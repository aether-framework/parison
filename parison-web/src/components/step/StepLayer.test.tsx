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
 * Tests of the step layer's failure path: a step that cannot open never leaves the app locked.
 *
 * @packageDocumentation
 */

import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { StepLayer } from "@/components/step/StepLayer";
import { useStepShown } from "@/components/step/stepGate";

afterEach(() => vi.restoreAllMocks());

/**
 * Reports whether the gate is raised.
 *
 * @returns the report
 */
function Gate(): React.ReactElement {
  return <p>{useStepShown() ? "locked" : "open"}</p>;
}

describe("a step layer that cannot open", () => {
  it("lowers the gate and says why instead of leaving the app locked", () => {
    vi.spyOn(HTMLDialogElement.prototype, "showModal").mockImplementation(() => {
      throw new DOMException("not connected", "InvalidStateError");
    });
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    expect(() => render(<StepLayer labelledBy="x"><h1 id="x">Step</h1></StepLayer>)).toThrow("not connected");
    render(<Gate />);
    expect(screen.getByText("open")).toBeTruthy();
  });
});
