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
 * The consent page end to end against a fake host: the real API client talks to a stubbed `fetch` that keeps the
 * waiting sign-in, the person's projects and modules, a project's scopes, and whether the person's proof is fresh.
 * The page is driven by keyboard where a person would, and what it finally hands to the authorization endpoint is
 * checked field by field.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { LEGAL_AGREEMENT_REQUIRED_TYPE } from "@parison/module-sdk/host";

import type { ConsentForm, ConsentRequest } from "@/api/agents";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import type { AskInStep } from "@/legal/ConsentStep";
import { resetLegalGate } from "@/legal/gate";
import { signOutDocuments } from "@/modules/runtime/runtime";
import { ConsentScreen } from "@/routes/connect/ConsentScreen";
import { forgetTexts, keepText, keepTextFor, keptText } from "@/session/keptText";
import { patience } from "@parison/module-sdk/testing";

const PROJECT = "0193a1b2-0000-7000-8000-00000000000a";

/** What the fake host keeps and what it was asked. */
const host = vi.hoisted(() => ({
  session: "user" as "user" | "anonymous",
  consentStatus: 200,
  loopback: false,
  fresh: false,
  provider: false,
  requests: [] as { method: string; path: string; body: unknown }[],
  left: [] as string[],
  handedBack: [] as { header: string | null; fields: [string, string][] }[],
  handBackStatus: 200,
  handBackTo: null as string | null,
  /** The path prefix whose calls the server refuses until the person agrees, if any. */
  gated: null as string | null,
  /** Whether the server names the document that waits for an agreement. */
  named: true,
  /** The operator's published documents. */
  documents: [] as unknown[],
  logOut: vi.fn<(ask?: AskInStep) => Promise<boolean>>(),
}));

vi.mock("@/routes/providers/parts", async (importOriginal) => ({
  ...await importOriginal<typeof import("@/routes/providers/parts")>(),
  leaveFor: (url: string) => {
    host.left.push(url);
  },
}));

vi.mock("@/session/session", () => ({
  useSession: () => ({
    logOut: host.logOut,
    state: host.session === "user"
      ? { kind: "user", user: { id: "u-1", username: "aiko", displayName: "Aiko Tanaka", administrator: false } }
      : { kind: "anonymous" },
  }),
  useUser: () => ({ id: "u-1", username: "aiko", displayName: "Aiko Tanaka", administrator: false }),
}));

/**
 * Answers JSON.
 *
 * @param status - the status
 * @param body - the body
 * @returns the response
 */
function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": status >= 400 ? "application/problem+json" : "application/json" } });
}

/**
 * The waiting sign-in the fake host keeps.
 *
 * @returns the sign-in
 */
function waiting(): ConsentRequest {
  return {
    state: "s-1",
    client: {
      id: "c-1",
      name: "Claude Code",
      redirectUri: host.loopback ? "http://localhost:8787/callback" : "https://claude.ai/api/mcp/auth_callback",
      redirectHost: host.loopback ? "localhost" : "claude.ai",
      loopback: host.loopback,
    },
    scopes: ["parison:read", "parison:write"],
    deny: { action: "/oauth2/authorize", fields: [{ name: "client_id", value: "c-1" }, { name: "state", value: "s-1" }] },
  };
}

/** The form that hands an allowed sign-in back. */
const ALLOWED: ConsentForm = {
  action: "/oauth2/authorize",
  fields: [
    { name: "client_id", value: "c-1" },
    { name: "state", value: "s-1" },
    { name: "scope", value: "parison:read" },
    { name: "scope", value: "parison:write" },
  ],
};

/**
 * The fake host's routes.
 *
 * @param input - the address
 * @param init - the request
 * @returns the answer
 */
