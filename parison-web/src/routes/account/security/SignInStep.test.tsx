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
 * Tests of the sign-in with its second step, through the real session: the factor the person has, the switches to
 * the others, a step the server ended, starting over, a reload during the step, the setup the server requires with
 * its recovery codes, and signing in with a passkey alone.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "@/api/client";
import type { SignInAnswer, SignInStep } from "@/api/security";
import type { User } from "@/api/types";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { LoginScreen } from "@/routes/account/AccountScreens";
import { endsStep, firstMethod } from "@/routes/account/security/SignInStep";
import { SessionProvider } from "@/session/session";

const AIKO: User = {
  username: "aiko",
  displayName: "Aiko Tanaka",
  administrator: false,
  disabled: false,
  state: "ACTIVE",
  createdAt: "2026-10-01T10:00:00Z",
  lastSignInAt: null,
  version: 1,
};

/**
 * Builds a pending step.
 *
 * @param change - what differs from a second-factor step with an app and recovery codes
 * @returns the step
 */
function step(change: Partial<SignInStep> = {}): SignInStep {
  return { step: "SECOND_FACTOR", methods: ["TOTP", "RECOVERY_CODE"], username: "aiko", displayName: "Aiko Tanaka", expiresAt: "2026-11-27T12:10:00Z", ...change };
}

const api = vi.hoisted(() => ({
  readSession: vi.fn<() => Promise<SignInAnswer>>(),
  signIn: vi.fn<(username: string, password: string) => Promise<SignInAnswer>>(),
  stepWithCode: vi.fn<(code: string) => Promise<unknown>>(),
  stepWithRecoveryCode: vi.fn<(code: string) => Promise<unknown>>(),
  passkeySignInOptions: vi.fn(() => Promise.resolve({ challenge: "AA" })),
  signInWithPasskey: vi.fn<(credential: unknown) => Promise<unknown>>(),
  stepTotpSetup: vi.fn(() => Promise.resolve({ secret: "JBSWY3DPEHPK3PXP", uri: "otpauth://totp/Parison:aiko?secret=JBSWY3DPEHPK3PXP&issuer=Parison" })),
  confirmStepTotp: vi.fn<(code: string) => Promise<unknown>>(),
  stepPasskeyOptions: vi.fn(() => Promise.resolve({ challenge: "AA" })),
  saveStepPasskey: vi.fn<(label: string, credential: unknown) => Promise<unknown>>(),
  logOut: vi.fn(() => Promise.resolve()),
  methods: [] as { kind: string; id: string; label: string }[],
  passkeys: true,
  signWithPasskey: vi.fn<() => Promise<unknown>>(() => Promise.resolve({ id: "k" })),
  createPasskey: vi.fn<() => Promise<unknown>>(() => Promise.resolve({ id: "k" })),
}));

vi.mock("@/api/security", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/security")>()),
  readSession: api.readSession,
  signIn: api.signIn,
  stepWithCode: api.stepWithCode,
  stepWithRecoveryCode: api.stepWithRecoveryCode,
  passkeySignInOptions: api.passkeySignInOptions,
  signInWithPasskey: api.signInWithPasskey,
  stepTotpSetup: api.stepTotpSetup,
  confirmStepTotp: api.confirmStepTotp,
  stepPasskeyOptions: api.stepPasskeyOptions,
  saveStepPasskey: api.saveStepPasskey,
}));

vi.mock("@/api/parison", () => ({
  getSetup: () => Promise.resolve({ required: false }),
  completeSetup: vi.fn(),
  logOut: api.logOut,
}));

vi.mock("@/api/admin", () => ({
  adminKeys: { signIn: "/api/v1/sign-in" },
  getSignInOptions: () => Promise.resolve({ methods: api.methods, resetByEmail: false }),
  forgotPassword: vi.fn(),
}));

vi.mock("@/modules/runtime/runtime", () => ({
  worksFor: () => false,
  resumeDocuments: () => Promise.resolve(),
  signOutDocuments: () => Promise.resolve(true),
}));

vi.mock("@/lib/passkeys", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/passkeys")>()),
  passkeysSupported: () => api.passkeys,
  signWithPasskey: api.signWithPasskey,
  createPasskey: api.createPasskey,
}));

beforeEach(() => {
  api.methods = [];
  api.passkeys = true;
  api.readSession.mockReset().mockRejectedValue(new ApiError(401, "Unauthorized", null));
  api.signIn.mockReset();
  api.stepWithCode.mockReset();
  api.stepWithRecoveryCode.mockReset();
  api.signInWithPasskey.mockReset();
  api.confirmStepTotp.mockReset();
  api.saveStepPasskey.mockReset();
  api.signWithPasskey.mockReset().mockResolvedValue({ id: "k" });
  api.createPasskey.mockReset().mockResolvedValue({ id: "k" });
  api.logOut.mockClear();
  invalidate("/api/v1/sign-in");
});

