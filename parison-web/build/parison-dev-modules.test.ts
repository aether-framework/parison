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
 * Tests of the development plugin that points module UIs at their own development servers.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { createServer as createHttpServer } from "node:http";
import type { Server } from "node:http";
import { dirname, join } from "node:path";
import { after, before, describe, test } from "node:test";
import { fileURLToPath } from "node:url";

import { patience } from "../packages/module-sdk/src/testing/patience.ts";
import { createServer } from "vite";

import { parisonDevModules, parseDevModules, resolveDevModule } from "./parison-dev-modules.ts";

/** The port of the shell's development server under test. */
const PORT = 5221;

/** The port of the fake module server. */
const MODULE_PORT = 5222;

/** A port nobody listens on. */
const CLOSED_PORT = 5223;

/**
 * Returns a fetch function that answers every request with a JSON body.
 *
 * @param body - the body
 * @param status - the status
 * @returns the function
 */
function answering(body: unknown, status = 200): typeof fetch {
  return () => Promise.resolve(new Response(JSON.stringify(body), { status }));
}

describe("parseDevModules", () => {
  test("returns no servers for an unset or blank value", () => {
    assert.deepEqual(parseDevModules(undefined), []);
    assert.deepEqual(parseDevModules(""), []);
    assert.deepEqual(parseDevModules(" , ,"), []);
  });

  test("takes an origin, with or without a trailing slash", () => {
    assert.deepEqual(parseDevModules("core.translation=http://localhost:5174"),
      [{ id: "core.translation", origin: "http://localhost:5174" }]);
    assert.deepEqual(parseDevModules("core.translation=http://localhost:5174/"),
      [{ id: "core.translation", origin: "http://localhost:5174" }]);
    assert.deepEqual(parseDevModules("core.translation=HTTP://LOCALHOST:5174"),
      [{ id: "core.translation", origin: "http://localhost:5174" }]);
    assert.deepEqual(parseDevModules("core.translation=http://[::1]:5174"),
      [{ id: "core.translation", origin: "http://[::1]:5174" }]);
  });

  test("keeps several servers in order and trims blanks", () => {
    assert.deepEqual(parseDevModules(" core.translation = http://localhost:5174 , acme.maps=http://127.0.0.1:5175 "), [
      { id: "core.translation", origin: "http://localhost:5174" },
      { id: "acme.maps", origin: "http://127.0.0.1:5175" },
    ]);
  });

  test("rejects a URL with a path, a query, a fragment or user information", () => {
    for (const location of ["http://localhost:5174/src/index.ts", "http://localhost:5174/base/", "http://localhost:5174/?x=1",
      "http://localhost:5174?", "http://localhost:5174#x", "http://localhost:5174#", "http://user:pw@localhost:5174"]) {
      assert.throws(() => parseDevModules(`core.translation=${location}`), {
        message: `PARISON_DEV_MODULES: "${location}" for core.translation is not an origin; give the module server's `
          + "origin, such as http://localhost:5174, and the shell asks it for the entry",
      }, location);
    }
  });

  test("rejects an item without =", () => {
    assert.throws(() => parseDevModules("core.translation"), {
      message: "PARISON_DEV_MODULES: \"core.translation\" is not of the form <module id>=<origin>",
    });
  });

  test("rejects an invalid module id", () => {
    assert.throws(() => parseDevModules("translation=http://localhost:5174"), {
      message: "PARISON_DEV_MODULES: \"translation\" is not a module id",
    });
  });

  test("rejects a module listed twice", () => {
    assert.throws(() => parseDevModules("core.translation=http://localhost:5174,core.translation=http://localhost:5175"), {
      message: "PARISON_DEV_MODULES: core.translation is listed twice",
    });
  });

  test("rejects two modules on the same server", () => {
    assert.throws(() => parseDevModules("core.translation=http://localhost:5174,core.other=http://localhost:5174/"), {
      message: "PARISON_DEV_MODULES: core.other and core.translation name the same server http://localhost:5174; one "
        + "server serves one module",
    });
  });

  test("rejects a relative URL", () => {
    assert.throws(() => parseDevModules("core.translation=localhost:5174"), {
      message: "PARISON_DEV_MODULES: \"localhost:5174\" for core.translation is not an http or https URL",
    });
    assert.throws(() => parseDevModules("core.translation=/src/index.ts"), {
      message: "PARISON_DEV_MODULES: \"/src/index.ts\" for core.translation is not an absolute URL",
    });
  });

  test("rejects a URL that is not http or https", () => {
    assert.throws(() => parseDevModules("core.translation=file:///tmp/index.js"), {
      message: "PARISON_DEV_MODULES: \"file:///tmp/index.js\" for core.translation is not an http or https URL",
    });
  });
});

