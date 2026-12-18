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

import { act, cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { LEGAL_AGREEMENT_REQUIRED_TYPE, LEGAL_STALE_TYPE } from "@parison/module-sdk/host";

import { ApiError, signalProblem } from "@/api/client";
import type { PendingAgreement } from "@/api/legal";
import { clearResources, peekResource, watchResource } from "@/data/resource";
import "@/i18n/i18n";
import { ConsentStep } from "@/legal/ConsentStep";
import { CONTINUE_PAUSE_MS, legalAgreementRequired, legalGateState, resetLegalGate } from "@/legal/gate";
import { patience } from "@parison/module-sdk/testing";

const api = vi.hoisted(() => ({
  getPendingAgreements: vi.fn(),
  acceptAgreements: vi.fn(),
}));

vi.mock("@/api/legal", async (original) => ({
  ...(await original<object>()),
  getPendingAgreements: api.getPendingAgreements,
  acceptAgreements: api.acceptAgreements,
}));

/** The bound of every wait in these tests. */
const BOUND = { timeout: patience(2000) };

function pending(change: Partial<PendingAgreement> = {}): PendingAgreement {
  return {
    slug: "privacy",
    kind: "PRIVACY",
    label: "2026-12",
    title: "Privacy policy",
    language: "en",
    summary: "What we keep and why.",
    changeNote: null,
    body: "We keep your **name**.",
    sha256: "a".repeat(64),
    effectiveAt: null,
    first: true,
    ...change,
  };
}

/** Waits, bounded, until the gate has settled after a request. */
async function settled(): Promise<void> {
  await vi.waitFor(() => expect(legalGateState().status).not.toBe("checking"), BOUND);
}

beforeEach(() => {
  clearResources();
  resetLegalGate();
  api.getPendingAgreements.mockReset();
  api.acceptAgreements.mockReset();
});

afterEach(() => {
  cleanup();
  act(() => resetLegalGate());
});

describe("the person changing while the step shows", () => {
  it("comes to rest when the cache of the person empties, so the next person never sees the list of the former", async () => {
    api.getPendingAgreements.mockResolvedValue([pending()]);
    act(() => legalAgreementRequired());
    await vi.waitFor(() => expect(legalGateState().status).toBe("asking"), BOUND);
    act(() => clearResources());
    expect(legalGateState().status).toBe("idle");
  });
});

describe("the consent step", () => {
  it("is never shown when nothing waits for agreement", async () => {
    api.getPendingAgreements.mockResolvedValue([]);
    render(<ConsentStep onSignOut={() => undefined} />);
    act(() => legalAgreementRequired());
    await settled();
    expect(legalGateState().status).toBe("idle");
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(api.getPendingAgreements).toHaveBeenCalledTimes(1);
  });

  it("is never shown without a refusal, whatever the server holds", () => {
    api.getPendingAgreements.mockResolvedValue([pending()]);
    render(<ConsentStep onSignOut={() => undefined} />);
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(api.getPendingAgreements).not.toHaveBeenCalled();
  });

  it("opens on a refusal that names the agreement, and on no other refusal", async () => {
    api.getPendingAgreements.mockResolvedValue([pending()]);
    render(<ConsentStep onSignOut={() => undefined} />);
    act(() => signalProblem(403, "urn:parison:problem:forbidden"));
    act(() => signalProblem(409, LEGAL_AGREEMENT_REQUIRED_TYPE));
    expect(api.getPendingAgreements).not.toHaveBeenCalled();
    act(() => signalProblem(403, LEGAL_AGREEMENT_REQUIRED_TYPE));
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    expect(within(dialog).getByRole("heading", { name: "Privacy policy" })).toBeTruthy();
    expect(within(dialog).getByText("name").tagName).toBe("STRONG");
  });

  it("asks once however many calls are refused at the same time", async () => {
    let answer: (value: PendingAgreement[]) => void = () => undefined;
    api.getPendingAgreements.mockReturnValue(new Promise<PendingAgreement[]>((resolve) => { answer = resolve; }));
    render(<ConsentStep onSignOut={() => undefined} />);
    act(() => {
      legalAgreementRequired();
      legalAgreementRequired();
      legalAgreementRequired();
    });
    await act(async () => answer([pending()]));
    await screen.findByRole("dialog", {}, BOUND);
    expect(api.getPendingAgreements).toHaveBeenCalledTimes(1);
  });

  it("sends exactly the texts it showed and closes once they are accepted", async () => {
    const terms = pending({ slug: "terms", kind: "TERMS", title: "Terms of use", sha256: "b".repeat(64) });
    api.getPendingAgreements.mockResolvedValue([pending(), terms]);
    api.acceptAgreements.mockResolvedValue([]);
    render(<ConsentStep onSignOut={() => undefined} />);
    act(() => legalAgreementRequired());
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    await userEvent.click(within(dialog).getByRole("button", { name: "I agree to all 2 texts" }));
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).toBeNull(), BOUND);
    expect(api.acceptAgreements).toHaveBeenCalledWith([
      { slug: "privacy", label: "2026-12", sha256: "a".repeat(64) },
      { slug: "terms", label: "2026-12", sha256: "b".repeat(64) },
    ]);
    expect(legalGateState().status).toBe("idle");
  });

  it("shows the new text with a note when the text changed while it was read, and sends the new one", async () => {
    const newer = pending({ label: "2026-12-b", body: "We keep your **email** too.", sha256: "c".repeat(64) });
    api.getPendingAgreements.mockResolvedValueOnce([pending()]).mockResolvedValueOnce([newer]);
    api.acceptAgreements
      .mockRejectedValueOnce(new ApiError(409, "Changed", "The text changed.", LEGAL_STALE_TYPE))
      .mockResolvedValueOnce([]);
    render(<ConsentStep onSignOut={() => undefined} />);
    act(() => legalAgreementRequired());
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    await userEvent.click(within(dialog).getByRole("button", { name: "I agree" }));
    await screen.findByText("email", {}, BOUND);
    expect(screen.queryByText("name")).toBeNull();
    expect(screen.getByRole("status").textContent).toMatch(/changed while you were reading/);
    expect(api.getPendingAgreements).toHaveBeenCalledTimes(2);
    await userEvent.click(screen.getByRole("button", { name: "I agree" }));
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).toBeNull(), BOUND);
    expect(api.acceptAgreements).toHaveBeenLastCalledWith([{ slug: "privacy", label: "2026-12-b", sha256: "c".repeat(64) }]);
  });

  it("names the text that changed while it was read, and only that one", async () => {
    const terms = pending({ slug: "terms", kind: "TERMS", title: "Terms of use", sha256: "b".repeat(64) });
    const newerTerms = { ...terms, label: "2026-12-b", sha256: "d".repeat(64) };
    api.getPendingAgreements.mockResolvedValueOnce([pending(), terms]).mockResolvedValueOnce([pending(), newerTerms]);
    api.acceptAgreements.mockRejectedValueOnce(new ApiError(409, "Changed", "The text changed.", LEGAL_STALE_TYPE));
    render(<ConsentStep onSignOut={() => undefined} />);
    act(() => legalAgreementRequired());
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    await userEvent.click(within(dialog).getByRole("button", { name: "I agree to all 2 texts" }));
    const note = await screen.findByRole("status", {}, BOUND);
    expect(note.textContent).toMatch(/Terms of use changed while you were reading/);
    expect(note.textContent).not.toMatch(/Privacy policy/);
    const state = legalGateState();
    expect(state.status === "asking" ? state.renewed : null).toEqual(["terms"]);
  });

  it("stays open with the reason when accepting fails for another reason", async () => {
    api.getPendingAgreements.mockResolvedValue([pending()]);
    api.acceptAgreements.mockRejectedValue(new ApiError(500, "Broken", "The server failed."));
    render(<ConsentStep onSignOut={() => undefined} />);
    act(() => legalAgreementRequired());
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    await userEvent.click(within(dialog).getByRole("button", { name: "I agree" }));
    await within(dialog).findByText(/The server failed/, {}, BOUND);
    expect(screen.getByRole("dialog")).toBeTruthy();
    expect(api.getPendingAgreements).toHaveBeenCalledTimes(1);
  });

  it("offers signing out instead of agreeing", async () => {
    api.getPendingAgreements.mockResolvedValue([pending({ first: false, changeNote: "We added a section on backups." })]);
    const signOut = vi.fn();
    render(<ConsentStep onSignOut={signOut} />);
    act(() => legalAgreementRequired());
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    expect(within(dialog).getByText("We added a section on backups.")).toBeTruthy();
    expect(within(dialog).getByRole("heading", { level: 1 }).textContent).toBe("A text you agreed to has changed");
    await userEvent.click(within(dialog).getByRole("button", { name: "Sign out" }));
    expect(signOut).toHaveBeenCalledTimes(1);
    expect(api.acceptAgreements).not.toHaveBeenCalled();
  });

  it("loads everything again when nothing is left to agree to, but not without a pause while calls go on being refused", async () => {
    vi.useFakeTimers();
    try {
      // The question is a round trip of its own, so it is answered after the refusal that raised it.
      api.getPendingAgreements.mockImplementation(() => new Promise((resolve) => { setTimeout(() => resolve([]), 10); }));
      // A resource the server keeps refusing, although it names nothing to agree to.
      const load = vi.fn(async (): Promise<string> => {
        legalAgreementRequired();
        throw new ApiError(403, "Agreement required", null, LEGAL_AGREEMENT_REQUIRED_TYPE);
      });
      const stop = watchResource("/api/v1/projects", load, () => undefined);
      await vi.advanceTimersByTimeAsync(100);
      expect(load, "read again at once").toHaveBeenCalledTimes(2);
      await vi.advanceTimersByTimeAsync(CONTINUE_PAUSE_MS);
      expect(load, "and then once per pause").toHaveBeenCalledTimes(3);
      load.mockResolvedValue("projects");
      await vi.advanceTimersByTimeAsync(CONTINUE_PAUSE_MS);
      expect(peekResource("/api/v1/projects")).toMatchObject({ data: "projects" });
      stop();
    } finally {
      vi.useRealTimers();
    }
  });

  it("still shows every text and takes the agreement when one of them cannot be laid out", async () => {
    const broken = pending({ body: `${">".repeat(2_000)} We keep your name.` });
    const terms = pending({ slug: "terms", kind: "TERMS", title: "Terms of use", body: "Be **kind**.", sha256: "b".repeat(64) });
    api.getPendingAgreements.mockResolvedValue([broken, terms]);
    api.acceptAgreements.mockResolvedValue([]);
    render(<ConsentStep onSignOut={() => undefined} />);
    act(() => legalAgreementRequired());
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    expect(dialog.textContent).toContain("We keep your name.");
    expect(within(dialog).getByText("kind").tagName).toBe("STRONG");
    await userEvent.click(within(dialog).getByRole("button", { name: "I agree to all 2 texts" }));
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).toBeNull(), BOUND);
    expect(api.acceptAgreements).toHaveBeenCalledTimes(1);
  });

  it("never closes an open question because an earlier refusal had nothing to ask for", async () => {
    vi.useFakeTimers();
    try {
      resetLegalGate();
      // Every time the gate goes on, it reads every resource again.
      const read = vi.fn(async () => "projects");
      const stop = watchResource("/api/v1/projects", read, () => undefined);
      api.getPendingAgreements.mockResolvedValueOnce([]).mockResolvedValueOnce([]).mockResolvedValueOnce([pending()]);
      legalAgreementRequired();
      await vi.advanceTimersByTimeAsync(0);
      expect(read).toHaveBeenCalledTimes(2);
      legalAgreementRequired();
      await vi.advanceTimersByTimeAsync(0);
      expect(read, "waits before it goes on again").toHaveBeenCalledTimes(2);
      legalAgreementRequired();
      await vi.advanceTimersByTimeAsync(0);
      expect(legalGateState().status).toBe("asking");
      await vi.advanceTimersByTimeAsync(CONTINUE_PAUSE_MS * 3);
      expect(legalGateState().status).toBe("asking");
      expect(read).toHaveBeenCalledTimes(2);
      stop();
    } finally {
      resetLegalGate();
      vi.useRealTimers();
    }
  });

  it("never closes the question it could not load because an earlier refusal had nothing to ask for", async () => {
    vi.useFakeTimers();
    try {
      resetLegalGate();
      api.getPendingAgreements.mockResolvedValueOnce([]).mockResolvedValueOnce([]).mockRejectedValueOnce(new Error("offline"));
      for (let refusal = 0; refusal < 3; refusal++) {
        legalAgreementRequired();
        await vi.advanceTimersByTimeAsync(0);
      }
      expect(legalGateState().status).toBe("failed");
      await vi.advanceTimersByTimeAsync(CONTINUE_PAUSE_MS * 3);
      expect(legalGateState().status).toBe("failed");
    } finally {
      resetLegalGate();
      vi.useRealTimers();
    }
  });

  it("drops an answer that arrives after signing out", async () => {
    let answer: (value: PendingAgreement[]) => void = () => undefined;
    api.getPendingAgreements.mockReturnValue(new Promise<PendingAgreement[]>((resolve) => { answer = resolve; }));
    render(<ConsentStep onSignOut={() => undefined} />);
    act(() => legalAgreementRequired());
    act(() => resetLegalGate());
    await act(async () => answer([pending()]));
    expect(legalGateState().status).toBe("idle");
    expect(screen.queryByRole("dialog")).toBeNull();
  });
});
