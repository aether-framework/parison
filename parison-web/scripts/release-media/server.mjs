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
 * Starts a Parison server of its own for the recorder, signs in over the REST API and seeds the demo project.
 *
 * @remarks
 * The server gets a fresh data directory and binds to 127.0.0.1 on the port given; it is stopped and its directory
 * removed by {@link stopServer}. The demo project is brought in as a folder of files through
 * `POST /api/v1/projects/import-files`, the way a person brings in a game's folder.
 */

import { spawn } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, openSync, readdirSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

import { zip } from "./files.mjs";
import { harborTmx, textsCsv, tilesetPng, tilesetTsx } from "./harbor.mjs";
import { sleep } from "./cdp.mjs";

/** The password of every account the recorder creates. */
export const PASSWORD = "harbor town release media";

/**
 * Starts the server with the given modules.
 *
 * @param {{ jar: string, modules: string, port: number }} options - the executable jar, the directory of module jars
 *   and the port
 * @returns {Promise<{ base: string, dir: string, proc: import("node:child_process").ChildProcess }>} the running server
 */
export async function startServer({ jar, modules, port }) {
  const base = `http://127.0.0.1:${port}`;
  try {
    await fetch(base, { signal: AbortSignal.timeout(1000) });
    throw new Error(`port ${port} is taken`);
  } catch (error) {
    if (error instanceof Error && error.message.startsWith("port")) {
      throw error;
    }
  }
  const dir = mkdtempSync(join(tmpdir(), "parison-media-server-"));
  mkdirSync(join(dir, "modules"));
  for (const file of readdirSync(modules).filter((name) => name.endsWith(".jar"))) {
    copyFileSync(join(modules, file), join(dir, "modules", file));
  }
  copyFileSync(jar, join(dir, "server.jar"));
  const log = openSync(join(dir, "server.log"), "w");
  const proc = spawn("java", ["-Xmx1500m", "-jar", "server.jar", `--server.port=${port}`, "--server.address=127.0.0.1"], { cwd: dir, stdio: ["ignore", log, log] });
  for (let i = 0; i < 120; i++) {
    await sleep(1000);
    try {
      if ((await fetch(`${base}/api/v1/setup`)).status === 200) {
        return { base, dir, proc };
      }
    } catch {
      // not up yet
    }
  }
  proc.kill();
  throw new Error(`the server did not start; see ${join(dir, "server.log")}`);
}

/**
 * Stops the server and removes its data directory.
 *
 * @param {{ dir: string, proc: import("node:child_process").ChildProcess }} server - the running server
 * @returns {Promise<void>} resolved when it is gone
 */
export async function stopServer(server) {
  server.proc.kill();
  await sleep(1500);
  rmSync(server.dir, { recursive: true, force: true });
}

/** A REST client with its own cookies, as one person. */
export class Api {
  /**
   * Creates a client.
   *
   * @param {string} base - the server's address
   */
  constructor(base) {
    this.base = base;
    this.cookies = {};
  }

  /**
   * Sends a request with the session cookie and the XSRF token.
   *
   * @param {string} method - the HTTP method
   * @param {string} path - the path below the server
   * @param {unknown} [body] - JSON, form data or nothing
   * @returns {Promise<Response>} the response
   */
  async call(method, path, body = undefined) {
    const form = body instanceof FormData;
    const headers = { Cookie: Object.entries(this.cookies).map(([k, v]) => `${k}=${v}`).join("; ") };
    if (this.cookies["XSRF-TOKEN"]) {
      headers["X-XSRF-TOKEN"] = decodeURIComponent(this.cookies["XSRF-TOKEN"]);
    }
    if (body !== undefined && !form) {
      headers["Content-Type"] = "application/json";
    }
    const response = await fetch(this.base + path, { method, headers, body: body === undefined ? undefined : form ? body : JSON.stringify(body), signal: AbortSignal.timeout(300000) });
    for (const cookie of response.headers.getSetCookie()) {
      const [pair] = cookie.split(";");
      const at = pair.indexOf("=");
      this.cookies[pair.slice(0, at)] = pair.slice(at + 1);
    }
    return response;
  }

