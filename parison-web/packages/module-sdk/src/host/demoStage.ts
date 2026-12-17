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
 * The demo host: an in-memory host for one run of a module's live demo, with the demo's documents and preferences,
 * and the providers its real view renders in.
 *
 * @packageDocumentation
 */

import { createElement, type ReactElement, type ReactNode } from "react";

import type { CurrentUser, EditorContext, ThemeState, UiLanguage } from "../contracts/context.ts";
import { moduleScopeClass } from "../contracts/bundle.ts";
import type { ModuleUiDefinition } from "../contracts/module.ts";
import type { FakeHost } from "../contracts/testing.ts";
import type { DemoContribution, DemoText } from "../define/demo.ts";
import { FAKE_PROJECT_ID, createFakeHost, fakeHostBridge, fakeHostSlots } from "../testing/fakeHost.ts";
import { ContributionScopeContext, HostContext } from "./bridge-helpers.ts";
import { createDocumentStoreRegistry } from "./documents.ts";
import { ViewScope } from "./scope.ts";
import { SlotsProvider } from "./slots.ts";

/**
 * What a demo host is made for.
 */
export interface DemoHostOptions {
  /** The contributing module's UI definition; its strings are the demo's. */
  readonly module: ModuleUiDefinition;
  /** The demo's id, its name within the module. */
  readonly id: string;
  /** The demo. */
  readonly demo: DemoContribution;
  /** The person's interface language. */
  readonly language: UiLanguage;
  /**
   * The theme the page shows.
   *
   * @defaultValue light
   */
  readonly theme?: Partial<ThemeState>;
  /**
   * The person shown as signed in.
   *
   * @defaultValue the demo host's own person
   */
  readonly user?: Partial<CurrentUser>;
}

/**
 * One run's demo host and the stage its view renders on.
 */
export interface DemoHost {
  /** The in-memory host; nothing it holds reaches a server. */
  readonly host: FakeHost;
  /**
   * Wraps the demo's component in the host's providers: the SDK's provider, the slot registry with the module present,
   * the module's CSS scope, and a view scope on the demo's document when it has one.
   *
   * @param children - the component, rendered
   * @returns the stage
   */
  readonly stage: (children: ReactNode) => ReactElement;
  /**
   * Writes a demo text in the person's language: a key through the module's catalog, a function with the language.
   *
   * @param text - the text
   * @returns the words; a key the catalog lacks is returned as it is
   */
  readonly read: (text: DemoText) => string;
  /**
   * Moves the host's clock, so timers of the host, such as a save's debounce, run as time passes.
   *
   * @param millis - how far
   * @returns a promise that settles when every due timer ran
   */
  readonly advance: (millis: number) => Promise<void>;
  /**
   * Returns the content of the demo's document as its view holds it now, saved or not.
   *
   * @returns the content, or `undefined` for a demo without a document
   */
  readonly content: () => unknown;
}

/**
 * Makes the demo host for one run of a demo.
 *
 * @remarks
 * Built on the same in-memory host as the SDK's tests: documents, preferences, languages and activities are the
 * demo's, the person is the host's own, and no request leaves it. The host's clock moves only when `advance` moves
 * it; the shell moves it with real time while the demo shows. Make a new one for every pass, so each pass starts from
 * the demo's own data.
 *
 * @example
 * ```ts
 * const run = createDemoHost({ module: definition, id: "link-speaker", demo, language: "de" });
 * root.render(run.stage(<Component />));
 * ```
 *
 * @param options - the module, the demo, the language, the theme and the person
 * @returns the host and its stage
 */
