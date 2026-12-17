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
 * Tests of what the session does with the notices when the person goes: they go with the person, a 401 included, but
 * a notice the sign-out itself made stays for the page that follows.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, waitFor } from "@testing-library/react";
import { toastStore } from "@parison/ui/shell";
import { afterEach, describe, expect, it, vi } from "vitest";

import { signalUnauthorized } from "@/api/client";
import type { User } from "@/api/types";
import "@/i18n/i18n";
import { SessionProvider, useSession, type Session } from "@/session/session";

const AIKO: User = {
  username: "aiko", displayName: "Aiko", administrator: false, disabled: false, state: "ACTIVE",
  createdAt: "2026-10-01T10:00:00Z", lastSignInAt: null, version: 1,
};

const api = vi.hoisted(() => ({ made: false }));

vi.mock("@/api/security", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/security")>()),
  readSession: () => Promise.resolve({ kind: "user", user: AIKO }),
}));

vi.mock("@/api/parison", () => ({
  getSetup: () => Promise.resolve({ required: false }),
  completeSetup: vi.fn(),
  logOut: () => Promise.resolve(null),
}));

vi.mock("@/modules/runtime/runtime", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/modules/runtime/runtime")>()),
  resumeDocuments: () => Promise.resolve(),
  signOutDocuments: async (_user: string, signOut: () => Promise<void>) => {
    await signOut();
    if (api.made) toastStore.show({ kind: "info", message: "Your texts are kept." });
    return true;
  },
}));

afterEach(() => {
  cleanup();
  toastStore.clear();
  api.made = false;
});

/**
 * Renders the session and waits until a person is signed in.
 *
 * @returns the session as the children see it
 */
async function signedIn(): Promise<{ current: Session }> {
  const seen = { current: null as unknown as Session };
  function Probe(): null {
    seen.current = useSession();
    return null;
  }
  render(<SessionProvider><Probe /></SessionProvider>);
  await waitFor(() => expect(seen.current.state.kind).toBe("user"));
  return seen;
}

describe("notices and the person", () => {
  it("takes the notices away on a 401, so no one else can press their undo", async () => {
    await signedIn();
    const undo = vi.fn();
    toastStore.show({ message: "Removed", action: { label: "Undo", run: undo } });
    act(() => signalUnauthorized());
    expect(toastStore.getSnapshot()).toEqual([]);
  });

  it("takes the notices away on sign-out but keeps the one the sign-out made", async () => {
    api.made = true;
    const seen = await signedIn();
    toastStore.show({ message: "Removed", action: { label: "Undo", run: () => undefined } });
    await act(async () => void (await seen.current.logOut()));
    expect(toastStore.getSnapshot().map((toast) => toast.message)).toEqual(["Your texts are kept."]);
  });
});

describe("a sign-out in another tab", () => {
  it("takes this tab to the sign-in too, with the notices", async () => {
    const seen = await signedIn();
    toastStore.show({ message: "Removed", action: { label: "Undo", run: () => undefined } });
    act(() => void window.dispatchEvent(new StorageEvent("storage", {
      key: "parison.signOut.aiko", newValue: "1", storageArea: window.localStorage,
    })));
    expect(seen.current.state.kind).toBe("anonymous");
    expect(toastStore.getSnapshot()).toEqual([]);
  });

  it("leaves this tab alone when it was somebody else's", async () => {
    const seen = await signedIn();
    act(() => void window.dispatchEvent(new StorageEvent("storage", {
      key: "parison.signOut.ben", newValue: "1", storageArea: window.localStorage,
    })));
    expect(seen.current.state.kind).toBe("user");
  });
});
