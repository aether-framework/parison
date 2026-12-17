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
 * Tests the first-run setup: the server's address and the recovery command shown once.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import type { NewUser } from "@/api/types";
import { SetupScreen } from "@/routes/account/AccountScreens";

/** The setup calls the test received. */
const calls: NewUser[] = [];

vi.mock("@/session/session", () => ({
  useSession: () => ({
    state: { kind: "setup" },
    completeSetup: (user: NewUser) => {
      calls.push(user);
      return Promise.resolve("java -jar parison-server.jar admin reset-link erik");
    },
  }),
}));

afterEach(() => {
  cleanup();
  calls.length = 0;
});

describe("SetupScreen", () => {
  it("asks for the server's address, prefilled with the address the browser opened", async () => {
    render(
      <MemoryRouter>
        <SetupScreen />
      </MemoryRouter>,
    );
    const address = screen.getByLabelText("Address of this server") as HTMLInputElement;
    expect(address.value).toBe(window.location.origin);
    expect(address.getAttribute("aria-describedby")).toBe("publicUrl-hint");
    expect(document.getElementById("publicUrl-hint")?.textContent).toBe(
      "Where your team opens Parison. Invitation links start with it; you can change it later.",
    );

    await userEvent.type(screen.getByLabelText("Login name"), "erik");
    await userEvent.type(screen.getByLabelText("Display name"), "Erik");
    await userEvent.type(screen.getByLabelText("Password"), "a long secret pass");
    await userEvent.clear(address);
    await userEvent.type(address, " https://parison.example.com ");
    await userEvent.click(screen.getByRole("button", { name: "Create administrator" }));

    expect(calls).toEqual([{ username: "erik", displayName: "Erik", password: "a long secret pass",
      publicUrl: "https://parison.example.com" }]);
  });

  it("makes the login name from the display name until one is typed, and says what each field is for", async () => {
    render(
      <MemoryRouter>
        <SetupScreen />
      </MemoryRouter>,
    );
    const login = screen.getByLabelText("Login name") as HTMLInputElement;
    await userEvent.type(screen.getByLabelText("Display name"), "Jürgen Weiß");
    expect(login.value).toBe("jurgen.weiss");
    expect(document.getElementById("password-hint")?.textContent).toBe("At least 12 characters. A short sentence you will remember works well.");

    await userEvent.clear(login);
    await userEvent.type(login, "jw");
    await userEvent.type(screen.getByLabelText("Display name"), " Jr");
    expect(login.value).toBe("jw");
  });

  it("says at each field what is missing, focuses the first one, and sends nothing until all is right", async () => {
    render(
      <MemoryRouter>
        <SetupScreen />
      </MemoryRouter>,
    );
    await userEvent.click(screen.getByRole("button", { name: "Create administrator" }));
    expect(calls).toEqual([]);
    const name = screen.getByLabelText("Display name");
    expect(document.activeElement).toBe(name);
    expect(name.getAttribute("aria-invalid")).toBe("true");
    expect(name.getAttribute("aria-describedby")).toBe("displayName-error displayName-hint");
    expect(document.getElementById("displayName-error")?.textContent).toBe("Enter the name your team will see.");
    expect(document.getElementById("username-error")?.textContent).toBe("Enter a login name.");
    expect(document.getElementById("password-error")?.textContent).toBe("Choose a password.");

    await userEvent.type(name, "Erik");
    await userEvent.type(screen.getByLabelText("Password"), "too short");
    expect(document.getElementById("displayName-error")).toBeNull();
    expect(document.getElementById("password-error")?.textContent).toBe("Use at least 12 characters.");
    await userEvent.type(screen.getByLabelText("Password"), " but now long");
    await userEvent.click(screen.getByRole("button", { name: "Create administrator" }));
    expect(calls).toHaveLength(1);
  });

  it("warns when the server's address only reaches this computer", async () => {
    render(
      <MemoryRouter>
        <SetupScreen />
      </MemoryRouter>,
    );
    const address = screen.getByLabelText("Address of this server");
    await userEvent.clear(address);
    await userEvent.type(address, "http://localhost:8080");
    expect(screen.getByText(/Only this computer can open this address/)).toBeDefined();
    await userEvent.clear(address);
    await userEvent.type(address, "https://parison.example.com");
    expect(screen.queryByText(/Only this computer can open this address/)).toBeNull();
  });

  it("shows the recovery command once, copies it, and opens Parison only when asked", async () => {
    const writeText = vi.fn(() => Promise.resolve());
    Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
    render(
      <MemoryRouter initialEntries={["/setup"]}>
        <Routes>
          <Route path="/setup" element={<SetupScreen />} />
          <Route path="/" element={<p>Parison opened</p>} />
        </Routes>
      </MemoryRouter>,
    );
    await userEvent.type(screen.getByLabelText("Login name"), "erik");
    await userEvent.type(screen.getByLabelText("Display name"), "Erik");
    await userEvent.type(screen.getByLabelText("Password"), "a long secret pass");
    await userEvent.click(screen.getByRole("button", { name: "Create administrator" }));

    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("Keep your way back in");
    expect(screen.getByLabelText("Recovery command").textContent)
      .toBe("java -jar parison-server.jar admin reset-link erik");
    await userEvent.click(screen.getByRole("button", { name: "Copy" }));
    expect(writeText).toHaveBeenCalledWith("java -jar parison-server.jar admin reset-link erik");
    expect(await screen.findByRole("button", { name: "Copied" })).toBeDefined();
    expect(screen.queryByText("Parison opened")).toBeNull();

    await userEvent.click(screen.getByRole("button", { name: "Continue to Parison" }));
    expect(screen.getByText("Parison opened")).toBeDefined();
  });
});
