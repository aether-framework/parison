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
 * A small driver of headless Chromium over the DevTools protocol, with Node's built-in WebSocket and fetch only.
 *
 * @remarks
 * Every wait is bounded: a protocol call that gets no answer in 30 seconds fails, and every wait for the page names
 * what it waited for when it gives up.
 */

import { spawn } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

/**
 * Waits a number of milliseconds.
 *
 * @param {number} ms - the time
 * @returns {Promise<void>} resolved after it
 */
export const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** The keys the recorder presses, with what Chromium needs to know of each. */
const KEYS = {
  Enter: { key: "Enter", code: "Enter", vk: 13, text: "\r" },
  Escape: { key: "Escape", code: "Escape", vk: 27 },
  Shift: { key: "Shift", code: "ShiftLeft", vk: 16 },
  Delete: { key: "Delete", code: "Delete", vk: 46 },
  Home: { key: "Home", code: "Home", vk: 36 },
  End: { key: "End", code: "End", vk: 35 },
  ArrowLeft: { key: "ArrowLeft", code: "ArrowLeft", vk: 37 },
  ArrowRight: { key: "ArrowRight", code: "ArrowRight", vk: 39 },
};

/** One headless Chromium and its protocol connection. */
export class Browser {
  /**
   * Starts Chromium with a profile of its own.
   *
   * @param {string} executable - the Chromium binary
   * @returns {Promise<Browser>} the browser, connected
   */
  static async launch(executable) {
    const port = 19300 + Math.floor(Math.random() * 400);
    const profile = mkdtempSync(join(tmpdir(), "parison-recorder-"));
    const proc = spawn(executable, ["--headless=new", `--remote-debugging-port=${port}`, `--user-data-dir=${profile}`,
      "--hide-scrollbars", "--no-first-run", "--disable-background-timer-throttling", "--disable-renderer-backgrounding",
      "--disable-backgrounding-occluded-windows", "--autoplay-policy=no-user-gesture-required", "about:blank"], { stdio: "ignore" });
    let version;
    for (let i = 0; i < 100 && version === undefined; i++) {
      await sleep(200);
      try {
        version = await (await fetch(`http://127.0.0.1:${port}/json/version`)).json();
      } catch {
        // not up yet
      }
    }
    if (version === undefined) {
      proc.kill();
      throw new Error("Chromium did not start");
    }
    const socket = new WebSocket(version.webSocketDebuggerUrl);
    await new Promise((resolve, reject) => {
      socket.addEventListener("open", resolve, { once: true });
      socket.addEventListener("error", reject, { once: true });
    });
    const browser = new Browser(proc, socket, profile);
    socket.addEventListener("message", (event) => browser.receive(JSON.parse(event.data)));
    return browser;
  }

  /**
   * Wraps a started browser.
   *
   * @param {import("node:child_process").ChildProcess} proc - the Chromium process
   * @param {WebSocket} socket - the protocol connection
   * @param {string} profile - the profile directory, removed on close
   */
  constructor(proc, socket, profile) {
    this.proc = proc;
    this.socket = socket;
    this.profile = profile;
    this.next = 0;
    this.pending = new Map();
    this.pages = new Map();
  }

  /**
   * Routes one protocol message to its call or its page.
   *
   * @param {{ id?: number, sessionId?: string, method?: string, params?: object, error?: { message: string }, result?: object }} message - the message
   */
  receive(message) {
    if (message.id !== undefined) {
      const done = this.pending.get(message.id);
      this.pending.delete(message.id);
      done?.(message);
      return;
    }
    this.pages.get(message.sessionId)?.dispatch(message);
  }

  /**
   * Sends one protocol call and waits for its answer, at most 30 seconds.
   *
   * @param {string} method - the method
   * @param {object} [params] - its parameters
   * @param {string} [sessionId] - the page's session, for page calls
   * @returns {Promise<object>} the result
   */
  send(method, params = {}, sessionId = undefined) {
    return new Promise((resolve, reject) => {
      const id = ++this.next;
      const timer = setTimeout(() => {
        this.pending.delete(id);
        reject(new Error(`no answer to ${method}`));
      }, 30000);
      this.pending.set(id, (message) => {
        clearTimeout(timer);
        if (message.error) {
          reject(new Error(`${method}: ${message.error.message}`));
        } else {
          resolve(message.result);
        }
      });
      this.socket.send(JSON.stringify({ id, method, params, ...(sessionId === undefined ? {} : { sessionId }) }));
    });
  }