async function fakeHost(input: string, init: RequestInit = {}): Promise<Response> {
  const url = new URL(input, "http://parison.test");
  const method = init.method ?? "GET";
  const body = typeof init.body === "string" ? JSON.parse(init.body) as unknown : undefined;
  host.requests.push({ method, path: url.pathname + url.search, body });
  const route = `${method} ${url.pathname}`;
  if (host.gated !== null && url.pathname.startsWith(host.gated)) {
    if (!host.named) {
      // Agreed in another tab meanwhile: the refusal was the last one.
      host.gated = null;
    }
    return json(403, { type: LEGAL_AGREEMENT_REQUIRED_TYPE, title: "Agreement required", detail: "Agree to the documents of this server first." });
  }
  switch (route) {
    case "GET /api/v1/legal/agreements/pending":
      return json(200, { pending: host.gated === null ? [] : [{ slug: "privacy", kind: "PRIVACY", label: "2026-12", language: "en", title: "Privacy policy", summary: null,
        body: "We keep your name.", sha256: "a".repeat(64), changeNote: null, effectiveAt: null, first: true }] });
    case "POST /api/v1/legal/agreements":
      host.gated = null;
      return json(200, { agreements: [] });
    case "GET /api/v1/legal":
      return json(200, { documents: host.documents, agentsEnabled: true, signedIn: true, pendingCount: 0 });
    case "GET /api/v1/agents/consent":
      if (host.consentStatus !== 200) {
        return json(host.consentStatus, { title: "Refused", detail: "No such sign-in" });
      }
      return url.searchParams.get("state") === "s-1" ? json(200, waiting()) : json(404, { title: "Not Found" });
    case "POST /api/v1/agents/consent":
      if (!host.fresh) {
        return json(403, { type: "urn:parison:problem:confirm-identity", title: "Forbidden", detail: "Confirm it is you first." });
      }
      return json(200, ALLOWED);
    case "POST /oauth2/authorize": {
      const fields = [...(init.body as URLSearchParams).entries()];
      host.handedBack.push({ header: new Headers(init.headers).get("X-Parison-Hand-Back"), fields });
      if (host.handBackStatus !== 200) {
        return new Response(null, { status: host.handBackStatus });
      }
      const allowed = fields.some(([name]) => name === "scope");
      return json(200, { location: host.handBackTo ?? `${waiting().client.redirectUri}?${allowed ? "code=c0de&" : "error=access_denied&"}state=client-state&iss=http%3A%2F%2Fparison.test` });
    }
    case "POST /api/v1/session/confirm":
      if ((body as { password?: string }).password !== "a long secret pass") {
        return json(401, { title: "Unauthorized", detail: "That password is not right." });
      }
      host.fresh = true;
      return new Response(null, { status: 204 });
    case "GET /api/v1/projects":
      return json(200, [{ id: PROJECT, name: "Sonnenbach", description: null, role: "EDITOR", organization: null, createdAt: "2026-11-01T10:00:00Z",
        updatedAt: "2026-11-01T10:00:00Z", updatedBy: null, version: 1, modules: ["core.translation", "core.map"] }]);
    case "GET /api/v1/modules":
      return json(200, [
        { file: "t.jar", state: "ACTIVE", id: "core.translation", version: "1", displayName: "Translation", problems: [], icon: null, documents: [], warnings: [] },
        { file: "m.jar", state: "ACTIVE", id: "core.map", version: "1", displayName: "Map", problems: [], icon: null, documents: [], warnings: [] },
      ]);
    case "GET /api/v1/modules/names":
      return json(200, []);
    case `GET /api/v1/projects/${PROJECT}/rules/scopes`:
      // Aiko is an editor: the rules and their scopes are for the project's managers.
      return json(403, { title: "Forbidden", detail: "The user's role is below ADMIN" });
    case `GET /api/v1/projects/${PROJECT}/agents/scopes`:
      return json(200, [{ module: "core.translation", scope: "language", title: "languages",
        values: [{ id: "en", displayName: "English" }, { id: "de", displayName: "German" }, { id: "ja", displayName: "Japanese" }] }]);
    case "POST /api/v1/me/identities/keycloak/confirm":
      return json(200, { url: `https://sso.example/auth?return=${encodeURIComponent((body as { returnTo: string }).returnTo)}` });
    case "GET /api/v1/me/security":
      return json(200, { password: !host.provider, totp: { enabled: false, since: null }, recoveryCodes: { left: 0, total: 0, createdAt: null }, passkeys: [],
        passkeysAvailable: false, required: false, due: null, providers: [] });
    case "GET /api/v1/me/identities":
      return json(200, host.provider
        ? { connected: [{ provider: "keycloak", label: "Studio sign-in", icon: "", enabled: true, name: "aiko@studio.example", linkedAt: "2026-11-01T10:00:00Z",
          lastSignInAt: null, onlyWay: true, confirms: true }], available: [] }
        : { connected: [], available: [] });
    default:
      return json(404, { title: "Not Found", detail: route });
  }
}

