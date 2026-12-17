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
 * The rules and the script player of live demos, shared by the shell's player and `renderDemo`, so a module's test
 * runs the script exactly as the shell does.
 *
 * @packageDocumentation
 */

import { DEMO_LIMITS, DEMO_STEP_MILLIS, type DemoKey, type DemoStep, type DemoTarget, type DemoText } from "../define/demo.ts";

/** The step kinds this SDK knows. */
const KINDS: ReadonlySet<string> = new Set(["pointTo", "click", "type", "press", "hold", "still"]);

/** The keys a `press` may press. */
const KEYS: ReadonlySet<string> = new Set<DemoKey>(["Enter", "Escape", "Tab"]);

/** The pattern of a `data-demo` marker. */
const MARKER_PATTERN = /^[a-z0-9][a-z0-9:._@-]{0,95}$/i;

/**
 * Tells by its first bytes whether an image is of a type, for each type a demo's image may have.
 */
const IMAGE_MAGIC: Readonly<Record<string, (bytes: Uint8Array) => boolean>> = {
  "image/png": (bytes) => [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a].every((byte, at) => bytes[at] === byte),
  "image/jpeg": (bytes) => bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff,
  "image/gif": (bytes) => String.fromCharCode(...bytes.subarray(0, 6)) === "GIF87a" || String.fromCharCode(...bytes.subarray(0, 6)) === "GIF89a",
  "image/webp": (bytes) => String.fromCharCode(...bytes.subarray(0, 4)) === "RIFF" && String.fromCharCode(...bytes.subarray(8, 12)) === "WEBP",
};

/**
 * Lists what is wrong with a demo contribution; an empty list means the shell may play it.
 *
 * @remarks
 * Checks the shape and the bounds that do not depend on the language: a function or key as `load`, at most
 * `DEMO_LIMITS.steps` steps of known kinds, a known key for `press`, holds between 100 and 4000 milliseconds, a pass
 * of at most `DEMO_LIMITS.passMillis`, a `click`, `type` or `press` only after a `pointTo`, at most one `still`, a
 * size within bounds and at most `DEMO_LIMITS.documents` documents. The length of typed text depends on the language
 * and is checked when the step runs.
 *
 * @example
 * ```ts
 * checkDemo({ load, steps: [demo.click()] }); // ["step 1: click comes before any pointTo"]
 * ```
 *
 * @param value - the contribution's value
 * @returns the problems, in plain sentences
 */
