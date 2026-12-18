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
 * Tests of the project's agents on the members place, against the real API client over a stubbed `fetch`: who each
 * agent is and whose, how it appears, how its changes land, when it last worked, in the order the server lists them,
 * the empty and failing answers, and a server without the list.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { Project } from "@/api/types";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { ProjectAgentsSection } from "@/routes/project/places/ProjectAgents";
import { patience } from "@parison/module-sdk/testing";

const PROJECT: Project = {
  id: "0193a1b2-0000-7000-8000-00000000000a",
  name: "Sonnenbach",
  description: null,
  role: "VIEWER",
  organization: null,
  createdAt: "2026-11-01T10:00:00Z",
  updatedAt: "2026-11-01T10:00:00Z",
  updatedBy: null,
  version: 1,
  modules: ["core.translation"],
};

/** What the fake server answers for the project's agents, and what it was asked. */
const server = vi.hoisted(() => ({ status: 200, body: [] as unknown, asked: [] as string[] }));

/**
 * Answers the project's agents.
 *
 * @param input - the address
 * @returns the answer
 */
function fakeFetch(input: string): Promise<Response> {
  const path = new URL(input, "http://parison.test").pathname;
  server.asked.push(path);
  if (path !== `/api/v1/projects/${PROJECT.id}/agents`) {
    return Promise.resolve(new Response(JSON.stringify({ title: "Not Found" }), { status: 404, headers: { "Content-Type": "application/problem+json" } }));
  }
  const problem = server.status >= 400;
  return Promise.resolve(new Response(JSON.stringify(problem ? { title: "Failed", detail: "The list failed." } : server.body), {
    status: server.status,
    headers: { "Content-Type": problem ? "application/problem+json" : "application/json" },
  }));
}

beforeEach(() => {
  server.status = 200;
  server.body = [];
  server.asked = [];
  clearResources();
  vi.stubGlobal("fetch", fakeFetch);
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

describe("the project's agents", () => {
  it("name each agent and whose it is, how it appears, how its changes land, its client and its last work", async () => {
    server.body = [
      { id: "a-1", name: "Lektor-Bot", person: { username: "aiko", displayName: "Aiko Tanaka" }, ownParticipant: true, mode: "SUGGEST_FIRST",
        clientName: "Claude Code", lastUsed: new Date(Date.now() - 2 * 3_600_000).toISOString() },
      { id: "a-2", name: "Claude", person: { username: "jonas", displayName: "Jonas Weber" }, ownParticipant: false, mode: "ACCEPT_ALL",
        clientName: "Claude", lastUsed: null },
    ];
    render(<ProjectAgentsSection project={PROJECT} />);
    const section = await screen.findByRole("region", { name: /Agents in this project/ });
    const rows = await within(section).findAllByRole("listitem");
    expect(rows.map((row) => row.textContent)).toEqual([
      "Lektor-BotAiko Tanaka's agentAppears as “Lektor-Bot (for Aiko Tanaka)” · Suggest everything · Signed in with Claude Code · Last worked 2 hours ago",
      "ClaudeJonas Weber's agentAppears as Jonas Weber with a badge · Store everything it may change · Signed in with Claude · Has not worked yet",
    ]);
    expect(within(section).getByRole("heading", { level: 2 }).textContent).toBe("Agents in this project2");
    expect(server.asked).toEqual([`/api/v1/projects/${PROJECT.id}/agents`]);
  });

  it("say that no agent works here and where members connect one", async () => {
    render(<ProjectAgentsSection project={PROJECT} />);
    expect(await screen.findByText("No agent works in this project")).toBeTruthy();
    expect(screen.getByText("Members connect agents on their own Agents page.")).toBeTruthy();
  });

  it("show a failure with a way to try again", async () => {
    server.status = 500;
    render(<ProjectAgentsSection project={PROJECT} />);
    expect(await screen.findByText("The list failed.", { exact: false })).toBeTruthy();
    expect(screen.getByRole("button", { name: /try again/i })).toBeTruthy();
  });

  it("leave the section out on a server that does not list a project's agents", async () => {
    server.status = 405;
    const { container } = render(<ProjectAgentsSection project={PROJECT} />);
    await vi.waitFor(() => expect(server.asked).toHaveLength(1), { timeout: patience(2000) });
    await vi.waitFor(() => expect(container.querySelector("section")).toBeNull(), { timeout: patience(2000) });
    expect(container.textContent).toBe("");
  });
});
