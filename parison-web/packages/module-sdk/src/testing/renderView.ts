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
 * Rendering a module view in a test, against the fake host.
 *
 * @packageDocumentation
 */

import { createElement, StrictMode, type ReactElement } from "react";

import type { EditorContext } from "../contracts/context.ts";
import type { DocumentHandle } from "../contracts/document.ts";
import type { DocumentReview } from "../contracts/host.ts";
import type { DocumentTypeRef, DocumentViewDefinition, ViewComponent } from "../contracts/module.ts";
import type { RenderComponentOptions, RenderViewOptions, RenderViewResult, ViewTestDocument } from "../contracts/testing.ts";
import { releaseViewStates } from "../host/bridge-helpers.ts";
import { createDocumentStoreRegistry } from "../host/documents.ts";
import { HostProvider } from "../host/provider.ts";
import { ViewScope } from "../host/scope.ts";
import { SlotsProvider } from "../host/slots.ts";
import {
  advanceUnwrapped,
  createFakeHost,
  FAKE_PROJECT_ID,
  fakeHostBridge,
  fakeHostHasModule,
  fakeHostSlots,
  setClockWrapper,
} from "./fakeHost.ts";

/**
 * Renders a module view with Testing Library, inside the host's provider and a view scope, against a fake host that
 * holds the given content.
 *
 * @remarks
 * Needs a DOM test runner (Vitest with happy-dom in Parison) and the optional peer dependencies
 * `@testing-library/react`, `@testing-library/dom` and `@testing-library/user-event`. A view definition is loaded
 * first, so the promise settles once the component is on screen.
 *
 * A view definition brings its document type; a bare component needs `documentType` in the options, which the
 * compiler enforces. Pass the module's typed view constant rather than an element of `definition.views`, whose
 * content type is `unknown`.
 *
 * The document is added to the host's server with a fresh id in the project `project-1`, and its store is opened
 * with the view's document type, so `parse` applies to the given content as to the server's. The module's strings,
 * when `module` is given, are registered with the host. The host's clock runs inside React's `act` from then on,
 * and `user` moves it for user-event's pauses. `workingLanguage` and `projectWork` set what `useWorkingLanguage` and
 * `useProjectWork` report; the rendered document belongs to the project work too. `intent` opens the document on a
 * piece of work, as `useViewIntent` then reports. The rendered module and `modules`
 * are present in the host's slot registry, so `useSlot` in the view sees what they contribute. With `strictMode`,
 * the tree renders inside React's `StrictMode`, which mounts the view twice as the shell's development build does.
 *
 * @example
 * ```ts
 * const view = await renderView(mapEditor, { content: table, module, role: "VIEWER" });
 * await view.user.click(view.getByRole("gridcell", { name: "Start" }));
 * expect(view.content()).toEqual(table);
 *
 * const bare = await renderView(MapEditor, { content: table, documentType: MAP });
 * ```
 *
 * @typeParam T - the content of the document
 * @param view - the view definition to load the component from
 * @param options - the content, the module, the role, the language and the host
 * @returns a promise of the rendered view
 */
export function renderView<T>(view: DocumentViewDefinition<T>, options: RenderViewOptions<NoInfer<T>>): Promise<RenderViewResult<T>>;
/**
 * Renders a bare view component; see the other overload.
 *
 * @typeParam T - the content of the document
 * @param view - the component
 * @param options - the content, the document type, the module, the role, the language and the host
 * @returns a promise of the rendered view
 */
export function renderView<T>(view: ViewComponent, options: RenderComponentOptions<T>): Promise<RenderViewResult<T>>;
/**
 * Renders a view definition or a bare component; the implementation of both overloads.
 *
 * @typeParam T - the content of the document
 * @param view - the view definition or the component
 * @param options - the options of the matching overload
 * @returns a promise of the rendered view
 * @throws Error if a bare component comes without `documentType`, or the host was not made by `createFakeHost`
 */