export function checkDemo(value: unknown): readonly string[] {
  if (typeof value !== "object" || value === null) {
    return ["a demo is an object with load and steps"];
  }
  const record = value as Readonly<Record<string, unknown>>;
  const problems: string[] = [];
  if (typeof record["load"] !== "function") {
    problems.push("load is not a function");
  }
  const steps = record["steps"];
  if (!Array.isArray(steps) || steps.length === 0) {
    problems.push("steps is not a list of at least one step");
  } else {
    if (steps.length > DEMO_LIMITS.steps) {
      problems.push(`it has ${steps.length} steps, more than ${DEMO_LIMITS.steps}`);
    }
    let pointed = false;
    let stills = 0;
    steps.forEach((raw: unknown, index) => {
      const step = (typeof raw === "object" && raw !== null ? raw : {}) as Readonly<Record<string, unknown>>;
      const at = `step ${index + 1}`;
      const kind = step["kind"];
      if (typeof kind !== "string" || !KINDS.has(kind)) {
        problems.push(`${at}: the kind ${JSON.stringify(kind) ?? String(kind)} is not a step of this shell`);
        return;
      }
      if (kind === "pointTo") {
        const target = targetProblem(step["target"]);
        if (target !== null) {
          problems.push(`${at}: ${target}`);
        }
        pointed = true;
      } else if (kind === "click" || kind === "type" || kind === "press") {
        if (!pointed) {
          problems.push(`${at}: ${kind} comes before any pointTo`);
        }
        if (kind === "type" && !isText(step["text"])) {
          problems.push(`${at}: the text is neither a message key nor a function`);
        }
        if (kind === "press" && (typeof step["key"] !== "string" || !KEYS.has(step["key"]))) {
          problems.push(`${at}: the key ${JSON.stringify(step["key"]) ?? String(step["key"])} is not Enter, Escape or Tab`);
        }
        if (kind === "click" && step["count"] !== undefined && step["count"] !== 1 && step["count"] !== 2) {
          problems.push(`${at}: a click counts 1 or 2`);
        }
      } else if (kind === "hold") {
        const millis = step["millis"];
        if (typeof millis !== "number" || !Number.isFinite(millis) || millis < DEMO_LIMITS.holdMillis.min || millis > DEMO_LIMITS.holdMillis.max) {
          problems.push(`${at}: a hold lasts ${DEMO_LIMITS.holdMillis.min} to ${DEMO_LIMITS.holdMillis.max} milliseconds`);
        }
      } else if (kind === "still") {
        stills += 1;
      }
    });
    if (stills > 1) {
      problems.push(`it marks ${stills} still frames; one at most`);
    }
    const millis = demoMillis(steps as readonly DemoStep[]);
    if (millis > DEMO_LIMITS.passMillis) {
      problems.push(`a pass lasts ${millis} milliseconds, more than ${DEMO_LIMITS.passMillis}`);
    }
  }
  const size = record["size"];
  if (size !== undefined) {
    const box = (typeof size === "object" && size !== null ? size : {}) as Readonly<Record<string, unknown>>;
    for (const side of ["width", "height"]) {
      const length = box[side];
      if (typeof length !== "number" || !Number.isFinite(length) || length < DEMO_LIMITS.size.min || length > DEMO_LIMITS.size.max) {
        problems.push(`the ${side} is not between ${DEMO_LIMITS.size.min} and ${DEMO_LIMITS.size.max} pixels`);
      }
    }
  }
  const zoom = record["zoom"];
  if (zoom !== undefined && (typeof zoom !== "number" || !Number.isFinite(zoom) || zoom < DEMO_LIMITS.zoom.min || zoom > DEMO_LIMITS.zoom.max)) {
    problems.push(`the zoom is not between ${DEMO_LIMITS.zoom.min} and ${DEMO_LIMITS.zoom.max}`);
  }
  const assets = record["assets"];
  if (assets !== undefined && (!Array.isArray(assets) || assets.length > DEMO_LIMITS.documents)) {
    problems.push(`assets is not a list of at most ${DEMO_LIMITS.documents} images`);
  } else if (Array.isArray(assets)) {
    // Each image is small, of a kind a browser shows, holds the bytes its type says, and has an id of its own, since
    // it is loaded with the module's code and the demo's content refers to it by the id.
    const ids = new Set<string>();
    assets.forEach((asset: unknown, index) => {
      const entry = (typeof asset === "object" && asset !== null ? asset : {}) as Readonly<Record<string, unknown>>;
      const bytes = entry["bytes"];
      const mediaType = entry["mediaType"] ?? "image/png";
      const id = entry["id"];
      if (typeof id !== "string" || id === "") {
        problems.push(`asset ${String(index)} has no id`);
      } else if (ids.has(id)) {
        problems.push(`asset ${String(index)} has the id of an earlier asset`);
      } else {
        ids.add(id);
      }
      const sized = bytes instanceof Uint8Array && bytes.length > 0 && bytes.length <= DEMO_LIMITS.assetBytes;
      if (!sized) {
        problems.push(`asset ${String(index)} is not an image of at most ${String(DEMO_LIMITS.assetBytes)} bytes`);
      }
      const magic = typeof mediaType === "string" ? IMAGE_MAGIC[mediaType] : undefined;
      if (magic === undefined) {
        problems.push(`asset ${String(index)} is not a PNG, JPEG, GIF or WebP image`);
      } else if (sized && !magic(bytes)) {
        problems.push(`asset ${String(index)} holds no ${String(mediaType)} bytes`);
      }
    });
  }
  const documents = record["documents"];
  if (documents !== undefined && (!Array.isArray(documents) || documents.length > DEMO_LIMITS.documents)) {
    problems.push(`documents is not a list of at most ${DEMO_LIMITS.documents} documents`);
  }
  return problems;
}

/**
 * Says what is wrong with a step's target.
 *
 * @param target - the target
 * @returns the problem, or `null`
 */
function targetProblem(target: unknown): string | null {
  if (typeof target !== "object" || target === null) {
    return "pointTo names no target";
  }
  const record = target as Readonly<Record<string, unknown>>;
  if ("marker" in record) {
    const marker = record["marker"];
    return typeof marker === "function" || (typeof marker === "string" && MARKER_PATTERN.test(marker)) ? null : "the marker is not a short word";
  }
  if (typeof record["role"] !== "string" || record["role"] === "") {
    return "the target names neither a role nor a marker";
  }
  return isText(record["name"]) ? null : "the target's name is neither a message key nor a function";
}

/**
 * Tells whether a value is demo text.
 *
 * @param text - the value
 * @returns whether it is a key or a function
 */
function isText(text: unknown): boolean {
  return (typeof text === "string" && text !== "") || typeof text === "function";
}

