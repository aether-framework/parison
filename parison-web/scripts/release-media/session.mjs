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
 * The recorder's person in the browser: signing in, answering the project's first questions, and switching the
 * interface between the six variants every picture is taken in.
 *
 * @remarks
 * The variants are switched the way a person switches them, without reloading, so whatever a scenario set up stays on
 * the screen: the language through the account menu (its items carry each language's own name, the same in every
 * language), the theme through the operating system's color scheme, which the shell follows while no theme is chosen.
 */

import { find, sleep } from "./cdp.mjs";
import { PASSWORD } from "./server.mjs";

/** The six variants of every picture, English by day first, as Parison names their files. */
export const VARIANTS = Object.freeze([
  { language: "en", dark: false },
  { language: "en", dark: true },
  { language: "de", dark: false },
  { language: "de", dark: true },
  { language: "ja", dark: false },
  { language: "ja", dark: true },
]);

/** Each interface language by the name its menu item shows. */
const NATIVE = { en: "English", de: "Deutsch", ja: "日本語" };

/** The display name of the recorder's person, which names the account menu. */
export const DISPLAY_NAME = "Ada Harbor";

/**
 * Signs the page in as a person, in English, following the system's theme.
 *
 * @param {import("./cdp.mjs").Page} page - the page
 * @param {string} base - the server's address
 * @param {string} username - the person
 * @returns {Promise<void>} resolved when signed in
 */
export async function signIn(page, base, username) {
  await page.go(`${base}/favicon.ico`, 300);
  await page.eval(`localStorage.setItem("parison.language","en"); localStorage.removeItem("parison.theme")`);
  const status = await page.eval(`(async()=>{await fetch("/api/v1/setup");const t=decodeURIComponent((document.cookie.match(/XSRF-TOKEN=([^;]*)/)||[])[1]||"");const r=await fetch("/api/v1/session",{method:"POST",headers:{"Content-Type":"application/json","X-XSRF-TOKEN":t},body:JSON.stringify({username:${JSON.stringify(username)},password:${JSON.stringify(PASSWORD)}})});return r.status})()`);
  if (status >= 300) {
    throw new Error(`signing in failed with ${status}`);
  }
}

/**
 * Answers the project's first questions (every activity, German as the working language) and dismisses the map's
 * first tip, so the scenarios open documents directly.
 *
 * @param {import("./cdp.mjs").Page} page - the signed-in page
 * @param {string} base - the server's address
 * @param {{ project: { id: string }, documents: Array<{ id: string, type: string }> }} demo - the demo project
 * @returns {Promise<void>} resolved when the project's start shows
 */
export async function prepareProject(page, base, demo) {
  await page.go(`${base}/projects/${demo.project.id}`, 4000);
  const unchecked = `[...document.querySelectorAll("input[type=checkbox],[role=checkbox]")].filter(e=>e.getClientRects().length && !(e.checked||e.getAttribute("aria-checked")==="true"))`;
  for (let step = 0; step < 6; step++) {
    if (!(await page.eval(`location.pathname.endsWith("/welcome")`))) {
      break;
    }
    for (let box = 0; box < 12 && (await page.eval(`${unchecked}.length > 0`)); box++) {
      await page.click(`(e=>e.closest("label")||e)(${unchecked}[0])`);
    }
    const german = `[...document.querySelectorAll("input[type=radio],[role=radio]")].find(e=>(e.closest("label")||e).innerText.includes("Deutsch"))`;
    if (await page.eval(`!!(${german}) && ![...document.querySelectorAll("input[type=radio],[role=radio]")].some(e=>e.checked||e.getAttribute("aria-checked")==="true")`)) {
      await page.click(german);
    }
    for (const name of ["Continue", "Start", "Done"]) {
      if (await page.eval(`!!(${find.named(name)})`)) {
        await page.click(find.named(name));
        break;
      }
    }
    await sleep(2500);
  }
  const map = demo.documents.find((document) => document.type === "map");
  await page.go(`${base}/projects/${demo.project.id}/documents/${map.id}`, 5000);
  if (await page.eval(`!!(${find.named("Got it")})`)) {
    await page.click(find.named("Got it"));
  }
}

/**
 * Switches the interface to a variant without reloading.
 *
 * @param {import("./cdp.mjs").Page} page - the page
 * @param {{ language: string, dark: boolean }} variant - the language and theme
 * @returns {Promise<void>} resolved when the interface shows it
 */
export async function useVariant(page, variant) {
  await page.call("Emulation.setEmulatedMedia", { features: [{ name: "prefers-color-scheme", value: variant.dark ? "dark" : "light" }] });
  if ((await page.eval("document.documentElement.lang")) !== variant.language) {
    const account = `[...document.querySelectorAll("button")].find(b=>b.getClientRects().length && (b.innerText||"").includes(${JSON.stringify(DISPLAY_NAME)}))`;
    if (await page.eval(`!!(${account})`)) {
      await page.click(account);
      await page.until(`[...document.querySelectorAll("[role=menuitemradio]")].some(e=>e.innerText.trim()===${JSON.stringify(NATIVE[variant.language])})`, "the language in the account menu", 5000);
      await page.click(`[...document.querySelectorAll("[role=menuitemradio]")].find(e=>e.innerText.trim()===${JSON.stringify(NATIVE[variant.language])})`);
      await sleep(300);
      if (await page.eval(`!!document.querySelector("[role=menu]")`)) {
        await page.key("Escape");
      }
      await page.eval(`document.activeElement instanceof HTMLElement && document.activeElement.blur()`);
    } else {
      await page.eval(`localStorage.setItem("parison.language", ${JSON.stringify(variant.language)})`);
      await page.call("Page.reload", {});
      await sleep(3000);
    }
    await page.until(`document.documentElement.lang === ${JSON.stringify(variant.language)}`, `the interface in ${variant.language}`, 5000);
  }
  await sleep(400);
}