afterEach(cleanup);

/**
 * Renders the sign-in inside the real session, with the start page behind it.
 */
function open(): void {
  render(
    <SessionProvider>
      <MemoryRouter initialEntries={["/login"]}>
        <Routes>
          <Route path="/login" element={<LoginScreen />} />
          <Route path="/" element={<p>Parison opened</p>} />
        </Routes>
      </MemoryRouter>
    </SessionProvider>,
  );
}

/**
 * Signs in with the password, which the server answers with a step.
 *
 * @param pending - the step the server answers
 */
async function passwordFirst(pending: SignInStep): Promise<void> {
  api.signIn.mockResolvedValueOnce({ kind: "step", step: pending });
  open();
  await userEvent.type(await screen.findByLabelText("Login name"), "aiko");
  await userEvent.type(screen.getByLabelText("Password"), "a long secret pass");
  await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
}

describe("the second step", () => {
  it("asks for the authenticator code on the same card, names the person, and signs in", async () => {
    await passwordFirst(step());
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("Confirm it is you");
    expect(screen.getByText("Signing in as Aiko Tanaka.")).toBeTruthy();
    const field = screen.getByLabelText("Code from your authenticator app") as HTMLInputElement;
    expect(field.autocomplete).toBe("one-time-code");
    expect(field.inputMode).toBe("numeric");
    expect(document.activeElement).toBe(field);
    expect(screen.queryByLabelText("Password")).toBeNull();

    api.stepWithCode.mockResolvedValueOnce(AIKO);
    await userEvent.type(field, "12 34-56");
    expect(field.value).toBe("123456");
    await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
    expect(api.stepWithCode).toHaveBeenCalledWith("123456");
    expect(await screen.findByText("Parison opened")).toBeTruthy();
  });

  it("offers only the factors the person has, the recovery code as a switch", async () => {
    await passwordFirst(step());
    await screen.findByLabelText("Code from your authenticator app");
    expect(screen.queryByRole("button", { name: "Use your passkey" })).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Use a recovery code" }));
    const field = screen.getByLabelText("Recovery code");
    api.stepWithRecoveryCode.mockResolvedValueOnce(AIKO);
    await userEvent.type(field, " abcde-fghij ");
    await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
    expect(api.stepWithRecoveryCode).toHaveBeenCalledWith("abcde-fghij");
    expect(await screen.findByText("Parison opened")).toBeTruthy();
  });

  it("shows the server's sentence for a wrong code and keeps the step", async () => {
    await passwordFirst(step());
    api.stepWithCode.mockRejectedValueOnce(new ApiError(401, "Unauthorized", "The code is wrong. Use the newest one the app shows."));
    await userEvent.type(await screen.findByLabelText("Code from your authenticator app"), "000000");
    await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
    expect((await screen.findByRole("alert")).textContent).toContain("The code is wrong.");
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe("Confirm it is you");
  });

  it("goes back to the password with the server's sentence when the step expired", async () => {
    await passwordFirst(step());
    api.stepWithCode.mockRejectedValueOnce(new ApiError(410, "Gone", "This sign-in expired. Enter your password again."));
    await userEvent.type(await screen.findByLabelText("Code from your authenticator app"), "123456");
    await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
    expect((await screen.findByRole("status")).textContent).toBe("This sign-in expired. Enter your password again.");
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe("Sign in to Parison");
    expect(screen.getByLabelText("Password")).toBeTruthy();
  });

  it("starts over on the server when it is someone else", async () => {
    await passwordFirst(step());
    await userEvent.click(await screen.findByRole("button", { name: "Start over" }));
    expect(api.logOut).toHaveBeenCalledOnce();
    expect(await screen.findByLabelText("Password")).toBeTruthy();
  });

  it("comes back to the pending step after a reload", async () => {
    api.readSession.mockReset().mockResolvedValue({ kind: "step", step: step({ methods: ["PASSKEY", "RECOVERY_CODE"] }) });
    open();
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("Confirm it is you");
    expect(screen.getByText("Use the passkey on this device, or on your phone.")).toBeTruthy();
  });

  it("asks for the passkey first without an app, and treats closing the browser's dialog as canceled", async () => {
    await passwordFirst(step({ methods: ["PASSKEY", "RECOVERY_CODE"] }));
    const use = await screen.findByRole("button", { name: "Use your passkey" });
    api.signWithPasskey.mockRejectedValueOnce(new DOMException("closed", "NotAllowedError"));
    await userEvent.click(use);
    expect((await screen.findByRole("status")).textContent).toBe("Canceled. Try again, or choose another way below.");
    expect(screen.queryByRole("alert")).toBeNull();

    api.signInWithPasskey.mockResolvedValueOnce(AIKO);
    await userEvent.click(screen.getByRole("button", { name: "Use your passkey" }));
    expect(api.signInWithPasskey).toHaveBeenCalledWith({ id: "k" });
    expect(await screen.findByText("Parison opened")).toBeTruthy();
  });

  it("leaves out the passkey where the browser has none", async () => {
    api.passkeys = false;
    await passwordFirst(step({ methods: ["TOTP", "PASSKEY"] }));
    await screen.findByLabelText("Code from your authenticator app");
    expect(screen.queryByRole("button", { name: "Use your passkey" })).toBeNull();
  });
});