/**
 * Returns how long one pass of a script lasts.
 *
 * @param steps - the script
 * @returns the milliseconds, holds included
 */
export function demoMillis(steps: readonly DemoStep[]): number {
  return steps.reduce((sum, step) => {
    if (step.kind === "hold") {
      return sum + (Number.isFinite(step.millis) ? Math.max(0, step.millis) : 0);
    }
    return sum + (DEMO_STEP_MILLIS[step.kind as keyof typeof DEMO_STEP_MILLIS] ?? 0);
  }, 0);
}

/**
 * Returns the role an element takes from its tag, for the elements a demo points at.
 *
 * @param element - the element
 * @returns the role, or `null` for a tag without one here
 */
function implicitRole(element: Element): string | null {
  const tag = element.tagName.toLowerCase();
  switch (tag) {
    case "button":
      return "button";
    case "a":
      return element.hasAttribute("href") ? "link" : null;
    case "textarea":
      return "textbox";
    case "select":
      return "combobox";
    case "li":
      return "listitem";
    case "ul":
    case "ol":
      return "list";
    case "h1":
    case "h2":
    case "h3":
    case "h4":
    case "h5":
    case "h6":
      return "heading";
    case "input": {
      const type = (element.getAttribute("type") ?? "text").toLowerCase();
      if (type === "checkbox") {
        return "checkbox";
      }
      if (type === "radio") {
        return "radio";
      }
      if (type === "button" || type === "submit" || type === "reset") {
        return "button";
      }
      return type === "hidden" ? null : "textbox";
    }
    default:
      return null;
  }
}

/**
 * Returns an element's role: its explicit `role`, else the one its tag implies.
 *
 * @param element - the element
 * @returns the role, or `null`
 */
export function demoRole(element: Element): string | null {
  const explicit = element.getAttribute("role")?.trim().split(/\s+/)[0];
  return explicit === undefined || explicit === "" ? implicitRole(element) : explicit;
}

/** The roles whose name comes from their content when nothing else names them. */
const NAMED_BY_CONTENT: ReadonlySet<string> = new Set([
  "button", "link", "checkbox", "radio", "switch", "tab", "menuitem", "menuitemcheckbox", "menuitemradio", "option",
  "gridcell", "cell", "columnheader", "rowheader", "row", "heading", "listitem", "treeitem", "tooltip",
]);

/**
 * Collapses white space as an accessible name is compared.
 *
 * @param text - the text
 * @returns the text, trimmed, with every run of white space one space
 */
function collapse(text: string): string {
  return text.replace(/\s+/g, " ").trim();
}

/**
 * Returns an element's text for a name, leaving out what is hidden from assistive technology.
 *
 * @param element - the element
 * @returns the text
 */
function textOf(element: Element): string {
  let text = "";
  for (const node of element.childNodes) {
    if (node.nodeType === 3) {
      text += node.textContent ?? "";
    } else if (node.nodeType === 1) {
      const child = node as Element;
      if (hiddenFromNames(child)) {
        continue;
      }
      const label = child.getAttribute("aria-label");
      text += ` ${label ?? textOf(child)} `;
    }
  }
  return text;
}

/**
 * Tells whether an element is left out of names: hidden from assistive technology, or not displayed.
 *
 * @param element - the element
 * @returns `true` when its text does not count
 */
function hiddenFromNames(element: Element): boolean {
  if (element.getAttribute("aria-hidden") === "true" || element.hasAttribute("hidden")) {
    return true;
  }
  const view = element.ownerDocument.defaultView;
  return view !== null && typeof view.getComputedStyle === "function" && view.getComputedStyle(element).display === "none";
}

/**
 * Returns an element's accessible name, by the parts of the naming rules a demo needs.
 *
 * @remarks
 * In order: `aria-labelledby`, `aria-label`, for a form field its `<label>` (by `for` or around it), its content for
 * the roles named by content, and its `title`. Content hidden with `aria-hidden` does not count.
 *
 * @param element - the element
 * @returns the name, white space collapsed
 */
