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
 * Records the screenshots and clips of Parison's and its core modules' release notes from the real application.
 *
 * @remarks
 * Run it from `parison-web` after building the server and the modules:
 *
 * ```
 * node scripts/record-release-media.mjs \
 *   --server ../parison-server/target/parison-server-0.1.0-exec.jar \
 *   --modules <directory with the module jars> [--only paint-selection,animate-tiles] [--port 18970]
 * ```
 *
 * It starts a server of its own on 127.0.0.1 with a fresh data directory, creates an administrator, brings in the demo
 * project "Harbor Town" (a tileset, a map and a translation table the script draws and writes itself, see
 * `release-media/harbor.mjs`), and drives a headless Chromium (`CHROMIUM`, by default `~/.local/bin/chromium-portable`)
 * through each scenario of `release-media/scenarios.mjs`. Every picture is taken in English, German and Japanese, by
 * day and by night, in a window of 1440 × 900 at a device scale of 2: each picture is the part of the window that
 * shows the feature (its scenario's `region`, 16:10), at twice its size, written as WebP next to the module that
 * declares it, under
 * `META-INF/parison/screenshots/` or `META-INF/parison/clips/`. Clips are encoded by Chromium itself: the frames of the
 * screen are drawn into a canvas and recorded with `MediaRecorder` as VP9 in WebM, without sound, and checked as the
 * server checks them. Nothing else is needed: no ffmpeg, no package.
 *
 * With `--url <address>` instead of `--server` and `--modules`, it records against a server started before, signs in
 * as `ada` and reuses the newest project named Harbor Town, so single scenarios can be recorded again with `--only`.
 * Its own data directory and Chromium's profile go below the system's temporary directory; set `TMPDIR` to keep them
 * elsewhere.
 */

import { mkdirSync, writeFileSync } from "node:fs";
import { homedir, tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { parseArgs } from "node:util";

import { Browser, sleep } from "./release-media/cdp.mjs";
import { recordClip } from "./release-media/clip.mjs";
import { OWNERS, SCENARIOS } from "./release-media/scenarios.mjs";
import { Api, findDemo, PASSWORD, seed, startServer, stopServer } from "./release-media/server.mjs";
import { prepareProject, signIn, VARIANTS, useVariant } from "./release-media/session.mjs";

/** The repository's root, where the media are written. */
const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "..", "..");

/** The largest screenshot and poster file Parison takes, in bytes. */
const MAX_PICTURE = 1024 * 1024;
/** The screenshots of one owner together, in bytes. */
const MAX_PICTURES = 16 * 1024 * 1024;
/** The clips of one owner together, in bytes. */
const MAX_CLIPS = 48 * 1024 * 1024;

/**
 * The file name of one variant.
 *
 * @param {string} name - the screenshot or clip name
 * @param {{ language: string, dark: boolean }} variant - the variant
 * @param {string} suffix - the extension with its dot, such as `.webp`
 * @returns {string} for example `paint-selection.de.dark.webp`
 */
function fileName(name, variant, suffix) {
  return `${name}${variant.language === "en" ? "" : `.${variant.language}`}${variant.dark ? ".dark" : ""}${suffix}`;
}

/**
 * Writes one file below the owner's media directory.
 *
 * @param {string} owner - the owner's key in {@link OWNERS}
 * @param {"screenshots" | "clips"} kind - the directory
 * @param {string} name - the file name
 * @param {Buffer} bytes - the content
 * @param {Map<string, number>} totals - the bytes written so far, by owner and kind
 */
function write(owner, kind, name, bytes, totals) {
  const directory = join(ROOT, OWNERS[owner], "src/main/resources/META-INF/parison", kind);
  mkdirSync(directory, { recursive: true });
  writeFileSync(join(directory, name), bytes);
  const key = `${owner}/${kind}`;
  totals.set(key, (totals.get(key) ?? 0) + bytes.length);
  console.log(`  ${kind}/${name} ${(bytes.length / 1024).toFixed(0)} KiB`);
}

/**
 * Runs the recorder.
 *
 * @returns {Promise<void>} resolved when every picture is written
 */
async function main() {
  const { values } = parseArgs({
    options: {
      server: { type: "string" },
      modules: { type: "string" },
      only: { type: "string" },
      port: { type: "string", default: "18970" },
      url: { type: "string" },
    },
  });
  if (values.url === undefined && (values.server === undefined || values.modules === undefined)) {
    throw new Error("usage: record-release-media.mjs --server <exec jar> --modules <dir> [--only a,b] [--port n]");
  }
  const only = values.only === undefined ? null : new Set(values.only.split(","));
  const chosen = SCENARIOS.filter((scenario) => only === null || only.has(scenario.name));
  const server = values.url === undefined
    ? await startServer({ jar: resolve(values.server), modules: resolve(values.modules), port: Number(values.port) })
    : null;
  const base = values.url ?? server.base;
  const browser = await Browser.launch(process.env.CHROMIUM ?? join(homedir(), ".local/bin/chromium-portable"));
  const totals = new Map();
  const stop = async () => {
    await browser.close();
    if (server !== null) {
      await stopServer(server);
    }
  };
  // Stopped from outside, the recorder still takes its browser and server down with it.
  for (const signal of ["SIGINT", "SIGTERM"]) {
    process.once(signal, () => void stop().finally(() => process.exit(1)));
  }
  try {
    let demo;
    if (server === null) {
      const api = new Api(base);
      await api.call("GET", "/api/v1/setup");
      await api.json("POST", "/api/v1/session", { username: "ada", password: PASSWORD });
      demo = (await findDemo(api)) ?? (await seed(base, "ada", api));
    } else {
      demo = await seed(base, "ada");
    }
    console.log(`demo project ${demo.project.id}`);
    const page = await browser.open({ reducedMotion: false, scale: 2 });
    await signIn(page, base, "ada");
    await prepareProject(page, base, demo);
    console.log("signed in, project prepared");
    const context = { page, base, demo };
    for (const scenario of chosen) {
      console.log(`${scenario.name} (${scenario.owner})`);
      try {
        await record(scenario);
      } catch (error) {
        // What the window showed when a scenario failed tells more than the message.
        const failed = join(tmpdir(), `release-media-failed-${scenario.name}.webp`);
        writeFileSync(failed, await page.picture(80));
        console.log(`  failed; the window is in ${failed}`);
        throw error;
      }
    }
    /**
     * Records one scenario in every variant.
     *
     * @param {(typeof SCENARIOS)[number]} scenario - the scenario
     * @returns {Promise<void>} resolved when its files are written
     */
    async function record(scenario) {
      if (scenario.clip) {
        for (const variant of VARIANTS) {
          await useVariant(page, variant);
          const clip = await recordClip(browser, page, () => scenario.run(context, variant), scenario.region);
          write(scenario.owner, "clips", fileName(scenario.name, variant, ".webm"), clip.webm, totals);
          write(scenario.owner, "clips", fileName(scenario.name, variant, ".poster.webp"), clip.poster, totals);
          console.log(`    ${(clip.durationMs / 1000).toFixed(1)} s`);
          await scenario.reset?.(context);
        }
        return;
      }
      if (!scenario.perVariant) {
        await useVariant(page, VARIANTS[0]);
        await scenario.run(context, VARIANTS[0]);
      }
      for (const variant of VARIANTS) {
        await useVariant(page, variant);
        if (scenario.perVariant) {
          await scenario.run(context, variant);
        } else {
          await scenario.settle?.(context);
        }
        await sleep(700);
        const picture = await page.picture(88, scenario.region);
        if (picture.length > MAX_PICTURE) {
          throw new Error(`${scenario.name} ${variant.language}${variant.dark ? " dark" : ""} is ${picture.length} bytes`);
        }
        write(scenario.owner, "screenshots", fileName(scenario.name, variant, ".webp"), picture, totals);
        if (scenario.perVariant) {
          await scenario.reset?.(context);
        }
      }
      if (!scenario.perVariant) {
        await scenario.reset?.(context);
      }
    }
  } finally {
    await stop();
  }
  for (const [key, bytes] of totals) {
    const limit = key.endsWith("/clips") ? MAX_CLIPS : MAX_PICTURES;
    console.log(`${key}: ${(bytes / 1024 / 1024).toFixed(2)} MiB written in this run${bytes > limit ? " - OVER THE LIMIT" : ""}`);
  }
}

await main();
