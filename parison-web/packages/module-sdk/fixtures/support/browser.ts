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
 * Evaluates an expression in a page of a headless Chromium, for the tests that need a real cascade.
 *
 * @remarks
 * Chromium is driven over its DevTools protocol with Node's own `WebSocket`, so the tests need no browser library.
 * It is found through the `CHROMIUM` environment variable, then at `~/.local/bin/chromium-portable`, then as
 * `chromium` on the `PATH`. Every wait is bounded.
 *
 * On GitHub's runners the browser starts without its sandbox: their Ubuntu forbids the user namespaces that the sandbox
 * needs, so Chromium would not start at all. The pages are the tests' own files and the machine is thrown away after
 * the job. Everywhere else the sandbox stays on.
 *
 * @packageDocumentation
 */

import { type ChildProcess, spawn } from "node:child_process";
import { existsSync, mkdtempSync, rmSync } from "node:fs";
import { homedir, tmpdir } from "node:os";
import { delimiter, join } from "node:path";

import { patience } from "../../src/testing/patience.ts";

/** The longest wait for one step of the browser, in milliseconds. */
const STEP_TIMEOUT = patience(20_000);

/** The longest wait for the browser to end after each signal, in milliseconds. */
const END_TIMEOUT = patience(5_000);

/**
 * Finds a Chromium executable.
 *
 * @returns the executable's path, or `undefined` if none is installed
 */
export function findChromium(): string | undefined {
  const candidates = [process.env["CHROMIUM"], join(homedir(), ".local", "bin", "chromium-portable"),
    ...(process.env["PATH"] ?? "").split(delimiter).flatMap((dir) => [join(dir, "chromium"), join(dir, "chromium-browser")])];
  return candidates.find((candidate) => candidate !== undefined && candidate !== "" && existsSync(candidate));
}

/**
 * Rejects a promise that has not settled in time.
 *
 * @param promise - the promise
 * @param what - what is awaited, for the message
 * @returns the promise's value
 * @throws Error if the promise does not settle within the step timeout
 */