export function demoName(element: Element): string {
  const labelledBy = element.getAttribute("aria-labelledby");
  if (labelledBy !== null && labelledBy.trim() !== "") {
    const root = element.ownerDocument;
    const parts = labelledBy.trim().split(/\s+/).map((id) => root.getElementById(id)).filter((part): part is HTMLElement => part !== null);
    if (parts.length > 0) {
      return collapse(parts.map((part) => textOf(part)).join(" "));
    }
  }
  const label = element.getAttribute("aria-label");
  if (label !== null && label.trim() !== "") {
    return collapse(label);
  }
  const tag = element.tagName.toLowerCase();
  if (tag === "input" || tag === "textarea" || tag === "select") {
    const id = element.getAttribute("id");
    const labels: Element[] = [];
    if (id !== null && id !== "") {
      for (const candidate of element.ownerDocument.querySelectorAll("label")) {
        if (candidate.getAttribute("for") === id) {
          labels.push(candidate);
        }
      }
    }
    const around = element.closest("label");
    if (around !== null && !labels.includes(around)) {
      labels.push(around);
    }
    const named = collapse(labels.map((each) => textOf(each)).join(" "));
    if (named !== "") {
      return named;
    }
  }
  const role = demoRole(element);
  if (role !== null && NAMED_BY_CONTENT.has(role)) {
    const content = collapse(textOf(element));
    if (content !== "") {
      return content;
    }
  }
  return collapse(element.getAttribute("title") ?? "");
}

/**
 * Finds the element a target names inside a demo's frame.
 *
 * @remarks
 * A marker is found by `data-demo`. A role and a name are compared with every element of that role in document
 * order, the name read in the person's language: the first element whose name is exactly that wins, else the first
 * whose name starts with it and a space. Elements hidden with `aria-hidden` or `hidden` (themselves or above them, up
 * to the frame) are passed over, since a person could not see them.
 *
 * @example
 * ```ts
 * findDemoTarget(frame, demo.role("button", "account.addPasskey"), (text) => t(text));
 * ```
 *
 * @param root - the frame's content
 * @param target - the target
 * @param read - writes a demo text in the person's language
 * @returns the element, or `null` when there is none
 */
export function findDemoTarget(root: Element, target: DemoTarget, read: (text: DemoText) => string): HTMLElement | null {
  if ("marker" in target) {
    const marker = typeof target.marker === "function" ? read(target.marker) : target.marker;
    for (const candidate of root.querySelectorAll<HTMLElement>("[data-demo]")) {
      if (candidate.getAttribute("data-demo") === marker && visible(root, candidate)) {
        return candidate;
      }
    }
    return null;
  }
  const name = collapse(read(target.name));
  let continued: HTMLElement | null = null;
  for (const candidate of root.querySelectorAll<HTMLElement>("*")) {
    if (demoRole(candidate) !== target.role || !visible(root, candidate)) {
      continue;
    }
    const named = demoName(candidate);
    if (named === name) {
      return candidate;
    }
    if (continued === null && name !== "" && named.startsWith(`${name} `)) {
      continued = candidate;
    }
  }
  return continued;
}

/**
 * Tells whether an element shows, as far as the frame is concerned.
 *
 * @param root - the frame's content
 * @param element - the element
 * @returns `false` when it or something between it and the frame is hidden
 */
function visible(root: Element, element: Element): boolean {
  for (let node: Element | null = element; node !== null && node !== root; node = node.parentElement) {
    if (node.getAttribute("aria-hidden") === "true" || node.hasAttribute("hidden")) {
      return false;
    }
  }
  return true;
}

/**
 * Where the drawn pointer stands, in the frame's own coordinates, before it is scaled into the card.
 */
export interface DemoPointer {
  /** Whether it shows. */
  readonly visible: boolean;
  /** The horizontal position of its tip. */
  readonly x: number;
  /** The vertical position of its tip. */
  readonly y: number;
  /** Whether it presses now; the shell draws a ring where it presses. */
  readonly pressed: boolean;
  /** How long the move to this place takes, in milliseconds; 0 to jump. */
  readonly millis: number;
}

/**
 * Why a demo stopped before its end.
 */
export class DemoError extends Error {
  /**
   * Creates the error.
   *
   * @param message - what went wrong, naming the step
   */
  constructor(message: string) {
    super(message);
    this.name = "DemoError";
  }
}

/**
 * What {@link playDemo} needs.
 */
export interface DemoPlayOptions {
  /** The frame's content, where targets are found. */
  readonly root: HTMLElement;
  /** The script. */
  readonly steps: readonly DemoStep[];
  /**
   * Writes a demo text in the person's language: a message key through the contributing module's catalog, a
   * function by calling it with the language.
   *
   * @param text - the text
   * @returns the words
   */
  readonly read: (text: DemoText) => string;
  /**
   * `play` takes every step its time; `still` runs the steps up to the still frame at once, without a pointer, to
   * show the result as a still picture.
   */
  readonly mode: "play" | "still";
  /**
   * Follows the drawn pointer.
   *
   * @param pointer - where it stands
   * @defaultValue nothing is drawn
   */
  readonly onPointer?: (pointer: DemoPointer) => void;
  /**
   * Follows what the script points at, in the frame's own coordinates, in both modes: the place a zoomed card looks
   * at.
   *
   * @param at - the middle of the target
   * @defaultValue nothing follows it
   */
  readonly onTarget?: (at: { readonly x: number; readonly y: number }) => void;
  /** Stops the run; a stopped run settles without an error. */
  readonly signal: AbortSignal;
  /**
   * Waits a number of milliseconds.
   *
   * @param millis - how long
   * @returns a promise that settles then
   * @defaultValue a timer
   */
  readonly wait?: (millis: number) => Promise<void>;
}