/** Where the page went. */
const navigated = vi.fn<(address: string) => void>();

/**
 * A form's fields as the authorization endpoint receives them.
 *
 * @param form - the form
 * @returns its fields, in order, as the page should hand them back
 */
function handed(form: ConsentForm): { header: string; fields: [string, string][] } {
  return { header: "json", fields: form.fields.map((field): [string, string] => [field.name, field.value]) };
}

/** The address back to the client after consent, as the fake host answers. */
const CODE_BACK = "https://claude.ai/api/mcp/auth_callback?code=c0de&state=client-state&iss=http%3A%2F%2Fparison.test";

beforeEach(() => {
  host.session = "user";
  host.consentStatus = 200;
  host.loopback = false;
  host.fresh = false;
  host.provider = false;
  host.requests = [];
  host.left = [];
  host.handedBack = [];
  host.handBackStatus = 200;
  host.handBackTo = null;
  host.gated = null;
  host.named = true;
  host.documents = [];
  host.logOut.mockReset();
  resetLegalGate();
  sessionStorage.clear();
  navigated.mockReset();
  clearResources();
  vi.stubGlobal("fetch", fakeHost);
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

/**
 * Opens the page as the client's redirect does.
 *
 * @param search - the query
 */
function open(search = "?scope=parison:read%20parison:write&client_id=c-1&state=s-1"): void {
  render(
    <MemoryRouter initialEntries={[`/connect${search}`]}>
      <Routes>
        <Route path="/connect" element={<ConsentScreen navigate={navigated} />} />
        <Route path="/login" element={<p>Login page</p>} />
      </Routes>
    </MemoryRouter>,
  );
}

/**
 * The consent requests the page sent.
 *
 * @returns their bodies
 */
function answers(): unknown[] {
  return host.requests.filter((request) => request.method === "POST" && request.path === "/api/v1/agents/consent").map((request) => request.body);
}

describe("the consent page", () => {
  it("says who asks, that the name is the client's claim, where the sign-in goes and who is signed in", async () => {
    open();
    expect(await screen.findByRole("heading", { level: 1, name: "Let Claude Code work in Parison?" })).toBeTruthy();
    expect(screen.getByText("The program calls itself “Claude Code”. Parison cannot check this name.")).toBeTruthy();
    expect(screen.getByText("Allowing it sends the sign-in to")).toBeTruthy();
    expect(screen.getByText("claude.ai")).toBeTruthy();
    expect(screen.queryByText(/program on your own computer/)).toBeNull();
    expect(screen.getByText(/You are signed in as Aiko Tanaka/)).toBeTruthy();
    expect((screen.getByLabelText("Name") as HTMLInputElement).value).toBe("Claude Code");
    expect(screen.getByRole("checkbox", { name: "Appears as its own participant" }).getAttribute("aria-checked")).toBe("false");
    for (const name of ["Store everything it may change", "Choose per content area", "Suggest changes to what exists", "Suggest everything"]) {
      expect(screen.getByRole("radio", { name: new RegExp(name) })).toBeTruthy();
    }
  });

  it("says plainly, without a warning, when the sign-in goes to a program on the person's own computer", async () => {
    host.loopback = true;
    open();
    const note = await screen.findByText(/The program receives the sign-in at this address on your computer/);
    expect(note.textContent).toContain("the page shows the address to copy once you answer");
    expect(note.querySelector("svg")).toBeNull();
    expect(note.className).not.toContain("state-");
    expect(screen.getByText("localhost")).toBeTruthy();
  });

  it("lets the agent in by keyboard after the person confirms who they are, with exactly the chosen grant", async () => {
    const user = userEvent.setup();
    open();
    const allow = await screen.findByRole("button", { name: "Allow" }) as HTMLButtonElement;
    expect(allow.disabled).toBe(true);
    expect(screen.getByText("Choose at least one project, or it can do nothing.")).toBeTruthy();

    const name = screen.getByLabelText("Name");
    await user.clear(name);
    await user.type(name, "Claude (Übersetzung)");
    await user.tab();
    await user.keyboard(" ");
    expect(screen.getByRole("checkbox", { name: "Appears as its own participant" }).getAttribute("aria-checked")).toBe("true");

    screen.getByRole("radio", { name: /Store everything it may change/ }).focus();
    await user.keyboard("{ArrowDown}{ArrowDown}");
    expect(screen.getByRole("radio", { name: /Suggest changes to what exists/ }).getAttribute("aria-checked")).toBe("true");

    const project = await screen.findByRole("checkbox", { name: "Sonnenbach" });
    project.focus();
    await user.keyboard(" ");
    expect(allow.disabled).toBe(false);
    await user.click(screen.getByRole("combobox", { name: "What it may do in Translation" }));
    await user.click(await screen.findByRole("option", { name: "Read, add, comment and change" }));
    await user.click(await screen.findByRole("checkbox", { name: "Japanese" }));
    await user.click(screen.getByRole("combobox", { name: "What it may do in Map" }));
    await user.click(await screen.findByRole("option", { name: "Nothing" }));

    await user.click(allow);
    const confirm = await screen.findByRole("dialog", { name: "Confirm it is you" });
    await user.type(within(confirm).getByLabelText("Your password"), "a long secret pass");
    await user.click(within(confirm).getByRole("button", { name: "Confirm" }));

    await vi.waitFor(() => expect(navigated).toHaveBeenCalledTimes(1), { timeout: patience(2000) });
    expect(navigated).toHaveBeenCalledWith(CODE_BACK);
    expect(host.handedBack).toEqual([handed(ALLOWED)]);
    expect(answers()).toHaveLength(2);
    expect(answers()[1]).toEqual({
      state: "s-1",
      name: "Claude (Übersetzung)",
      ownParticipant: true,
      mode: "SUGGEST_DELICATE",
      grant: { projects: [{ projectId: PROJECT, newWriteTools: false, modules: {
        "core.translation": { types: [], actions: ["READ", "ADD", "CHANGE", "COMMENT"], scopes: { language: ["ja"] }, suggest: false },
      } }] },
    });
    expect(screen.getByText("Handing the sign-in back to claude.ai…")).toBeTruthy();
  });

  it("says plainly that the agent can only read when every area it reaches stays at Read", async () => {
    const user = userEvent.setup();
    open();
    const project = await screen.findByRole("checkbox", { name: "Sonnenbach" });
    await user.click(project);
    for (const area of ["Translation", "Map"]) {
      await user.click(screen.getByRole("combobox", { name: `What it may do in ${area}` }));
      await user.click(await screen.findByRole("option", { name: "Read" }));
    }
    expect(screen.getByText(/It can only read/)).toBeTruthy();
    await user.click(screen.getByRole("combobox", { name: "What it may do in Map" }));
    await user.click(await screen.findByRole("option", { name: "Read, add and comment" }));
    expect(screen.queryByText(/It can only read/)).toBeNull();
  });

  it("reads the scope values from the person's own listing, so an editor can narrow the agent too", async () => {
    const user = userEvent.setup();
    open();
    await user.click(await screen.findByRole("checkbox", { name: "Sonnenbach" }));
    await user.click(screen.getByRole("combobox", { name: "What it may do in Translation" }));
    await user.click(await screen.findByRole("option", { name: "Read, add, comment and change" }));
    expect(await screen.findByRole("checkbox", { name: "Japanese" })).toBeTruthy();
    expect(host.requests.some((request) => request.path.endsWith("/rules/scopes"))).toBe(false);
  });

  it("keeps every choice through a confirmation at an external provider and carries Allow on after the return", async () => {
    const user = userEvent.setup();
    host.provider = true;
    open();
    const name = await screen.findByLabelText("Name");
    await user.clear(name);
    await user.type(name, "Claude (Übersetzung)");
    await user.click(screen.getByRole("checkbox", { name: "Appears as its own participant" }));
    await user.click(screen.getByRole("radio", { name: /Suggest everything/ }));
    await user.click(await screen.findByRole("checkbox", { name: "Sonnenbach" }));
    await user.click(screen.getByRole("combobox", { name: "What it may do in Translation" }));
    await user.click(await screen.findByRole("option", { name: "Read, add, comment and change" }));
    await user.click(await screen.findByRole("checkbox", { name: "Japanese" }));
    await user.click(screen.getByRole("combobox", { name: "What it may do in Map" }));
    await user.click(await screen.findByRole("option", { name: "Nothing" }));
    await user.click(screen.getByRole("button", { name: "Allow" }));
    const confirm = await screen.findByRole("dialog", { name: "Confirm it is you" });
    await user.click(await within(confirm).findByRole("button", { name: /Studio sign-in/ }));
    await vi.waitFor(() => expect(host.left).toHaveLength(1), { timeout: patience(2000) });
    const back = decodeURIComponent(new URL(host.left[0] ?? "").searchParams.get("return") ?? "");
    expect(back.startsWith("/connect?")).toBe(true);
    expect(new URLSearchParams(back.slice("/connect".length)).get("state")).toBe("s-1");

    // The page is gone while the person signs in at the provider; it opens again on the way back.
    cleanup();
    clearResources();
    host.fresh = true;
    open(`${back.slice("/connect".length)}&confirmed=keycloak`);
    await vi.waitFor(() => expect(navigated).toHaveBeenCalledTimes(1), { timeout: patience(2000) });
    expect(navigated).toHaveBeenCalledWith(CODE_BACK);
    expect(host.handedBack).toEqual([handed(ALLOWED)]);
    expect(answers().at(-1)).toEqual({
      state: "s-1",
      name: "Claude (Übersetzung)",
      ownParticipant: true,
      mode: "SUGGEST_FIRST",
      grant: { projects: [{ projectId: PROJECT, newWriteTools: false, modules: {
        "core.translation": { types: [], actions: ["READ", "ADD", "CHANGE", "COMMENT"], scopes: { language: ["ja"] }, suggest: false },
      } }] },
    });
    expect(Object.keys(sessionStorage).filter((key) => key.startsWith("parison.consent.draft."))).toEqual([]);
  });

  it("shows the kept choices again when the provider refused, and says so", async () => {
    const user = userEvent.setup();
    open();
    const name = await screen.findByLabelText("Name");
    await user.clear(name);
    await user.type(name, "Lektor");
    await user.click(screen.getByRole("checkbox", { name: "Appears as its own participant" }));
    cleanup();
    sessionStorage.setItem("parison.confirm.resume", JSON.stringify({ path: "/connect", provider: "keycloak", label: "Studio sign-in", action: "consent" }));
    open("?scope=parison:read%20parison:write&client_id=c-1&state=s-1&provider=keycloak&problem=denied");
    expect(await screen.findByText("Your choices from before the confirmation are back.")).toBeTruthy();
    expect((screen.getByLabelText("Name") as HTMLInputElement).value).toBe("Lektor");
    expect(screen.getByRole("checkbox", { name: "Appears as its own participant" }).getAttribute("aria-checked")).toBe("true");
    expect(answers()).toHaveLength(0);
    expect(navigated).not.toHaveBeenCalled();
    expect(host.handedBack).toHaveLength(0);
  });

  it("refuses with the server's refusal form and sends no answer", async () => {
    const user = userEvent.setup();
    open();
    await user.type(await screen.findByLabelText("Name"), " 2");
    await user.click(await screen.findByRole("button", { name: "Don't allow" }));
    await vi.waitFor(() => expect(navigated).toHaveBeenCalledTimes(1), { timeout: patience(2000) });
    expect(navigated).toHaveBeenCalledWith("https://claude.ai/api/mcp/auth_callback?error=access_denied&state=client-state&iss=http%3A%2F%2Fparison.test");
    expect(host.handedBack).toEqual([handed(waiting().deny)]);
    expect(answers()).toHaveLength(0);
    // A refused sign-in keeps nothing behind.
    expect(Object.keys(sessionStorage).filter((key) => key.startsWith("parison.consent.draft."))).toEqual([]);
  });

  it("stays on the page for a program on the person's own computer and shows the address back in full, to copy", async () => {
    const user = userEvent.setup();
    host.loopback = true;
    host.fresh = true;
    open();
    await user.click(await screen.findByRole("checkbox", { name: "Sonnenbach" }));
    await user.click(screen.getByRole("button", { name: "Allow" }));

    const back = "http://localhost:8787/callback?code=c0de&state=client-state&iss=http%3A%2F%2Fparison.test";
    expect(await screen.findByText(back)).toBeTruthy();
    expect(host.handedBack).toEqual([handed(ALLOWED)]);
    expect(navigated).not.toHaveBeenCalled();
    expect(screen.getByText("Address back to the program")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Copy address" })).toBeTruthy();
    expect(screen.getByText("Is the program running on another computer or in a container? Copy this address and paste it where it asks for the return address.")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Allow" })).toBeNull();

    await user.click(screen.getByRole("button", { name: "Back to localhost" }));
    expect(navigated).toHaveBeenCalledWith(back);
  });

  it("goes nowhere when the endpoint hands back an address the sign-in did not ask for", async () => {
    const user = userEvent.setup();
    host.fresh = true;
    host.handBackTo = "https://claude.ai.evil.example/api/mcp/auth_callback?code=c0de";
    open();
    await user.click(await screen.findByRole("checkbox", { name: "Sonnenbach" }));
    await user.click(screen.getByRole("button", { name: "Allow" }));

    expect(await screen.findByText(/handed back to an address it did not ask for/)).toBeTruthy();
    expect(navigated).not.toHaveBeenCalled();
    expect(screen.queryByText("Handing the sign-in back to claude.ai…")).toBeNull();
  });

  it("goes nowhere and says so when the endpoint answers with a redirect instead of the address", async () => {
    const user = userEvent.setup();
    host.fresh = true;
    host.handBackStatus = 400;
    open();
    await user.click(await screen.findByRole("checkbox", { name: "Sonnenbach" }));
    await user.click(screen.getByRole("button", { name: "Allow" }));

    expect(await screen.findByRole("alert")).toBeTruthy();
    expect(navigated).not.toHaveBeenCalled();
    expect(host.handedBack).toHaveLength(1);
  });

  it("keeps everything when the person closes the confirmation, and stores nothing", async () => {
    const user = userEvent.setup();
    open();
    await user.click(await screen.findByRole("checkbox", { name: "Sonnenbach" }));
    await user.click(screen.getByRole("button", { name: "Allow" }));
    await screen.findByRole("dialog", { name: "Confirm it is you" });
    await user.keyboard("{Escape}");
    await vi.waitFor(() => expect(screen.queryByRole("dialog", { name: "Confirm it is you" })).toBeNull(), { timeout: patience(2000) });
    expect(navigated).not.toHaveBeenCalled();
    expect(host.handedBack).toHaveLength(0);
    expect(screen.queryByRole("alert")).toBeNull();
    expect((screen.getByRole("button", { name: "Allow" }) as HTMLButtonElement).disabled).toBe(false);
  });

  it("says a sign-in that ended or was answered is over, and that agents are off", async () => {
    host.consentStatus = 404;
    open();
    expect(await screen.findByText(/This sign-in has ended or was already answered/)).toBeTruthy();
    cleanup();
    host.consentStatus = 403;
    open();
    expect(await screen.findByText(/Agents are switched off on this server/)).toBeTruthy();
  });

  it("sends a visitor without a session to the login and back", async () => {
    host.session = "anonymous";
    open();
    expect(await screen.findByText("Login page")).toBeTruthy();
    expect(host.requests).toHaveLength(0);
  });
});

describe("the consent page while the person has not agreed to the server's documents", () => {
  it("asks for the agreement here, never calls agents switched off, and then shows the question", async () => {
    host.gated = "/api/v1/agents/consent";
    open();
    const step = await screen.findByRole("dialog");
    expect(within(step).getByRole("heading", { name: "Privacy policy" })).toBeTruthy();
    expect(screen.queryByText(/Agents are switched off/)).toBeNull();
    await userEvent.click(within(step).getByRole("button", { name: "I agree" }));
    expect(await screen.findByRole("heading", { level: 1, name: "Let Claude Code work in Parison?" })).toBeTruthy();
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it("goes on by itself when the person agreed in another tab meanwhile", async () => {
    host.gated = "/api/v1/agents/consent";
    host.named = false;
    open();
    expect(await screen.findByRole("heading", { level: 1, name: "Let Claude Code work in Parison?" })).toBeTruthy();
    expect(screen.queryByText(/Agents are switched off/)).toBeNull();
  });

  it("keeps what the person chose when a document is published before they press Allow", async () => {
    const user = userEvent.setup();
    host.fresh = true;
    open();
    await user.click(await screen.findByRole("checkbox", { name: "Sonnenbach" }));
    const name = screen.getByLabelText("Name");
    await user.clear(name);
    await user.type(name, "Helper");
    host.gated = "/api/v1/agents/consent";
    await user.click(screen.getByRole("button", { name: "Allow" }));
    await user.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "I agree" }));
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).toBeNull(), patience(1_000));
    expect((screen.getByLabelText("Name") as HTMLInputElement).value).toBe("Helper");
    expect(screen.queryByText(/Agree to the documents/)).toBeNull();
    await user.click(screen.getByRole("button", { name: "Allow" }));
    await vi.waitFor(() => expect(navigated).toHaveBeenCalledWith(CODE_BACK), patience(1_000));
    const [refused, allowed] = answers();
    expect(answers()).toHaveLength(2);
    expect(allowed).toMatchObject({ name: "Helper" });
    expect(JSON.stringify(allowed)).toContain(PROJECT);
    expect(allowed, "exactly the choices of the refused press").toEqual(refused);
  });

  it("offers signing out, and says so when that fails", async () => {
    host.gated = "/api/v1/agents/consent";
    host.logOut.mockRejectedValueOnce(new Error("unreachable")).mockResolvedValueOnce(true);
    open();
    const step = await screen.findByRole("dialog");
    await userEvent.click(within(step).getByRole("button", { name: "Sign out" }));
    expect((await within(step).findByRole("alert")).textContent).toMatch(/Signing out did not work/);
    await userEvent.click(within(step).getByRole("button", { name: "Sign out" }));
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).toBeNull(), patience(1_000));
    expect(host.logOut).toHaveBeenCalledTimes(2);
  });

  it("asks here about text that signing out would lose, and stays when the person says so", async () => {
    host.gated = "/api/v1/agents/consent";
    keepTextFor("aiko");
    keepText("legal-draft/terms/1", "typed");
    const signOut = vi.fn(async () => undefined);
    host.logOut.mockImplementationOnce((ask) => signOutDocuments("aiko", signOut, ask));
    open();
    await userEvent.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "Sign out" }));
    await userEvent.click(await screen.findByRole("button", { name: "Stay signed in" }));
    expect(await screen.findByRole("button", { name: "I agree" })).toBeTruthy();
    expect(signOut).not.toHaveBeenCalled();
    expect(keptText("legal-draft/terms/1")).toBe("typed");
    forgetTexts();
  });
});

describe("the note on what an agent does with the data", () => {
  it("stands on the consent page before the answer and leads to the legal information in a tab of its own", async () => {
    open();
    expect(await screen.findByText(/What it reads leaves this server/)).toBeTruthy();
    const link = screen.getByRole("link", { name: /How agents work with your data/ });
    expect(link.getAttribute("href")).toBe("/legal#agents");
    expect(link.getAttribute("target")).toBe("_blank");
  });

  it("also leads to the operator's own document on agents, and to no other", async () => {
    const document = { currentLabel: "1", effectiveAt: null, publishedAt: "2026-12-01T00:00:00Z", needsAgreement: false, publicReading: true, language: "en" };
    host.documents = [
      { ...document, slug: "ai", kind: "AGENTS", title: "AI and our drafts" },
      { ...document, slug: "terms", kind: "TERMS", title: "Terms of use" },
    ];
    open();
    expect((await screen.findByRole("link", { name: /AI and our drafts/ })).getAttribute("href")).toBe("/legal/d/ai");
    expect(screen.queryByRole("link", { name: /Terms of use/ })).toBeNull();
  });
});
