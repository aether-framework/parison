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
 * Live demos: a module's real view, rendered by the shell against demo data in a sealed frame, with a short script
 * that points at a real control, presses it and lets the real result appear. Contributed through the shell's slot
 * `shell/demo@1`, and named by an activity or a release entry beside its illustration.
 *
 * @remarks
 * A demo is always current with the interface it shows: it is that interface, in the person's language and theme.
 * The shell owns everything around it: the frame, the scaling, the drawn pointer, when it plays, the pause control
 * and what is shown instead when it cannot run (the illustration). A module supplies the component, the demo data and
 * the script; it never animates anything itself.
 *
 * The frame is sealed: the shell renders it `inert` and hidden from assistive technology, so nobody can focus or
 * operate it, and its data comes from an in-memory demo host. Nothing a demo does reaches the server: documents and
 * preferences are the ones the demo seeds, and every change stays in the frame until it is shown again.
 *
 * Within major 1, new optional fields and new step kinds may be added; a shell that meets a step kind it does not
 * know shows the illustration instead.
 *
 * @packageDocumentation
 */

import type { ComponentType } from "react";

import type { PreferenceValues, ProjectLanguages, ProjectRole, WorkingLanguage } from "../contracts/context.ts";
import type { DocumentTypeRef } from "../contracts/module.ts";

/**
 * The bounds every demo keeps, checked by the shell and by `renderDemo`.
 *
 * @category Define
 */
export const DEMO_LIMITS: {
  /** The most steps a script has. */
  readonly steps: number;
  /** The longest pass of a script, in milliseconds, holds included. */
  readonly passMillis: number;
  /** How long the component may take to load, in milliseconds. */
  readonly loadMillis: number;
  /** How long a step waits for its target to appear, in milliseconds. */
  readonly findMillis: number;
  /** The shortest and the longest `hold`, in milliseconds. */
  readonly holdMillis: { readonly min: number; readonly max: number };
  /** The longest text one `type` step writes, in characters. */
  readonly typeLength: number;
  /** The smallest and the largest natural width and height of the frame, in CSS pixels. */
  readonly size: { readonly min: number; readonly max: number };
  /** The most documents a demo seeds. */
  readonly documents: number;
  /** The smallest and the largest zoom. */
  readonly zoom: { readonly min: number; readonly max: number };
  /** The most bytes one image a demo seeds holds. */
  readonly assetBytes: number;
} = Object.freeze({
  steps: 24,
  passMillis: 12_000,
  loadMillis: 5_000,
  findMillis: 2_000,
  holdMillis: Object.freeze({ min: 100, max: 4_000 }),
  typeLength: 60,
  size: Object.freeze({ min: 240, max: 1_440 }),
  documents: 16,
  zoom: Object.freeze({ min: 1, max: 3 }),
  assetBytes: 256 * 1024,
});

/**
 * How long each step of a script lasts, in milliseconds; `hold` lasts what it says.
 *
 * @category Define
 */
export const DEMO_STEP_MILLIS: {
  /** The pointer moves to its target. */
  readonly pointTo: number;
  /** The pointer presses where it is. */
  readonly click: number;
  /** Text is written into the field under the pointer, one character after another. */
  readonly type: number;
  /** A key is pressed in the field under the pointer. */
  readonly press: number;
  /** Marks the still frame; takes no time. */
  readonly still: number;
} = Object.freeze({ pointTo: 600, click: 300, type: 1_200, press: 300, still: 0 });

/**
 * Text a demo names: a key of the contributing module's messages (Parison's own catalog for the shell's demos), or a
 * function that writes it in a language.
 *
 * @remarks
 * A key is read in the person's language exactly as the view reads it, so a target named by a key follows the
 * interface's translations. Use a function for text with values, such as a label that names a character, or for demo
 * data that is the same in every language:
 *
 * ```ts
 * const speakerOfBram = (language: string) =>
 *   messages.translate("cast.fieldOf", { field: messages.translate("cast.speaker", undefined, language), name: "Bram" }, language);
 * const literal = () => "BRAM";
 * ```
 *
 * @category Define
 */