/**
 * What a finished run of a script reached.
 */
export interface DemoOutcome {
  /** `done` at the end of the script or its still frame, `stopped` when the signal stopped it first. */
  readonly status: "done" | "stopped";
}

/** How far the pointer steps aside after a press, in CSS pixels of the frame. */
const ASIDE = 18;

/** How often a step looks for its target again while it waits for it to appear, in milliseconds. */
const LOOK_AGAIN = 50;

/**
 * Plays a demo's script against the real elements in its frame.
 *
 * @remarks
 * Each step acts on the real element with real DOM events, so the view below reacts as it would to a person: a click
 * dispatches pointer and mouse events and `click` (twice and `dblclick` for a double click), typing sets the field's
 * value through the element's own setter and dispatches `input` for each character, and a key dispatches `keydown`
 * and `keyup`. The frame is inert, so nothing takes the focus; events reach their elements all the same.
 *
 * While it runs, the frame is sealed: a button in the frame never submits a form around it, and a link in it never
 * leaves the page.
 *
 * A step waits up to `DEMO_LIMITS.findMillis` for its target to appear, then fails with a {@link DemoError} naming the
 * step, as does typed text longer than `DEMO_LIMITS.typeLength` or a `type` with no field under the pointer. The
 * caller shows the illustration instead.
 *
 * @example
 * ```ts
 * const controller = new AbortController();
 * await playDemo({ root: frame, steps, read, mode: "play", onPointer: draw, signal: controller.signal });
 * ```
 *
 * @param options - the frame, the script, how texts read, the mode, the pointer, the signal and the clock
 * @returns a promise of the outcome
 * @throws DemoError if a step cannot be carried out
 */
export async function playDemo(options: DemoPlayOptions): Promise<DemoOutcome> {
  const unseal = seal(options.root);
  try {
    return await runSteps(options);
  } finally {
    unseal();
  }
}

/** Elements a click activates on their own; a click on one never falls through to a label around the frame. */
const ACTIVATABLE = "a[href], area[href], button, input, label, select, summary, textarea";

/** Whether {@link guardDemoScrolling} has replaced the element methods already. */
let scrollingGuarded = false;

/**
 * Keeps a demo's real views from scrolling the page around their frame, for as long as the page lives.
 *
 * @remarks
 * A demo renders a module's real view, and real views scroll what they show into sight: a table brings its active cell
 * into view, a list its chosen row. `scrollIntoView` scrolls every scrollable ancestor, the page included, so each pass
 * of a demo would pull the page back to its card while the person scrolls. Once guarded, `scrollIntoView` on an element
 * inside a demo frame (an element in `[data-demo-frame]`) does nothing, and `focus` there never scrolls; elements
 * anywhere else behave as before. The frame shows what the script points at through its own camera, so nothing in a
 * demo needs the page to move. Calling it again does nothing.
 *
 * @example
 * guardDemoScrolling(); // once, before the first demo renders
 */
export function guardDemoScrolling(): void {
  if (scrollingGuarded || typeof Element === "undefined") {
    return;
  }
  scrollingGuarded = true;
  const inFrame = (element: Element): boolean => element.closest("[data-demo-frame]") !== null;
  const scrollIntoView = Element.prototype.scrollIntoView as ((arg?: boolean | ScrollIntoViewOptions) => void) | undefined;
  if (typeof scrollIntoView === "function") {
    Element.prototype.scrollIntoView = function (this: Element, arg?: boolean | ScrollIntoViewOptions): void {
      if (!inFrame(this)) {
        scrollIntoView.call(this, arg);
      }
    };
  }
  if (typeof HTMLElement !== "undefined") {
    const focus = HTMLElement.prototype.focus;
    HTMLElement.prototype.focus = function (this: HTMLElement, options?: FocusOptions): void {
      focus.call(this, inFrame(this) ? { ...options, preventScroll: true } : options);
    };
  }
}

