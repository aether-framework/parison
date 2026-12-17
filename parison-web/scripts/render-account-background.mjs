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
 * Renders the still image of the account screens' background from the shader itself.
 *
 * @remarks
 * The image is shown where the shader does not run (no WebGL 2, small touch devices, a device too slow even at the
 * lowest quality step). It shows the shader at the same moment the renderer freezes on for reduced motion, so both
 * fallbacks look alike. Run it after changing `src/components/background/glassShader.ts`:
 *
 * ```
 * CHROMIUM=/path/to/chromium node scripts/render-account-background.mjs
 * ```
 *
 * It starts the given Chromium headless, draws the shader with three octaves at time 12 seconds, once at 1920 × 1200
 * for landscape screens and once at 1080 × 1920 for portrait ones (where the light rises from below the card), and
 * writes the canvases as WebP to `src/assets/account-background.webp` and `account-background-portrait.webp`. Not
 * part of the build.
 *
 * @packageDocumentation
 */

import { spawn } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

/** The directory of this package. */
const packageRoot = join(dirname(fileURLToPath(import.meta.url)), "..");

/** The moment the still image shows; the renderer's frozen time. */
const FROZEN_TIME_SECONDS = 12;

const source = readFileSync(join(packageRoot, "src/components/background/glassShader.ts"), "utf8");
const [vertex, fragment] = [...source.matchAll(/= `([\s\S]*?)`;/g)].map((match) => match[1]);

/**
 * Builds the page that draws the shader at one size.
 *
 * @param {number} width - the width in pixels
 * @param {number} height - the height in pixels
 * @returns {string} the page
 */
const page = (width, height) => `<!doctype html><meta charset="utf-8"><canvas id="c" width="${width}" height="${height}"></canvas><script>
const canvas = document.getElementById("c");
const gl = canvas.getContext("webgl2", { preserveDrawingBuffer: true });
function stage(type, text) { const s = gl.createShader(type); gl.shaderSource(s, text); gl.compileShader(s); return s; }
const program = gl.createProgram();
gl.attachShader(program, stage(gl.VERTEX_SHADER, ${JSON.stringify(vertex)}));
gl.attachShader(program, stage(gl.FRAGMENT_SHADER, ${JSON.stringify(fragment)}));
gl.linkProgram(program);
gl.useProgram(program);
gl.viewport(0, 0, ${width}, ${height});
gl.uniform2f(gl.getUniformLocation(program, "uResolution"), ${width}, ${height});
gl.uniform1f(gl.getUniformLocation(program, "uTime"), ${FROZEN_TIME_SECONDS});
gl.uniform1i(gl.getUniformLocation(program, "uOctaves"), 3);
gl.drawArrays(gl.TRIANGLES, 0, 3);
document.title = canvas.toDataURL("image/webp", 0.88);
</script>`;

const chromium = process.env.CHROMIUM;
if (chromium === undefined) {
  throw new Error("Set CHROMIUM to a Chromium executable");
}
const port = 9333;
const browser = spawn(chromium, ["--headless=new", `--remote-debugging-port=${port}`, "--ignore-gpu-blocklist",
  "about:blank"], { stdio: "ignore" });
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

try {
  let target;
  for (let attempt = 0; attempt < 50 && target === undefined; attempt++) {
    await sleep(200);
    try {
      const targets = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
      target = targets.find((candidate) => candidate.type === "page");
    } catch {
      // The browser is still starting.
    }
  }
  if (target === undefined) {
    throw new Error("Chromium did not start");
  }
  const socket = new WebSocket(target.webSocketDebuggerUrl);
  await new Promise((resolve) => socket.addEventListener("open", resolve, { once: true }));
  let next = 0;
  const waiting = new Map();
  socket.addEventListener("message", (event) => {
    const message = JSON.parse(event.data);
    waiting.get(message.id)?.(message);
    waiting.delete(message.id);
  });
  const call = (method, params = {}) => new Promise((resolve) => {
    next += 1;
    waiting.set(next, resolve);
    socket.send(JSON.stringify({ id: next, method, params }));
  });

  for (const [width, height, file] of [[1920, 1200, "account-background.webp"],
    [1080, 1920, "account-background-portrait.webp"]]) {
    await call("Page.navigate", { url: `data:text/html;base64,${Buffer.from(page(width, height)).toString("base64")}` });
    let image = "";
    for (let attempt = 0; attempt < 100 && !image.startsWith("data:image/webp"); attempt++) {
      await sleep(200);
      const answer = await call("Runtime.evaluate", { expression: "document.title", returnByValue: true });
      image = answer.result?.result?.value ?? "";
    }
    if (!image.startsWith("data:image/webp")) {
      throw new Error("The shader did not render; does this Chromium support WebGL 2?");
    }
    writeFileSync(join(packageRoot, "src/assets", file), Buffer.from(image.split(",")[1], "base64"));
    console.log(`Wrote src/assets/${file}`);
  }
  socket.close();
} finally {
  browser.kill();
}