export function createDemoHost(options: DemoHostOptions): DemoHost {
  const { module, demo, language } = options;
  const host = createFakeHost({
    language,
    ...(options.theme === undefined ? {} : { theme: options.theme }),
    ...(options.user === undefined ? {} : { user: options.user }),
    role: demo.role ?? "EDITOR",
    ...(demo.projectLanguages === undefined ? {} : { projectLanguages: demo.projectLanguages }),
    ...(demo.workingLanguage === undefined ? {} : { workingLanguage: demo.workingLanguage }),
    personActivities: demo.personActivities ?? null,
    ...(demo.preferences === undefined ? {} : { preferences: { project: demo.preferences } }),
    ...(demo.assets === undefined
      ? {}
      : { assets: demo.assets.map((asset) => ({ id: asset.id, name: asset.name, width: asset.width, height: asset.height, mediaType: asset.mediaType ?? "image/png", bytes: asset.bytes, decode: true, canChange: false })) }),
    modules: [module],
  });
  for (const document of demo.documents ?? []) {
    host.server.add({
      module: document.module ?? module.id,
      type: document.type,
      ...(document.name === undefined ? {} : { name: document.name }),
      content: document.content,
    });
  }
  const bridge = fakeHostBridge(host);
  const slots = fakeHostSlots(host);
  let view: { store: ReturnType<ReturnType<typeof createDocumentStoreRegistry>["open"]>; context: EditorContext } | null = null;
  if (demo.document !== undefined) {
    const seed = host.server.add({
      module: demo.document.type.module,
      type: demo.document.type.name,
      ...(demo.document.name === undefined ? {} : { name: demo.document.name }),
      content: demo.document.content,
      ...(demo.document.parted === true ? { parted: true } : {}),
    });
    // A document stored in parts opens with its head alone, as the shell opens it.
    const opened = demo.document.parted === true ? host.server.opened(seed.summary.id) : seed;
    const store = createDocumentStoreRegistry(bridge).open(FAKE_PROJECT_ID, opened, demo.document.type);
    view = {
      store,
      context: {
        project: { id: FAKE_PROJECT_ID, name: "Demo" },
        document: { id: seed.summary.id, module: seed.summary.module, type: seed.summary.type, name: seed.summary.name },
      },
    };
  }
  const scope = { moduleId: module.id, key: `${module.id}:${options.id}`, slot: "shell/demo@1" };
  const stage = (children: ReactNode): ReactElement => {
    const inner =
      view === null
        ? createElement(ContributionScopeContext.Provider, { value: scope }, children)
        : createElement(ViewScope, { moduleId: module.id, viewId: `demo-${options.id}`, context: view.context, store: view.store }, children);
    // The demo host serves the demo's components only: it is not attached for code outside React, so a real call
    // of `translate`, `openDocument` or `openPlace` elsewhere on the page keeps reaching the shell while a demo plays.
    return createElement(
      HostContext.Provider,
      { value: bridge },
      createElement(
        SlotsProvider,
        { registry: slots },
        createElement("div", { className: moduleScopeClass(module.id), style: { display: "contents" }, "data-parison-demo": scope.key }, inner),
      ),
    );
  };
  const read = (text: DemoText): string => (typeof text === "function" ? text(language) : (catalogText(module, text, language) ?? text));
  return { host, stage, read, advance: (millis) => host.clock.advance(millis), content: () => view?.store.getSnapshot().handle.content };
}

/**
 * Reads a key from a module's catalogs in a language, falling back to the language without its region, then English.
 *
 * @param module - the module's definition
 * @param key - the dotted key
 * @param language - the language
 * @returns the text, or `null` when no catalog has the key as text
 */
function catalogText(module: ModuleUiDefinition, key: string, language: string): string | null {
  const catalogs = module.messages?.catalogs as Readonly<Record<string, unknown>> | undefined;
  if (catalogs === undefined) {
    return null;
  }
  for (const tag of [language, language.split("-")[0] ?? language, "en"]) {
    let node: unknown = catalogs[tag];
    for (const part of key.split(".")) {
      node = typeof node === "object" && node !== null ? (node as Readonly<Record<string, unknown>>)[part] : undefined;
    }
    if (typeof node === "string") {
      return node;
    }
  }
  return null;
}