/**
 * Keeps what a demo's real events do inside its frame while the script runs.
 *
 * @remarks
 * A demo renders inside the page, so a button in it belongs to whatever form surrounds the frame, and a click on it
 * would submit that form; a link in it would leave the page. While the script runs, a submission whose submitter is
 * in the frame but whose form is outside it is stopped before the page sees it, and a click on a link in the frame
 * does nothing but what the view's own handlers do (a router's link sees the click as handled and stays). Forms of the
 * view itself are left alone. A click the script sends that sets off a click outside the frame, as a `<label>` around
 * the frame does for its box, is stopped too, so a demo on a choice card never changes the person's choice; and the
 * focus such a label moves to its box goes back where it was without the page hearing of either move.
 *
 * @param root - the frame
 * @returns a function that lifts the seal
 */
function seal(root: HTMLElement): () => void {
  const document = root.ownerDocument;
  const onSubmit = (event: Event): void => {
    const submitter = (event as SubmitEvent).submitter ?? null;
    if (submitter !== null && root.contains(submitter) && !(event.target instanceof Node && root.contains(event.target))) {
      event.preventDefault();
      event.stopImmediatePropagation();
    }
  };
  const onClick = (event: Event): void => {
    const target = event.target;
    if (target instanceof Element && root.contains(target) && target.closest("a[href]") !== null) {
      event.preventDefault();
    } else if (dispatchingIn.includes(root) && !(target instanceof Node && root.contains(target))) {
      // A click the script dispatched in the frame set off a click outside it, as a label around the frame does for
      // its control: the page never sees it.
      event.preventDefault();
      event.stopImmediatePropagation();
    }
  };
  // A label around the frame also moves the focus to its control; the page never hears of it, and the click puts the
  // focus back where it was.
  const onFocusMove = (event: Event): void => {
    if (dispatchingIn.includes(root) && !(event.target instanceof Node && root.contains(event.target))) {
      event.stopImmediatePropagation();
    }
  };
  // A click on something in the frame that has no activation of its own falls through to the nearest element around
  // it that has one. When that is a `<label>` outside the frame (a choice card), the browser would focus the label's
  // control and scroll the page to it, before any handler could stop it; cancelling the click's default keeps the
  // label from acting while the view's own handlers still run.
  const onLabelActivation = (event: Event): void => {
    if (!dispatchingIn.includes(root) || !(event.target instanceof Element)) {
      return;
    }
    for (let element: Element | null = event.target; element !== null; element = element.parentElement) {
      if (element === root) {
        const outside = root.parentElement?.closest("label") ?? null;
        if (outside !== null) {
          event.preventDefault();
        }
        return;
      }
      if (element.matches(ACTIVATABLE)) {
        return;
      }
    }
  };
  root.addEventListener("click", onLabelActivation);
  document.addEventListener("submit", onSubmit, true);
  document.addEventListener("click", onClick, true);
  document.addEventListener("focusin", onFocusMove, true);
  document.addEventListener("focusout", onFocusMove, true);
  return () => {
    root.removeEventListener("click", onLabelActivation);
    document.removeEventListener("submit", onSubmit, true);
    document.removeEventListener("click", onClick, true);
    document.removeEventListener("focusin", onFocusMove, true);
    document.removeEventListener("focusout", onFocusMove, true);
  };
}

/**
 * Runs the steps of a script; {@link playDemo} with the frame sealed.
 *
 * @param options - the frame, the script, how texts read, the mode, the pointer, the signal and the clock
 * @returns a promise of the outcome
 * @throws DemoError if a step cannot be carried out
 */