  /**
   * Sends a request and reads its JSON answer, failing on an error status.
   *
   * @param {string} method - the HTTP method
   * @param {string} path - the path below the server
   * @param {unknown} [body] - JSON, form data or nothing
   * @returns {Promise<any>} the answer
   */
  async json(method, path, body = undefined) {
    const response = await this.call(method, path, body);
    const text = await response.text();
    if (response.status >= 300) {
      throw new Error(`${method} ${path}: ${response.status} ${text.slice(0, 400)}`);
    }
    return text === "" ? null : JSON.parse(text);
  }
}

/**
 * Creates the administrator on a fresh server, signs in, and brings in the demo project.
 *
 * @param {string} base - the server's address
 * @param {string} username - the administrator's name
 * @param {Api} [signedIn] - a client already signed in on a server set up before; then no administrator is created
 * @returns {Promise<{ api: Api, project: { id: string, name: string }, documents: Array<{ id: string, name: string, type: string }> }>}
 *   the signed-in client, the project (with Glazz2D turned on) and its documents
 */
export async function seed(base, username, signedIn = undefined) {
  const api = signedIn ?? new Api(base);
  if (signedIn === undefined) {
    await api.call("GET", "/api/v1/setup");
    await api.json("POST", "/api/v1/setup", { username, displayName: "Ada Harbor", password: PASSWORD });
    await api.call("GET", "/api/v1/setup");
    await api.json("POST", "/api/v1/session", { username, password: PASSWORD });
  }
  const sheet = tilesetPng();
  const archive = zip([
    { name: "Harbor Town/maps/harbor.tmx", data: harborTmx() },
    { name: "Harbor Town/tilesets/harbor.tsx", data: tilesetTsx(sheet.width, sheet.height) },
    { name: "Harbor Town/tilesets/harbor.png", data: sheet.png },
    { name: "Harbor Town/texts/ui.csv", data: textsCsv() },
  ]);
  const form = () => {
    const data = new FormData();
    data.append("files", new Blob([archive], { type: "application/zip" }), "harbor-town.zip");
    return data;
  };
  const preview = await api.json("POST", "/api/v1/projects/import-files/preview", form());
  const choices = {};
  for (const item of preview.items ?? []) {
    if ((item.choice ?? null) === null && (item.claims ?? []).length > 0) {
      choices[item.path] = item.claims[0].key;
    }
  }
  const body = form();
  body.append("name", "Harbor Town");
  if (Object.keys(choices).length > 0) {
    body.append("choices", JSON.stringify(choices));
  }
  await api.json("POST", "/api/v1/projects/import-files", body);
  const projects = await api.json("GET", "/api/v1/projects");
  const project = (projects.items ?? projects).filter((candidate) => candidate.name === "Harbor Town")
    .sort((a, b) => b.createdAt.localeCompare(a.createdAt))[0];
  await api.json("PUT", `/api/v1/projects/${project.id}/modules/core.glazz2d`);
  // People and one refused sign-in, so the security log and the members have something to show.
  for (const [name, display] of [["mara", "Mara Lind"], ["kenji", "Kenji Sato"]]) {
    const created = await api.call("POST", "/api/v1/users", { username: name, displayName: display, password: PASSWORD });
    if (created.status < 300) {
      await api.call("PUT", `/api/v1/projects/${project.id}/members/${name}`, { role: "EDITOR" });
    }
  }
  const stranger = new Api(base);
  await stranger.call("GET", "/api/v1/setup");
  await stranger.call("POST", "/api/v1/session", { username: "mara", password: "not her password" });
  const listed = await api.json("GET", `/api/v1/projects/${project.id}/documents`);
  const documents = (listed.items ?? listed).map((document) => ({ id: document.id, name: document.name, type: document.type }));
  return { api, project, documents };
}

/**
 * Finds the demo project a previous run brought in, so a run against a server set up before does not import it again.
 *
 * @param {Api} api - a signed-in client
 * @returns {Promise<{ api: Api, project: { id: string, name: string }, documents: Array<{ id: string, name: string, type: string }> } | null>}
 *   the newest project named Harbor Town and its documents, or `null` if there is none
 */
export async function findDemo(api) {
  const projects = await api.json("GET", "/api/v1/projects");
  const project = (projects.items ?? projects).filter((candidate) => candidate.name === "Harbor Town")
    .sort((a, b) => b.createdAt.localeCompare(a.createdAt))[0];
  if (project === undefined) {
    return null;
  }
  const listed = await api.json("GET", `/api/v1/projects/${project.id}/documents`);
  const documents = (listed.items ?? listed).map((document) => ({ id: document.id, name: document.name, type: document.type }));
  return { api, project, documents };
}