export type DemoText = string | ((language: string) => string);

/**
 * What a step points at: an element of the real view.
 *
 * @remarks
 * Prefer a role and an accessible name: the script then follows the real interface, its labels and their
 * translations, and a renamed button makes the demo fail in the module's tests instead of pointing at nothing. A
 * marker is for what has no name of its own, such as an empty cell of a grid; put `data-demo="<marker>"` on it in the
 * view.
 *
 * @category Define
 */
export type DemoTarget = DemoRoleTarget | DemoMarkerTarget;

/**
 * An element found by its accessible role and name, such as the button "Add a passkey".
 *
 * @category Define
 */
export interface DemoRoleTarget {
  /** The ARIA role, explicit or implied by the element: `button`, `link`, `textbox`, `checkbox`, `gridcell`, …. */
  readonly role: string;
  /**
   * The accessible name, compared after collapsing white space: an element whose name is exactly this wins; else one
   * whose name starts with it followed by a space, such as a button whose name goes on with a shortcut hint.
   */
  readonly name: DemoText;
}

/**
 * An element found by its `data-demo` marker.
 *
 * @category Define
 */
export interface DemoMarkerTarget {
  /**
   * The value of the element's `data-demo` attribute, or a function that writes it for a language, for a demo that
   * points at another element in another language; a string here is never a message key.
   */
  readonly marker: string | ((language: string) => string);
}

/**
 * The keys a `press` step may press.
 *
 * @category Define
 */
export type DemoKey = "Enter" | "Escape" | "Tab";

/**
 * One step of a demo's script, from the shell's fixed presets.
 *
 * @remarks
 * - `pointTo` moves the drawn pointer to the middle of the target; the first one fades it in. It is the element the
 *   next `click`, `type` and `press` act on.
 * - `click` presses the pointer and clicks the element under it, with the real mouse events (`count: 2` for a double
 *   click); the pointer then steps aside, down and to the right, so the result stays visible.
 * - `type` writes text into the field under the pointer, one character after another, as input events.
 * - `press` presses a key in the field under the pointer, such as Enter to commit what was typed.
 * - `hold` waits; nothing moves.
 * - `still` marks the frame shown while the demo does not play; without it, the state after the last step.
 *
 * @category Define
 */
export type DemoStep =
  | { readonly kind: "pointTo"; readonly target: DemoTarget }
  | { readonly kind: "click"; readonly count?: 1 | 2 }
  | { readonly kind: "type"; readonly text: DemoText }
  | { readonly kind: "press"; readonly key: DemoKey }
  | { readonly kind: "hold"; readonly millis: number }
  | { readonly kind: "still" };

/**
 * A document the demo host holds.
 *
 * @category Define
 */
export interface DemoDocument {
  /** The module that owns it; the contributing module when left out. */
  readonly module?: string;
  /** The document type's name within its module. */
  readonly type: string;
  /**
   * The document's name.
   *
   * @defaultValue the type's name
   */
  readonly name?: string;
  /** The content, as the server would hold it; the view's `parse` applies to it. */
  readonly content: unknown;
}

/**
 * The document the demo's view edits, opened for it as the shell opens a document for a view.
 *
 * @typeParam T - the content
 * @category Define
 */
export interface DemoViewDocument<T> {
  /** The document type, as the view uses it. */
  readonly type: DocumentTypeRef<T>;
  /** The content. */
  readonly content: T;
  /**
   * The document's name.
   *
   * @defaultValue the type's name
   */
  readonly name?: string;
  /**
   * Whether the document is stored in parts, as a type declared with parts is (a map's head, chunks and buckets):
   * the content is then `{ head, parts }`, the view opens it with its head alone and reads the parts, and live edits
   * land in the demo's own parts, as they would on the server.
   *
   * @defaultValue `false`
   */
  readonly parted?: boolean;
}