  /**
   * Opens a page in a browser context of its own, sized like a 1440 × 900 screen.
   *
   * @param {{ width?: number, height?: number, scale?: number, reducedMotion?: boolean }} [options] - the window
   *   size in CSS pixels and the device pixels per CSS pixel
   * @returns {Promise<Page>} the page
   */
  async open(options = {}) {
    const { browserContextId } = await this.send("Target.createBrowserContext", { disposeOnDetach: true });
    const { targetId } = await this.send("Target.createTarget", { url: "about:blank", browserContextId });
    const { sessionId } = await this.send("Target.attachToTarget", { targetId, flatten: true });
    const page = new Page(this, sessionId);
    page.targetId = targetId;
    this.pages.set(sessionId, page);
    await page.call("Runtime.enable");
    await page.call("Page.enable");
    await page.call("Emulation.setDeviceMetricsOverride", { width: options.width ?? 1440, height: options.height ?? 900, deviceScaleFactor: options.scale ?? 1, mobile: false });
    if (options.reducedMotion !== false) {
      await page.call("Emulation.setEmulatedMedia", { features: [{ name: "prefers-reduced-motion", value: "reduce" }] });
    }
    return page;
  }

  /**
   * Closes Chromium and removes its profile.
   *
   * @returns {Promise<void>} resolved when it is gone
   */
  async close() {
    try {
      await this.send("Browser.close");
    } catch {
      // already gone
    }
    await sleep(300);
    this.proc.kill();
    rmSync(this.profile, { recursive: true, force: true });
  }
}

/** One page of the browser. */
export class Page {
  /**
   * Wraps an attached page.
   *
   * @param {Browser} browser - the browser
   * @param {string} sessionId - the page's session
   */
  constructor(browser, sessionId) {
    this.browser = browser;
    this.sessionId = sessionId;
    this.handlers = new Map();
  }

  /**
   * Hands an event of the page to the function listening for its method.
   *
   * @param {{ method?: string, params?: object }} message - the event
   */
  dispatch(message) {
    this.handlers.get(message.method)?.(message.params);
  }

  /**
   * Listens for one kind of event, replacing an earlier listener; `null` stops listening.
   *
   * @param {string} method - the event's method, such as `Page.screencastFrame`
   * @param {((params: any) => void) | null} handler - what to do with each event
   */
  on(method, handler) {
    if (handler === null) {
      this.handlers.delete(method);
    } else {
      this.handlers.set(method, handler);
    }
  }

  /**
   * Sends a protocol call to the page.
   *
   * @param {string} method - the method
   * @param {object} [params] - its parameters
   * @returns {Promise<object>} the result
   */
  call(method, params = {}) {
    return this.browser.send(method, params, this.sessionId);
  }

  /**
   * Evaluates an expression in the page, awaiting a promise it returns.
   *
   * @param {string} expression - the JavaScript expression
   * @returns {Promise<unknown>} its value
   */
  async eval(expression) {
    const result = await this.call("Runtime.evaluate", { expression, awaitPromise: true, returnByValue: true });
    if (result.exceptionDetails) {
      throw new Error(`in the page: ${result.exceptionDetails.exception?.description ?? result.exceptionDetails.text}`);
    }
    return result.result.value;
  }

  /**
   * Goes to an address and waits for the page to settle.
   *
   * @param {string} url - the address
   * @param {number} [settle] - how long to wait after loading, in milliseconds
   * @returns {Promise<void>} resolved when it has settled
   */
  async go(url, settle = 2500) {
    await this.call("Page.navigate", { url });
    await sleep(settle);
  }

  /**
   * Waits until an expression is true in the page.
   *
   * @param {string} expression - the JavaScript expression
   * @param {string} what - what is waited for, for the message
   * @param {number} [ms] - the longest wait
   * @returns {Promise<void>} resolved when it holds
   */
  async until(expression, what, ms = 15000) {
    const end = Date.now() + ms;
    while (Date.now() < end) {
      if (await this.eval(`!!(${expression})`)) {
        return;
      }
      await sleep(150);
    }
    throw new Error(`waited ${ms} ms for ${what}`);
  }

  /**
   * The center of an element in the page.
   *
   * @param {string} expression - an expression that yields the element
   * @returns {Promise<[number, number]>} its center in viewport pixels
   */
  async center(expression) {
    const rect = await this.eval(`(()=>{const e=${expression}; if(!e) return null; e.scrollIntoView({block:"nearest"}); const r=e.getBoundingClientRect(); return [r.x+r.width/2, r.y+r.height/2]})()`);
    if (rect === null) {
      throw new Error(`no element for ${expression}`);
    }
    return rect;
  }

  /**
   * Moves the pointer.
   *
   * @param {number} x - the horizontal position
   * @param {number} y - the vertical position
   * @param {number} [modifiers] - the held modifier keys as Chromium counts them (8 is Shift)
   * @returns {Promise<void>} resolved when sent
   */
  async move(x, y, modifiers = 0) {
    await this.call("Input.dispatchMouseEvent", { type: "mouseMoved", x, y, modifiers, buttons: this.down ? 1 : 0, button: this.down ? "left" : "none" });
  }

  /**
   * Presses or releases the left button.
   *
   * @param {"mousePressed" | "mouseReleased"} type - press or release
   * @param {number} x - the horizontal position
   * @param {number} y - the vertical position
   * @param {number} [modifiers] - the held modifier keys
   * @returns {Promise<void>} resolved when sent
   */
  async button(type, x, y, modifiers = 0) {
    this.down = type === "mousePressed";
    await this.call("Input.dispatchMouseEvent", { type, x, y, modifiers, button: "left", buttons: this.down ? 1 : 0, clickCount: 1 });
  }

