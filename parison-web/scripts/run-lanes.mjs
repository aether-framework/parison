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
 * Runs npm scripts of the current package in parallel lanes, and fails when any of them fails.
 *
 * @remarks
 * The checks of a web package (license headers, ESLint, the type check, the tests and the builds) do not depend on each
 * other, so running them one after the other wastes most of the machine. Every argument is one lane; a lane runs its
 * scripts, separated by commas, in order, and stops at the first that fails. At most one lane for every two cores runs
 * at a time, because most scripts keep more than one core busy; with enough cores all lanes start together:
 *
 * ```
 * node scripts/run-lanes.mjs check:headers lint typecheck build:packages,docs test:node test:dom build
 * ```
 *
 * Each script's output is buffered and printed in one piece when the script ends, under a line with its name and
 * duration, so the output of parallel scripts never interleaves. Every lane runs to its end even when another fails,
 * so one run reports every failure; the exit code is 1 when any script failed. The scripts run through the npm that
 * started this script (`npm_execpath`), so the lanes work the same on every platform.
 *
 * @packageDocumentation
 */

import { spawn } from "node:child_process";
import { availableParallelism } from "node:os";
import { performance } from "node:perf_hooks";

const lanes = process.argv.slice(2).map((lane) => lane.split(",").filter((script) => script.length > 0));
if (lanes.length === 0 || lanes.some((lane) => lane.length === 0)) {
  console.error("Usage: node run-lanes.mjs <script[,script…]> …");
  process.exit(2);
}

/** The npm command line that runs a script: the npm that started this script, or `npm` from the path. */
const npm = process.env.npm_execpath === undefined
  ? { command: process.platform === "win32" ? "npm.cmd" : "npm", prefix: [] }
  : { command: process.execPath, prefix: [process.env.npm_execpath] };

/**
 * Runs one npm script with its output buffered, and prints the output when the script ends.
 *
 * @param script - the name of the npm script
 * @returns whether the script succeeded
 */
function run(script) {
  const started = performance.now();
  return new Promise((resolve) => {
    const child = spawn(npm.command, [...npm.prefix, "run", "--silent", script], {
      stdio: ["ignore", "pipe", "pipe"],
      shell: npm.prefix.length === 0 && process.platform === "win32",
    });
    const output = [];
    child.stdout.on("data", (chunk) => output.push(chunk));
    child.stderr.on("data", (chunk) => output.push(chunk));
    child.on("error", (error) => output.push(Buffer.from(`${error.message}\n`)));
    child.on("close", (code, signal) => {
      const seconds = ((performance.now() - started) / 1000).toFixed(1);
      const succeeded = code === 0;
      const status = succeeded ? "done" : `FAILED (${signal ?? `exit code ${code}`})`;
      process.stdout.write(`> ${script}: ${status} in ${seconds} s\n${Buffer.concat(output).toString()}`);
      resolve(succeeded);
    });
  });
}

/**
 * Runs the scripts of one lane in order, up to the first that fails.
 *
 * @param lane - the script names
 * @returns whether every script succeeded
 */
async function runLane(lane) {
  for (const script of lane) {
    if (!(await run(script))) {
      return false;
    }
  }
  return true;
}

/** The lanes that have not started yet, in the order they were given. */
const waiting = [...lanes];

/** Whether every lane so far succeeded. */
let succeeded = true;

/**
 * Runs one waiting lane after another until none is left.
 */
async function work() {
  for (let lane = waiting.shift(); lane !== undefined; lane = waiting.shift()) {
    if (!(await runLane(lane))) {
      succeeded = false;
    }
  }
}

await Promise.all(Array.from({ length: Math.max(1, Math.floor(availableParallelism() / 2)) }, work));
if (!succeeded) {
  process.exitCode = 1;
}