/**
 * What a module contributes to `shell/demo@1`: one live demo of its real view.
 *
 * @remarks
 * The contribution's id is the demo's name, which the module's activities and release entries name in Java with
 * `demo(name)` beside their illustration. The shell renders the component at its natural `size`, scales it into the
 * card and plays the script while the card is the one that should move; it shows the illustration instead when the
 * module is not enabled in the project, the demo fails, a target cannot be found, or a step is unknown.
 *
 * With a `document`, the component is a document view: it renders inside a view scope on that document, as in the
 * editor, and `useDocument` works as there. Without one, it renders like a place and reads the module's documents
 * from `documents`. Either way the host is the demo host: no request reaches the server, toasts and confirmations
 * stay in the frame, and changes are forgotten when the demo starts again.
 *
 * @example
 * ```ts
 * // acme.npc: give a line its speaker in the real cast editor
 * contribute("shell/demo@1", "link-speaker", {
 *   load: async () => (await import("./CastEditor.tsx")).CastEditor,
 *   document: demoDocument(CAST, { characters: [{ id: BRAM, name: "Bram", role: "Blacksmith" }] }),
 *   steps: [
 *     demo.pointTo(demo.role("textbox", speakerOfBram)),
 *     demo.click(),
 *     demo.type(() => "BRAM"),
 *     demo.still(),
 *     demo.hold(1800),
 *   ],
 * });
 * ```
 *
 * @category Define
 */
export interface DemoContribution {
  /**
   * Loads the component that renders the module's real view.
   *
   * @returns the component; it receives no properties
   */
  readonly load: () => Promise<ComponentType>;
  /** The script, at most {@link DEMO_LIMITS}.steps steps and {@link DEMO_LIMITS}.passMillis per pass. */
  readonly steps: readonly DemoStep[];
  /**
   * The frame's natural size in CSS pixels, at which the view lays itself out before the shell scales it into a card;
   * keep the 16:10 of a card so nothing is cropped.
   *
   * @defaultValue 720 × 450
   */
  readonly size?: { readonly width: number; readonly height: number };
  /**
   * How far the card looks into the frame, from 1 to 3: at 2, the card shows a quarter of the frame, twice as large,
   * and follows the pointer as a camera does, ending on the result. Use it for a view that needs its full size to lay
   * itself out, such as an editor with panes, whose one changing control would be too small to read in a card.
   *
   * @defaultValue 1, the whole frame
   */
  readonly zoom?: number;
  /**
   * The document the view edits.
   *
   * @defaultValue none: the component renders like a place
   */
  readonly document?: DemoViewDocument<unknown>;
  /**
   * More documents in the demo project, such as the casts a column reads.
   *
   * @defaultValue none
   */
  readonly documents?: readonly DemoDocument[];
  /**
   * The person's role in the demo project.
   *
   * @defaultValue `EDITOR`
   */
  readonly role?: ProjectRole;
  /**
   * The demo project's languages.
   *
   * @defaultValue none
   */
  readonly projectLanguages?: ProjectLanguages;
  /**
   * The language the person works in.
   *
   * @defaultValue `null`
   */
  readonly workingLanguage?: WorkingLanguage;
  /**
   * The activities the person chose, each `<module id>:<activity id>`.
   *
   * @defaultValue `null`, as for someone who has not chosen
   */
  readonly personActivities?: readonly string[] | null;
  /**
   * Stored preferences by namespace, those of the project.
   *
   * @defaultValue none stored
   */
  readonly preferences?: Readonly<Record<string, PreferenceValues>>;
  /**
   * Images of the project the demo's view shows, such as the sheet of a tileset, with their real pixels: the demo
   * reads them through `useAssetBitmaps` like the project's files, and the browser decodes them.
   *
   * @defaultValue none
   */
  readonly assets?: readonly DemoAsset[];
}

/**
 * An image a live demo's view shows, held in the demo's own project.
 *
 * @category Define
 */
export interface DemoAsset {
  /** The file id the demo's content refers to. */
  readonly id: string;
  /** The name with its extension, such as `meadow.png`. */
  readonly name: string;
  /** The width in pixels. */
  readonly width: number;
  /** The height in pixels. */
  readonly height: number;
  /**
   * What the bytes are.
   *
   * @defaultValue `image/png`
   */
  readonly mediaType?: string;
  /** The image's bytes; keep them small, a demo is loaded with the module's code. */
  readonly bytes: Uint8Array;
}