describe("a second factor the server requires", () => {
  it("sets up the authenticator app, shows the recovery codes once, and then signs in", async () => {
    await passwordFirst(step({ step: "SET_UP_SECOND_FACTOR", methods: ["TOTP", "PASSKEY"] }));
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("Set up a second factor");
    await userEvent.click(screen.getByRole("button", { name: /Authenticator app/ }));
    expect(await screen.findByRole("img", { name: "QR code for your authenticator app" })).toBeTruthy();
    expect(screen.getByText("JBSW Y3DP EHPK 3PXP")).toBeTruthy();
    expect(screen.getByRole("link", { name: /Open it in your authenticator app/ }).getAttribute("href")).toMatch(/^otpauth:\/\/totp\//);

    const codes = ["AAAAA-11111", "BBBBB-22222", "CCCCC-33333"];
    api.confirmStepTotp.mockResolvedValueOnce({ user: AIKO, recoveryCodes: codes });
    await userEvent.type(screen.getByLabelText("Six-digit code"), "654321");
    await userEvent.click(screen.getByRole("button", { name: "Turn on and sign in" }));
    expect(api.confirmStepTotp).toHaveBeenCalledWith("654321");
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("Keep your recovery codes");
    const list = screen.getByRole("list", { name: "Recovery codes" });
    expect(within(list).getAllByRole("listitem").map((item) => item.textContent)).toEqual(codes);
    expect(screen.queryByText("Parison opened")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Continue to Parison" }));
    expect(await screen.findByText("Parison opened")).toBeTruthy();
  });

  it("creates a passkey when it is the only way, and signs in at once without codes", async () => {
    await passwordFirst(step({ step: "SET_UP_SECOND_FACTOR", methods: ["PASSKEY"] }));
    expect(await screen.findByLabelText("Name of the passkey")).toBeTruthy();
    expect(screen.queryByRole("button", { name: /Authenticator app/ })).toBeNull();
    api.createPasskey.mockRejectedValueOnce(new DOMException("closed", "NotAllowedError"));
    await userEvent.click(screen.getByRole("button", { name: "Create passkey and sign in" }));
    expect((await screen.findByRole("status")).textContent).toBe("Canceled. Nothing was saved.");

    api.saveStepPasskey.mockResolvedValueOnce({ user: AIKO, recoveryCodes: null });
    const name = screen.getByLabelText("Name of the passkey");
    await userEvent.clear(name);
    await userEvent.type(name, "Work laptop");
    await userEvent.click(screen.getByRole("button", { name: "Create passkey and sign in" }));
    expect(api.saveStepPasskey).toHaveBeenCalledWith("Work laptop", { id: "k" });
    expect(await screen.findByText("Parison opened")).toBeTruthy();
  });
});

describe("signing in with a passkey alone", () => {
  it("is offered when the server lists passkeys, and signs in without a login name", async () => {
    api.methods = [{ kind: "PASSWORD", id: "PASSWORD", label: "Password" }, { kind: "PASSKEY", id: "PASSKEY", label: "Passkey" }];
    api.signInWithPasskey.mockResolvedValueOnce(AIKO);
    open();
    await userEvent.click(await screen.findByRole("button", { name: "Sign in with a passkey" }));
    await waitFor(() => expect(api.passkeySignInOptions).toHaveBeenCalled());
    expect(await screen.findByText("Parison opened")).toBeTruthy();
  });

  it("is not offered when the server does not list passkeys", async () => {
    open();
    await screen.findByLabelText("Password");
    expect(screen.queryByRole("button", { name: "Sign in with a passkey" })).toBeNull();
  });
});

describe("the step's rules", () => {
  it("picks the app first, then a passkey the browser can use, then a recovery code", () => {
    expect(firstMethod(["RECOVERY_CODE", "PASSKEY", "TOTP"], true)).toBe("TOTP");
    expect(firstMethod(["RECOVERY_CODE", "PASSKEY"], true)).toBe("PASSKEY");
    expect(firstMethod(["RECOVERY_CODE", "PASSKEY"], false)).toBe("RECOVERY_CODE");
  });

  it("starts over only on a step the server ended", () => {
    expect(endsStep(new ApiError(410, "Gone", null))).toBe(true);
    expect(endsStep(new ApiError(409, "Conflict", null))).toBe(true);
    expect(endsStep(new ApiError(401, "Unauthorized", null))).toBe(false);
    expect(endsStep(new Error("network"))).toBe(false);
  });
});
