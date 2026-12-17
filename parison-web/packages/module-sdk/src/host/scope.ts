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
 * The scope a module view is mounted in.
 *
 * @packageDocumentation
 */

import { createElement, type ReactElement, useMemo } from "react";

import type { ViewScopeProps } from "../contracts/host.ts";
import { useHostBridge, ViewScopeContext, type ViewScopeValue, viewStateBag } from "./bridge-helpers.ts";

/**
 * Mounts a module view: gives the hooks below it the module id, the view id, the editor context and the document's
 * store.
 *
 * @remarks
 * Render it inside `HostProvider`, inside the module's error boundary and Suspense. Key it by document, so switching
 * documents mounts a fresh scope.
 *
 * The view's state (`useViewState`) is kept per project, document, module and view until the registry closes the
 * document, so a scope mounted again for the open document and view finds it.
 *
 * @param props - the module, the view, the context, the store and the view element
 * @returns the scope
 * @throws Error if rendered outside `HostProvider`, or if the store is not the store of the context's document
 */
export function ViewScope(props: ViewScopeProps): ReactElement {
  const { moduleId, viewId, context, store, children } = props;
  const bridge = useHostBridge("ViewScope");
  const projectId = context.project.id;
  const documentId = context.document.id;
  const value = useMemo<ViewScopeValue>(
    () => ({ moduleId, viewId, context, store, viewState: viewStateBag(bridge, projectId, documentId, moduleId, viewId) }),
    [bridge, moduleId, viewId, context, store, projectId, documentId],
  );
  if (store.documentId !== documentId || store.projectId !== projectId) {
    throw new Error(
      `ViewScope got the store of document "${store.documentId}" in project "${store.projectId}" for document "${documentId}" in project "${projectId}"; open the store of the document the view is mounted for.`,
    );
  }
  return createElement(ViewScopeContext.Provider, { value }, children);
}