/**
 * Types the document a demo's view edits.
 *
 * @example
 * ```ts
 * document: demoDocument(CAST, { characters: [] }),
 * document: demoDocument(MAP, { head, parts }, "Village", { parted: true }),
 * ```
 *
 * @typeParam T - the content
 * @param type - the document type
 * @param content - the content; `{ head, parts }` for a document stored in parts
 * @param name - the document's name
 * @param options - `parted` for a type stored in parts
 * @returns the document
 * @category Define
 */
export function demoDocument<T>(
  type: DocumentTypeRef<T>,
  content: NoInfer<T>,
  name?: string,
  options: { readonly parted?: boolean } = {},
): DemoViewDocument<unknown> {
  return Object.freeze({
    type,
    content,
    ...(name === undefined ? {} : { name }),
    ...(options.parted === true ? { parted: true } : {}),
  }) as DemoViewDocument<unknown>;
}

/**
 * The step and target builders of a demo's script.
 *
 * @example
 * ```ts
 * steps: [
 *   demo.pointTo(demo.role("button", "account.addPasskey")),
 *   demo.click(),
 *   demo.still(),
 *   demo.hold(1800),
 * ]
 * ```
 *
 * @category Define
 */
export const demo: {
  /**
   * Moves the pointer to an element.
   *
   * @param target - the element
   * @returns the step
   */
  readonly pointTo: (target: DemoTarget) => DemoStep;
  /**
   * Presses the pointer and clicks the element under it.
   *
   * @param count - 2 for a double click
   * @returns the step
   * @defaultValue a single click
   */
  readonly click: (count?: 1 | 2) => DemoStep;
  /**
   * Writes text into the field under the pointer.
   *
   * @param text - the text, at most {@link DEMO_LIMITS}.typeLength characters
   * @returns the step
   */
  readonly type: (text: DemoText) => DemoStep;
  /**
   * Presses a key in the field under the pointer.
   *
   * @param key - the key
   * @returns the step
   */
  readonly press: (key: DemoKey) => DemoStep;
  /**
   * Waits.
   *
   * @param millis - how long, from 100 to 4000 milliseconds
   * @returns the step
   */
  readonly hold: (millis: number) => DemoStep;
  /**
   * Marks the still frame.
   *
   * @returns the step
   */
  readonly still: () => DemoStep;
  /**
   * Names an element by its role and accessible name.
   *
   * @param role - the role
   * @param name - the accessible name
   * @returns the target
   */
  readonly role: (role: string, name: DemoText) => DemoTarget;
  /**
   * Names an element by its `data-demo` marker.
   *
   * @param marker - the marker, or a function that writes it for a language
   * @returns the target
   */
  readonly marker: (marker: string | ((language: string) => string)) => DemoTarget;
} = Object.freeze({
  pointTo: (target: DemoTarget): DemoStep => Object.freeze({ kind: "pointTo", target }),
  click: (count?: 1 | 2): DemoStep => Object.freeze(count === 2 ? { kind: "click", count } : { kind: "click" }),
  type: (text: DemoText): DemoStep => Object.freeze({ kind: "type", text }),
  press: (key: DemoKey): DemoStep => Object.freeze({ kind: "press", key }),
  hold: (millis: number): DemoStep => Object.freeze({ kind: "hold", millis }),
  still: (): DemoStep => Object.freeze({ kind: "still" }),
  role: (role: string, name: DemoText): DemoTarget => Object.freeze({ role, name }),
  marker: (marker: string | ((language: string) => string)): DemoTarget => Object.freeze({ marker }),
});

// The index, not this file: a module that publishes slot types augments "@parison/module-sdk", and both augmentations
// must name the same module for TypeScript to merge them.
declare module "../index.ts" {
  interface SlotTypes {
    /** The shell's live demos: a module's real view with demo data and a short script, shown on cards. */
    "shell/demo@1": DemoContribution;
  }
}