async function runSteps(options: DemoPlayOptions): Promise<DemoOutcome> {
  const { root, steps, read, mode, signal } = options;
  const instant = mode === "still";
  const wait = options.wait ?? ((millis: number) => new Promise<void>((resolve) => setTimeout(resolve, millis)));
  const pause = async (millis: number): Promise<void> => {
    if (!instant && millis > 0 && !signal.aborted) {
      await wait(millis);
    }
  };
  const draw = (pointer: DemoPointer): void => {
    if (!instant) {
      options.onPointer?.(pointer);
    }
  };
  let current: HTMLElement | null = null;
  let at: { x: number; y: number } | null = null;
  const stillAt = steps.findIndex((step) => step.kind === "still");
  draw({ visible: false, x: 0, y: 0, pressed: false, millis: 0 });
  for (const [index, step] of steps.entries()) {
    if (signal.aborted) {
      return { status: "stopped" };
    }
    if (instant && index === stillAt) {
      return { status: "done" };
    }
    const label = `step ${index + 1} (${step.kind})`;
    switch (step.kind) {
      case "pointTo": {
        const found = await find(root, step.target, read, signal, instant ? (millis) => new Promise<void>((resolve) => setTimeout(resolve, millis)) : wait);
        if (found === null) {
          if (signal.aborted) {
            return { status: "stopped" };
          }
          throw new DemoError(`${label}: nothing in the frame matches ${describe(step.target, read)}`);
        }
        current = found;
        const target = middleOf(root, found);
        options.onTarget?.(target);
        if (at === null) {
          draw({ visible: false, x: target.x + ASIDE * 2, y: target.y + ASIDE * 2, pressed: false, millis: 0 });
        }
        draw({ visible: true, x: target.x, y: target.y, pressed: false, millis: DEMO_STEP_MILLIS.pointTo });
        at = target;
        await pause(DEMO_STEP_MILLIS.pointTo);
        break;
      }
      case "click": {
        const element = requireCurrent(current, label);
        const point: { x: number; y: number } = at ?? middleOf(root, element);
        draw({ visible: true, x: point.x, y: point.y, pressed: true, millis: 0 });
        await pause(DEMO_STEP_MILLIS.click / 2);
        clickOn(root, element, step.count === 2);
        await settle();
        await pause(DEMO_STEP_MILLIS.click / 2);
        at = { x: point.x + ASIDE, y: point.y + ASIDE };
        draw({ visible: true, x: at.x, y: at.y, pressed: false, millis: 300 });
        break;
      }
      case "type": {
        const field = editableIn(requireCurrent(current, label));
        if (field === null) {
          throw new DemoError(`${label}: no field is under the pointer`);
        }
        const text = read(step.text);
        if (text.length > DEMO_LIMITS.typeLength) {
          throw new DemoError(`${label}: the text has ${text.length} characters, more than ${DEMO_LIMITS.typeLength}`);
        }
        const each = text.length === 0 ? 0 : DEMO_STEP_MILLIS.type / text.length;
        for (const character of text) {
          if (signal.aborted) {
            return { status: "stopped" };
          }
          writeInto(field, field.value + character);
          await settle();
          await pause(each);
        }
        break;
      }
      case "press": {
        const element = requireCurrent(current, label);
        const field = editableIn(element) ?? element;
        field.dispatchEvent(new KeyboardEvent("keydown", { key: step.key, code: step.key, bubbles: true, cancelable: true }));
        field.dispatchEvent(new KeyboardEvent("keyup", { key: step.key, code: step.key, bubbles: true, cancelable: true }));
        await settle();
        await pause(DEMO_STEP_MILLIS.press);
        break;
      }
      case "hold":
        await pause(step.millis);
        break;
      case "still":
        break;
      default:
        throw new DemoError(`${label}: this shell does not know the step`);
    }
  }
  return { status: signal.aborted ? "stopped" : "done" };
}

/**
 * Returns the element the pointer stands on.
 *
 * @param current - the element of the last `pointTo`
 * @param label - the step, for the error
 * @returns the element
 * @throws DemoError if no `pointTo` came first
 */
function requireCurrent(current: HTMLElement | null, label: string): HTMLElement {
  if (current === null) {
    throw new DemoError(`${label}: the pointer points at nothing yet`);
  }
  return current;
}

/**
 * Describes a target for an error.
 *
 * @param target - the target
 * @param read - writes a demo text
 * @returns the description
 */
function describe(target: DemoTarget, read: (text: DemoText) => string): string {
  if ("marker" in target) {
    return `the marker "${typeof target.marker === "function" ? read(target.marker) : target.marker}"`;
  }
  let name: string;
  try {
    name = read(target.name);
  } catch {
    name = String(target.name);
  }
  return `a ${target.role} named "${name}"`;
}

/**
 * Looks for a target until it appears, the time runs out or the run stops.
 *
 * @param root - the frame
 * @param target - the target
 * @param read - writes a demo text
 * @param signal - stops looking
 * @param wait - waits between looks
 * @returns the element, or `null`
 */
async function find(root: HTMLElement, target: DemoTarget, read: (text: DemoText) => string, signal: AbortSignal, wait: (millis: number) => Promise<void>): Promise<HTMLElement | null> {
  for (let waited = 0; ; waited += LOOK_AGAIN) {
    const found = findDemoTarget(root, target, read);
    if (found !== null || signal.aborted || waited >= DEMO_LIMITS.findMillis) {
      return found;
    }
    await wait(LOOK_AGAIN);
  }
}

/**
 * Returns the middle of an element in the frame's own coordinates, before the frame is scaled.
 *
 * @param root - the frame
 * @param element - the element
 * @returns the middle
 */
