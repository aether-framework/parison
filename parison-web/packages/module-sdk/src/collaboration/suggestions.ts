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
 * The hook that shows a document's suggestions, the changes agents proposed instead of storing, and decides them.
 *
 * @packageDocumentation
 */

import { useCallback, useMemo, useSyncExternalStore } from "react";

import type { HostSuggestions, Suggestion, SuggestionAcceptance, SuggestionsState, SuggestionsView } from "../contracts/suggestions.ts";
import { useHostBridge } from "../host/bridge-helpers.ts";
import { useScopeProject } from "../contributions/extensions.ts";

/** The state where the host has no suggestions. */
const OFF: SuggestionsState = Object.freeze({ status: "ready", suggestions: Object.freeze([]) as readonly Suggestion[] });

/**
 * Returns a document's open and stale suggestions, re-rendering when they change, with the actions that decide them.
 *
 * @remarks
 * Everyone who sees a document sees its pending suggestions; the hook is how a view shows them where they belong: a
 * text next to its cell, a ghost of painted tiles over the layer. The host keeps them current over the live channel,
 * so a suggestion an agent makes, or someone else decides, appears and goes away without a reload. Open suggestions
 * can be accepted; stale ones, whose base changed meanwhile, only read and rejected. Accepting applies exactly the
 * proposal or nothing, and the document's store then receives the new version like any other change. Without a host
 * that has suggestions (an isolated test, a live demo) the lists are empty and the status is `off`.
 *
 * @example
 * ```tsx
 * function Pending(props: { readonly documentId: string }): ReactElement | null {
 *   const suggestions = useSuggestions(props.documentId);
 *   const texts = suggestions.open.filter((suggestion) => suggestion.kind === "PATH");
 *   return texts.length === 0 ? null : (
 *     <ul>
 *       {texts.map((suggestion) => (
 *         <li key={suggestion.id}>
 *           {String(suggestion.proposed)} <Button onClick={() => void suggestions.accept(suggestion.id)}>Accept</Button>
 *         </li>
 *       ))}
 *     </ul>
 *   );
 * }
 * ```
 *
 * @param documentId - the document
 * @returns its suggestions and the actions on them
 * @throws Error if the component works in no project
 * @category Suggestions
 */
export function useSuggestions(documentId: string): SuggestionsView {
  const bridge = useHostBridge("useSuggestions");
  const projectId = useScopeProject("useSuggestions");
  const host: HostSuggestions | null = useMemo(() => (typeof bridge.suggestions === "function" ? bridge.suggestions() : null), [bridge]);
  const subscribe = useCallback(
    (listener: () => void) => (host === null ? () => undefined : host.subscribe(projectId, documentId, listener)),
    [host, projectId, documentId],
  );
  const read = useCallback(() => (host === null ? OFF : host.state(projectId, documentId)), [host, projectId, documentId]);
  const state = useSyncExternalStore(subscribe, read, read);
  return useMemo((): SuggestionsView => {
    const open = state.suggestions.filter((suggestion) => suggestion.status === "OPEN");
    const stale = state.suggestions.filter((suggestion) => suggestion.status === "STALE");
    const refusedWithoutHost: SuggestionAcceptance = { status: "refused", reason: "This place has no suggestions." };
    return {
      status: host === null ? "off" : state.status,
      open,
      stale,
      accept: (id) => (host === null ? Promise.resolve(refusedWithoutHost) : host.accept(projectId, id)),
      reject: (id) => (host === null ? Promise.resolve() : host.reject(projectId, id)),
      acceptAll: (callId) => (host === null ? Promise.resolve({}) : host.acceptAll(projectId, documentId, callId)),
      clearStale: async () => {
        if (host === null) {
          return 0;
        }
        if (typeof host.clearStale === "function") {
          return host.clearStale(projectId, documentId);
        }
        // One by one: a stale suggestion someone else rejected meanwhile is simply gone.
        const results = await Promise.allSettled(stale.map((suggestion) => host.reject(projectId, suggestion.id)));
        return results.filter((result) => result.status === "fulfilled").length;
      },
    };
  }, [state, host, projectId, documentId]);
}
