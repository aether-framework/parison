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
 * Records a clip of the screen with Chromium alone: the frames of a screencast, played back into a canvas at their
 * own pace and encoded by `MediaRecorder` as silent VP9 in WebM.
 *
 * @remarks
 * The screencast sends a frame whenever the page changes, each with its time. A second page draws them into a
 * canvas of twice the size of the scenario's region at the times they were taken, while `MediaRecorder` encodes the canvas' stream; a canvas stream
 * has no sound, so the file has exactly one track. The result is checked the way the server checks clips (one VP9
 * video track of the canvas' size, a duration of at most 20 seconds, at most 6 MiB), and given a duration where Chromium
 * wrote none.
 */

import { sleep } from "./cdp.mjs";
import { describeWebm, withDuration } from "./webm.mjs";

/** The longest clip Parison takes, in milliseconds. */
const MAX_DURATION = 20000;
/** The largest clip file Parison takes, in bytes. */
const MAX_BYTES = 6 * 1024 * 1024;
/** How long the last picture stays on screen before the clip ends, in milliseconds. */
const HOLD = 1500;

/**
 * Records what a function does on a page.
 *
 * @param {import("./cdp.mjs").Browser} browser - the browser, which opens the encoding page
 * @param {import("./cdp.mjs").Page} page - the page to film
 * @param {() => Promise<void>} run - what happens in the clip
 * @param {[number, number, number, number]} region - the part of the 1440 × 900 window the clip shows, in CSS pixels;
 *   the clip is twice its size, the window's device pixels at a device scale of 2
 * @returns {Promise<{ webm: Buffer, poster: Buffer, durationMs: number }>} the checked clip, its last picture as WebP,
 *   and its duration
 */
export async function recordClip(browser, page, run, region) {
  const width = region[2] * 2;
  const height = region[3] * 2;
  const frames = [];
  page.on("Page.screencastFrame", (params) => {
    frames.push({ data: params.data, time: params.metadata.timestamp * 1000 });
    void page.call("Page.screencastFrameAck", { sessionId: params.sessionId }).catch(() => {});
  });
  await page.call("Page.startScreencast", { format: "jpeg", quality: 92, maxWidth: 2880, maxHeight: 1800, everyNthFrame: 1 });
  await sleep(600);
  const started = Date.now();
  await run();
  await sleep(HOLD);
  await page.call("Page.stopScreencast");
  page.on("Page.screencastFrame", null);
  const poster = await page.picture(88, region);
  if (frames.length === 0) {
    throw new Error("the screencast sent no frame");
  }
  const first = frames[0].time;
  const end = Math.max(frames[frames.length - 1].time - first + HOLD, Date.now() - started);
  if (end > MAX_DURATION) {
    throw new Error(`the clip runs ${end} ms; a clip runs at most ${MAX_DURATION} ms`);
  }
  const webm = await encode(browser, frames.map((frame) => ({ data: frame.data, at: frame.time - first })), end, region);
  const description = describeWebm(webm);
  const [track] = description.tracks;
  if (description.tracks.length !== 1 || track.type !== 1 || track.codec !== "V_VP9" || track.width !== width || track.height !== height) {
    throw new Error(`the clip's tracks are not one VP9 video of ${width} × ${height}: ${JSON.stringify(description.tracks)}`);
  }
  if (description.durationMs === null || description.durationMs > MAX_DURATION) {
    throw new Error(`the clip's duration ${description.durationMs} is missing or too long`);
  }
  if (webm.length > MAX_BYTES) {
    throw new Error(`the clip has ${webm.length} bytes; a clip has at most ${MAX_BYTES}`);
  }
  return { webm, poster, durationMs: description.durationMs };
}

/**
 * Plays frames into a canvas at their times and records it.
 *
 * @param {import("./cdp.mjs").Browser} browser - the browser
 * @param {Array<{ data: string, at: number }>} frames - JPEG frames in base64 and their times from the start, in ms
 * @param {number} end - when the clip ends, in milliseconds from the start
 * @param {[number, number, number, number]} region - the part of the window to draw, in CSS pixels of 1440 × 900
 * @returns {Promise<Buffer>} the WebM file, with a duration
 */
async function encode(browser, frames, end, region) {
  const page = await browser.open({ width: 320, height: 200, reducedMotion: false });
  await page.eval(`window.frames_ = []; true`);
  for (const frame of frames) {
    await page.eval(`(async()=>{const b=await (await fetch("data:image/jpeg;base64,${frame.data}")).blob(); window.frames_.push({at:${frame.at}, image: await createImageBitmap(b)}); return true})()`);
  }
  const encoded = await page.eval(`(async()=>{
    const canvas=document.createElement("canvas"); canvas.width=${region[2] * 2}; canvas.height=${region[3] * 2};
    const g=canvas.getContext("2d");
    const draw=(image)=>{const s=image.width/1440; g.drawImage(image, ${region[0]}*s, ${region[1]}*s, ${region[2]}*s, ${region[3]}*s, 0, 0, canvas.width, canvas.height);};
    draw(window.frames_[0].image);
    const recorder=new MediaRecorder(canvas.captureStream(30),{mimeType:"video/webm;codecs=vp9",videoBitsPerSecond:3000000});
    const parts=[]; recorder.ondataavailable=(e)=>parts.push(e.data);
    const start=performance.now(); recorder.start();
    for (const frame of window.frames_) {
      const wait=frame.at-(performance.now()-start); if (wait>0) await new Promise(r=>setTimeout(r,wait));
      draw(frame.image);
    }
    const rest=${end}-(performance.now()-start); if (rest>0) await new Promise(r=>setTimeout(r,rest));
    recorder.stop(); await new Promise(r=>recorder.onstop=r);
    const duration=performance.now()-start;
    const bytes=new Uint8Array(await new Blob(parts).arrayBuffer());
    let text=""; for (let i=0;i<bytes.length;i+=32768) text+=String.fromCharCode(...bytes.subarray(i,i+32768));
    return {data:btoa(text), duration};
  })()`);
  await browser.send("Target.closeTarget", { targetId: page.targetId }).catch(() => {});
  return withDuration(Buffer.from(encoded.data, "base64"), encoded.duration);
}
