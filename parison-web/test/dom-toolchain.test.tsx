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
 * Checks that the component test toolchain works: Vitest runs a component in happy-dom, Testing Library finds it by
 * role, and user-event drives it.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

afterEach(() => {
  cleanup();
});

/**
 * A button that counts its clicks.
 *
 * @returns the button
 */
function Counter(): ReactElement {
  const [count, setCount] = useState(0);
  return (
    <button type="button" onClick={() => setCount((current) => current + 1)}>
      Clicked {count}
    </button>
  );
}

describe("the component test toolchain", () => {
  test("renders, queries by role and clicks", async () => {
    const user = userEvent.setup();
    render(<Counter />);
    const button = screen.getByRole("button", { name: "Clicked 0" });
    await user.click(button);
    expect(button.textContent).toBe("Clicked 1");
  });
});