export async function renderView<T>(
  view: DocumentViewDefinition<T> | ViewComponent,
  options: RenderViewOptions<T> | RenderComponentOptions<T>,
): Promise<RenderViewResult<T>> {
  const definition = typeof view === "function" ? null : view;
  const documentType: DocumentTypeRef<T> | undefined =
    definition?.documentType ?? ("documentType" in options ? options.documentType : undefined);
  if (documentType === undefined) {
    throw new Error("renderView needs the documentType option for a bare component.");
  }
  const [testingLibrary, userEventModule] = await Promise.all([
    import("@testing-library/react"),
    import("@testing-library/user-event"),
  ]);

  const host = options.host ?? createFakeHost({ role: options.role, language: options.language });
  if (options.host !== undefined && options.role !== undefined) {
    host.setRole(options.role);
  }
  if (options.host !== undefined && options.language !== undefined) {
    host.setLanguage(options.language);
  }
  if (options.workingLanguage !== undefined) {
    host.setWorkingLanguage(options.workingLanguage);
  }
  const bridge = fakeHostBridge(host);
  const module = options.module;
  if (module !== undefined && !fakeHostHasModule(host, module.id)) {
    host.addModule(module);
  } else if (module?.messages !== undefined) {
    bridge.registerMessages(module.messages.namespace ?? module.id, module.messages.catalogs);
  }
  for (const other of options.modules ?? []) {
    host.addModule(other);
  }
  for (const other of options.projectWork ?? []) {
    host.server.add(other);
  }
  const reopened = options.reopen === undefined ? null : host.server.get(options.reopen);
  if (options.reopen !== undefined && reopened === null) {
    throw new Error(`renderView cannot reopen ${options.reopen}: the fake server has no such document.`);
  }
  const seed =
    reopened ??
    host.server.add({
      module: documentType.module,
      type: documentType.name,
      content: options.content,
      dataVersion: options.dataVersion,
      parted: options.parted,
    });
  if (reopened !== null) {
    // A reload starts a new page: the state the earlier view kept in this tab, such as its camera and its tool, is
    // gone, and only what the host keeps, such as the person's preferences, comes back.
    releaseViewStates(bridge, PROJECT.id, seed.summary.id);
  }
  if (options.intent !== undefined) {
    host.openDocument(seed.summary.id, options.intent);
  }
  const registry = createDocumentStoreRegistry(bridge);
  const store = registry.open(PROJECT.id, host.server.opened(seed.summary.id), documentType as DocumentTypeRef<unknown>);
  const component = definition === null ? (view as ViewComponent) : await definition.load();
  const context: EditorContext = {
    project: PROJECT,
    document: { id: seed.summary.id, module: seed.summary.module, type: seed.summary.type, name: seed.summary.name },
  };

  setClockWrapper(host, async (step) => {
    await testingLibrary.act(step);
  });
  const tree: ReactElement = createElement(
    HostProvider,
    { bridge },
    createElement(
      SlotsProvider,
      { registry: fakeHostSlots(host) },
      createElement(
        ViewScope,
        { moduleId: module?.id ?? documentType.module, viewId: definition?.id ?? "view", context, store },
        createElement(component),
      ),
    ),
  );
  const result = testingLibrary.render(options.strictMode === true ? createElement(StrictMode, null, tree) : tree);
  await host.clock.advance(0);

  const document: ViewTestDocument<T> = {
    get handle(): DocumentHandle<T> {
      return store.getSnapshot().handle as DocumentHandle<T>;
    },
    get review(): DocumentReview | null {
      return store.getSnapshot().review;
    },
    refresh: async () => {
      await testingLibrary.act(() => store.refresh());
    },
  };
  const user = userEventModule.userEvent.setup({ advanceTimers: (ms: number) => advanceUnwrapped(host, ms) });
  return Object.assign(result, {
    host,
    documentId: seed.summary.id,
    document,
    user,
    content: (): T => document.handle.content,
  });
}

/**
 * The project every rendered view belongs to.
 */
const PROJECT: EditorContext["project"] = Object.freeze({ id: FAKE_PROJECT_ID, name: "Project" });