function middleOf(root: HTMLElement, element: HTMLElement): { x: number; y: number } {
  const frame = root.getBoundingClientRect();
  const box = shownBox(element).getBoundingClientRect();
  const scale = root.offsetWidth > 0 && frame.width > 0 ? frame.width / root.offsetWidth : 1;
  return { x: (box.left + box.width / 2 - frame.left) / scale, y: (box.top + box.height / 2 - frame.top) / scale };
}

/**
 * Returns the element a person sees for a control: a visually hidden box or round choice is seen as its label.
 *
 * @param element - the control
 * @returns the element to point at
 */
function shownBox(element: HTMLElement): HTMLElement {
  const box = element.getBoundingClientRect();
  if (box.width >= 4 && box.height >= 4) {
    return element;
  }
  const label = element.closest("label") ?? (element instanceof HTMLInputElement ? element.labels?.[0] : undefined);
  return label ?? element;
}

/**
 * Clicks an element with the events a mouse sends.
 *
 * @param root - the frame the click happens in
 * @param element - the element
 * @param twice - whether to double-click
 */
function clickOn(root: HTMLElement, element: HTMLElement, twice: boolean): void {
  dispatchingIn.push(root);
  const document = root.ownerDocument;
  const before = document.activeElement;
  try {
    clickEvents(element, twice);
    const after = document.activeElement;
    if (after !== before && after !== null && !root.contains(after)) {
      if (before instanceof HTMLElement && before !== document.body) {
        before.focus({ preventScroll: true });
      } else if (after instanceof HTMLElement) {
        after.blur();
      }
    }
  } finally {
    dispatchingIn.splice(dispatchingIn.lastIndexOf(root), 1);
  }
}

/**
 * The frames whose script dispatches a click right now; while one does, a click outside that frame is one its click
 * set off. Other demos on the page are not affected.
 */
const dispatchingIn: HTMLElement[] = [];

/**
 * Dispatches the events of a click.
 *
 * @param element - the element
 * @param twice - whether to double-click
 */
function clickEvents(element: HTMLElement, twice: boolean): void {
  const box = element.getBoundingClientRect();
  const position = { clientX: box.left + box.width / 2, clientY: box.top + box.height / 2, bubbles: true, cancelable: true, button: 0 };
  const PointerCtor = typeof PointerEvent === "function" ? PointerEvent : MouseEvent;
  const once = (detail: number): void => {
    element.dispatchEvent(new PointerCtor("pointerdown", { ...position, pointerId: 1, isPrimary: true, pointerType: "mouse", buttons: 1 } as PointerEventInit));
    element.dispatchEvent(new MouseEvent("mousedown", { ...position, buttons: 1, detail }));
    element.dispatchEvent(new PointerCtor("pointerup", { ...position, pointerId: 1, isPrimary: true, pointerType: "mouse" } as PointerEventInit));
    element.dispatchEvent(new MouseEvent("mouseup", { ...position, detail }));
    element.dispatchEvent(new MouseEvent("click", { ...position, detail }));
  };
  once(1);
  if (twice) {
    once(2);
    element.dispatchEvent(new MouseEvent("dblclick", { ...position, detail: 2 }));
  }
}

/**
 * Returns the field to type into: the element itself when it takes text, else the first field inside it.
 *
 * @param element - the element under the pointer
 * @returns the field, or `null`
 */
function editableIn(element: HTMLElement): HTMLInputElement | HTMLTextAreaElement | null {
  const takes = (node: Element): node is HTMLInputElement | HTMLTextAreaElement =>
    node.tagName === "TEXTAREA" || (node.tagName === "INPUT" && demoRole(node) === "textbox");
  if (takes(element)) {
    return element;
  }
  for (const node of element.querySelectorAll("input, textarea")) {
    if (takes(node)) {
      return node;
    }
  }
  return null;
}

/**
 * Sets a field's value as typing does: through the element's own value setter, so a controlled field's framework sees
 * the change, then an `input` event.
 *
 * @param field - the field
 * @param value - the new value
 */
function writeInto(field: HTMLInputElement | HTMLTextAreaElement, value: string): void {
  const prototype = field.tagName === "TEXTAREA" ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
  const setter = Object.getOwnPropertyDescriptor(prototype, "value")?.set;
  if (setter === undefined) {
    field.value = value;
  } else {
    setter.call(field, value);
  }
  field.dispatchEvent(new InputEvent("input", { bubbles: true, data: value.slice(-1), inputType: "insertText" }));
}

/**
 * Lets the view below commit what an event changed before the next step looks at it.
 *
 * @returns a promise that settles after the current tasks
 */
function settle(): Promise<void> {
  return new Promise<void>((resolve) => setTimeout(resolve, 0));
}