describe("resolveDevModule", () => {
  /** The server of these tests. */
  const server = { id: "core.translation", origin: "http://localhost:5174" };

  test("takes the entry from the server's description", async () => {
    assert.deepEqual(await resolveDevModule(server, answering({ module: "core.translation", entry: "src/main.tsx" })),
      { id: "core.translation", origin: "http://localhost:5174", entry: "http://localhost:5174/src/main.tsx" });
    assert.deepEqual(await resolveDevModule(server, answering({ module: "core.translation", entry: "@fs/C:/x/index.ts" })),
      { id: "core.translation", origin: "http://localhost:5174", entry: "http://localhost:5174/@fs/C:/x/index.ts" });
  });

  test("refuses a description of another module", async () => {
    assert.deepEqual(await resolveDevModule(server, answering({ module: "acme.maps", entry: "src/index.ts" })), {
      problem: "core.translation: http://localhost:5174 serves the module acme.maps, not core.translation",
    });
  });

  test("refuses an entry that is not a path on the server", async () => {
    for (const entry of ["/src/index.ts", "http://evil.example/x.js", "", 3, undefined, "//evil.example/x.js"]) {
      const result = await resolveDevModule(server, answering({ module: "core.translation", entry }));
      assert.ok("problem" in result, String(entry));
    }
  });

  test("reports a server that answers with an error or not at all", async () => {
    assert.deepEqual(await resolveDevModule(server, answering({}, 404)), {
      problem: "core.translation: http://localhost:5174/@parison-module.json answered 404; is the module's development "
        + "server running?",
    });
    const closed = await resolveDevModule({ id: "core.translation", origin: `http://127.0.0.1:${CLOSED_PORT}` });
    assert.ok("problem" in closed && closed.problem.includes("cannot be read"), JSON.stringify(closed));
  });
});

describe("parisonDevModules", () => {
  let fixture = "";
  let previous: string | undefined;
  let moduleServer: Server | undefined;

  before(async () => {
    const parent = join(dirname(dirname(fileURLToPath(import.meta.url))), "target", "test-fixtures");
    mkdirSync(parent, { recursive: true });
    fixture = mkdtempSync(join(parent, "dev-modules-"));
    writeFileSync(join(fixture, "index.html"), "<!doctype html><html><head></head><body></body></html>\n");
    previous = process.env["PARISON_DEV_MODULES"];
    moduleServer = createHttpServer((request, response) => {
      response.setHeader("Content-Type", "application/json");
      response.end(request.url === "/@parison-module.json"
        ? JSON.stringify({ formatVersion: 1, module: "core.translation", entry: "web/main.tsx", styles: [], files: [] })
        : "{}");
    });
    await new Promise<void>((resolve, reject) => {
      moduleServer?.once("error", reject);
      moduleServer?.listen(MODULE_PORT, "127.0.0.1", resolve);
    });
  }, { timeout: patience(10_000) });

  after(async () => {
    if (previous === undefined) {
      delete process.env["PARISON_DEV_MODULES"];
    } else {
      process.env["PARISON_DEV_MODULES"] = previous;
    }
    await new Promise((resolve) => moduleServer?.close(resolve) ?? resolve(undefined));
    rmSync(fixture, { recursive: true, force: true });
  }, { timeout: patience(10_000) });

  test("applies only to the development server", () => {
    assert.equal(parisonDevModules().apply, "serve");
  });

  test("serves the entries the module servers describe, without caching, and leaves out the silent ones", {
    timeout: patience(60_000),
  }, async () => {
    process.env["PARISON_DEV_MODULES"] = `core.translation=http://127.0.0.1:${MODULE_PORT},`
      + `acme.maps=http://127.0.0.1:${CLOSED_PORT}`;
    const warnings: string[] = [];
    const server = await createServer({
      root: fixture,
      configFile: false,
      logLevel: "silent",
      customLogger: {
        info: () => undefined, warn: (message: string) => warnings.push(message), warnOnce: () => undefined,
        error: () => undefined, clearScreen: () => undefined, hasErrorLogged: () => false, hasWarned: false,
      },
      plugins: [parisonDevModules()],
      server: { port: PORT, strictPort: true, host: "127.0.0.1", hmr: false, ws: false },
    });
    try {
      await server.listen();
      for (let round = 0; round < 2; round++) {
        const response = await fetch(`http://127.0.0.1:${PORT}/@parison-dev/modules.json?t=${round}`, {
          signal: AbortSignal.timeout(patience(10_000)),
        });
        assert.equal(response.status, 200);
        assert.equal(response.headers.get("content-type"), "application/json");
        assert.equal(response.headers.get("cache-control"), "no-store");
        assert.deepEqual(await response.json(), {
          formatVersion: 1,
          modules: [{ id: "core.translation", origin: `http://127.0.0.1:${MODULE_PORT}`,
            entry: `http://127.0.0.1:${MODULE_PORT}/web/main.tsx` }],
        });
      }
      assert.equal(warnings.length, 1, warnings.join("\n"));
      assert.match(warnings[0] ?? "", /acme\.maps: http:\/\/127\.0\.0\.1:5223\/@parison-module\.json cannot be read/);
    } finally {
      await server.close();
    }
  });

  test("refuses to start with an invalid value", { timeout: patience(60_000) }, async () => {
    process.env["PARISON_DEV_MODULES"] = "translation=http://localhost:5174";
    await assert.rejects(
      createServer({ root: fixture, configFile: false, logLevel: "silent", plugins: [parisonDevModules()] }),
      { message: "PARISON_DEV_MODULES: \"translation\" is not a module id" },
    );
  });
});