  /**
   * Clicks at a position.
   *
   * @param {number} x - the horizontal position
   * @param {number} y - the vertical position
   * @param {number} [modifiers] - the held modifier keys
   * @returns {Promise<void>} resolved after the click
   */
  async clickAt(x, y, modifiers = 0) {
    await this.move(x, y, modifiers);
    await this.button("mousePressed", x, y, modifiers);
    await this.button("mouseReleased", x, y, modifiers);
    await sleep(250);
  }

  /**
   * Clicks an element.
   *
   * @param {string} expression - an expression that yields the element
   * @returns {Promise<void>} resolved after the click
   */
  async click(expression) {
    const [x, y] = await this.center(expression);
    await this.clickAt(x, y);
  }

  /**
   * Drags with the left button from one point to another in steps, as a hand would.
   *
   * @param {[number, number]} from - where the drag starts
   * @param {[number, number]} to - where it ends
   * @param {{ modifiers?: number, steps?: number, pause?: number }} [options] - held keys, steps and the pause per step
   * @returns {Promise<void>} resolved after the release
   */
  async drag(from, to, options = {}) {
    const { modifiers = 0, steps = 12, pause = 16 } = options;
    await this.move(from[0], from[1], modifiers);
    await this.button("mousePressed", from[0], from[1], modifiers);
    for (let i = 1; i <= steps; i++) {
      await this.move(from[0] + ((to[0] - from[0]) * i) / steps, from[1] + ((to[1] - from[1]) * i) / steps, modifiers);
      await sleep(pause);
    }
    await this.button("mouseReleased", to[0], to[1], modifiers);
    await sleep(250);
  }

  /**
   * Presses a key, with Shift held if asked.
   *
   * @param {string} name - a name from the key table or a single character
   * @param {number} [modifiers] - the held modifier keys
   * @returns {Promise<void>} resolved after the release
   */
  async key(name, modifiers = 0) {
    const known = KEYS[name] ?? { key: name, code: `Key${name.toUpperCase()}`, vk: name.toUpperCase().charCodeAt(0), text: name };
    await this.call("Input.dispatchKeyEvent", { type: known.text ? "keyDown" : "rawKeyDown", key: known.key, code: known.code, windowsVirtualKeyCode: known.vk, text: known.text, modifiers });
    await this.call("Input.dispatchKeyEvent", { type: "keyUp", key: known.key, code: known.code, windowsVirtualKeyCode: known.vk, modifiers });
    await sleep(150);
  }

  /**
   * Types text into the focused field.
   *
   * @param {string} text - the text
   * @returns {Promise<void>} resolved when typed
   */
  async type(text) {
    await this.call("Input.insertText", { text });
    await sleep(150);
  }

  /**
   * Takes a WebP picture of the whole window.
   *
   * @param {number} [quality] - the WebP quality, 0 to 100
   * @param {[number, number, number, number]} [region] - the part of the window to take, as x, y, width and height in
   *   CSS pixels; the picture has the window's device pixels, so twice the size at a device scale of 2
   * @returns {Promise<Buffer>} the picture
   */
  async picture(quality = 88, region = undefined) {
    const clip = region === undefined ? undefined : { x: region[0], y: region[1], width: region[2], height: region[3], scale: 1 };
    const shot = await this.call("Page.captureScreenshot", { format: "webp", quality, captureBeyondViewport: false, ...(clip === undefined ? {} : { clip }) });
    return Buffer.from(shot.data, "base64");
  }
}

/**
 * Expressions that find elements by what a person reads on them.
 */
export const find = {
  /**
   * The nth visible button, menu item, tab, option or link whose text or accessible name is exactly a text.
   *
   * @param {string} text - the text
   * @param {number} [nth] - which of several
   * @returns {string} the expression
   */
  named: (text, nth = 0) =>
    `[...document.querySelectorAll("button,a,[role=menuitem],[role=menuitemradio],[role=menuitemcheckbox],[role=option],[role=radio],[role=tab],[role=checkbox],[role=switch],[role=treeitem],summary")].filter(e=>e.getClientRects().length>0 && ((e.innerText||"").trim()===${JSON.stringify(text)} || (e.getAttribute("aria-label")||"").trim()===${JSON.stringify(text)}))[${nth}]`,
  /**
   * The first visible element of a kind whose accessible name starts with a text.
   *
   * @param {string} text - the start of the name
   * @param {string} [selector] - the kind of element
   * @returns {string} the expression
   */
  startsWith: (text, selector = "button,a,[role=menuitem],[role=tab],[role=treeitem]") =>
    `[...document.querySelectorAll(${JSON.stringify(selector)})].find(e=>e.getClientRects().length>0 && (((e.getAttribute("aria-label")||"")+"").startsWith(${JSON.stringify(text)}) || (e.innerText||"").trim().startsWith(${JSON.stringify(text)})))`,
};