async function bounded<T>(promise: Promise<T>, what: string): Promise<T> {
  let timer: NodeJS.Timeout | undefined;
  const timeout = new Promise<never>((_resolve, reject) => {
    timer = setTimeout(() => reject(new Error(`Chromium did not ${what} within ${STEP_TIMEOUT} ms`)), STEP_TIMEOUT);
  });
  try {
    return await Promise.race([promise, timeout]);
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Waits until a process has ended.
 *
 * @param browser - the process
 * @returns whether it ended within the end timeout
 */
async function ended(browser: ChildProcess): Promise<boolean> {
  if (browser.pid === undefined || browser.exitCode !== null || browser.signalCode !== null) {
    return true;
  }
  return new Promise((resolve) => {
    const onExit = (): void => {
      clearTimeout(timer);
      resolve(true);
    };
    const timer = setTimeout(() => {
      browser.off("exit", onExit);
      resolve(false);
    }, END_TIMEOUT);
    browser.once("exit", onExit);
  });
}

/**
 * Ends a browser and removes its profile.
 *
 * @remarks
 * The browser's helper processes outlive it for a moment and still write into the profile, so the removal is tried
 * again while files keep appearing. A profile that stays is only a leftover directory: it never fails a test, and it
 * never hides the error a test failed with.
 *
 * @param browser - the browser's process
 * @param profile - the profile's directory
 */
async function discard(browser: ChildProcess, profile: string): Promise<void> {
  browser.kill("SIGTERM");
  if (!(await ended(browser))) {
    browser.kill("SIGKILL");
    await ended(browser);
  }
  const deadline = performance.now() + END_TIMEOUT;
  for (;;) {
    try {
      rmSync(profile, { recursive: true, force: true });
      return;
    } catch (error) {
      if (performance.now() > deadline) {
        console.warn(`The browser profile ${profile} stays behind: ${String(error)}`);
        return;
      }
      await new Promise((resolve) => setTimeout(resolve, 50));
    }
  }
}

/**
 * Opens a URL in a fresh headless Chromium at a viewport size and evaluates an expression once the page has loaded.
 *
 * @param chromium - the executable
 * @param url - the page, such as a `file:` URL
 * @param width - the viewport's width in CSS pixels
 * @param height - the viewport's height in CSS pixels
 * @param expression - a JavaScript expression whose value is JSON-serializable
 * @returns the expression's value
 * @throws Error if the browser fails, a step times out or the expression throws
 */
export async function evaluateInPage(chromium: string, url: string, width: number, height: number,
  expression: string): Promise<unknown> {
  const profile = mkdtempSync(join(tmpdir(), "parison-chromium-"));
  const browser = spawn(chromium, ["--headless=new", "--remote-debugging-port=0", `--user-data-dir=${profile}`,
    "--no-first-run", "--allow-file-access-from-files", ...(process.env["GITHUB_ACTIONS"] === "true" ? ["--no-sandbox"] : []),
    "about:blank"], { stdio: ["ignore", "ignore", "pipe"] });
  try {
    let log = "";
    const endpoint = await bounded(new Promise<string>((resolve, reject) => {
      browser.stderr.on("data", (chunk: Buffer) => {
        log += chunk.toString();
        const match = /DevTools listening on (ws:\/\/\S+)/.exec(log);
        if (match?.[1] !== undefined) {
          resolve(match[1]);
        }
      });
      browser.on("exit", (code) => reject(new Error(`Chromium exited with ${code}:\n${log}`)));
    }), "start");
    const port = new URL(endpoint).port;
    const targets = await bounded(fetch(`http://127.0.0.1:${port}/json/list`).then(async (response) =>
      (await response.json()) as { readonly type: string; readonly webSocketDebuggerUrl: string }[]), "list its pages");
    const page = targets.find((target) => target.type === "page");
    if (page === undefined) {
      throw new Error("Chromium opened no page");
    }
    const socket = new WebSocket(page.webSocketDebuggerUrl);
    await bounded(new Promise((resolve, reject) => {
      socket.addEventListener("open", resolve, { once: true });
      socket.addEventListener("error", reject, { once: true });
    }), "accept the connection");
    let next = 0;
    const pending = new Map<number, (message: Record<string, unknown>) => void>();
    const events: ((message: Record<string, unknown>) => void)[] = [];
    socket.addEventListener("message", (event: MessageEvent) => {
      const message = JSON.parse(String(event.data)) as Record<string, unknown>;
      if (typeof message["id"] === "number") {
        pending.get(message["id"])?.(message);
        pending.delete(message["id"]);
      } else {
        events.forEach((listener) => listener(message));
      }
    });
    const call = (method: string, params: Record<string, unknown> = {}): Promise<Record<string, unknown>> =>
      bounded(new Promise((resolve) => {
        next++;
        pending.set(next, resolve);
        socket.send(JSON.stringify({ id: next, method, params }));
      }), `answer ${method}`);
    try {
      await call("Page.enable");
      await call("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 1, mobile: false });
      const loaded = new Promise<void>((resolve) => {
        events.push((message) => {
          if (message["method"] === "Page.loadEventFired") {
            resolve();
          }
        });
      });
      await call("Page.navigate", { url });
      await bounded(loaded, "load the page");
      const answer = await call("Runtime.evaluate", { expression, returnByValue: true });
      const result = answer["result"] as { readonly result?: { readonly value?: unknown };
        readonly exceptionDetails?: unknown } | undefined;
      if (result?.exceptionDetails !== undefined) {
        throw new Error(`The expression threw: ${JSON.stringify(result.exceptionDetails)}`);
      }
      return result?.result?.value;
    } finally {
      socket.close();
    }
  } finally {
    await discard(browser, profile);
  }
}
