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
 * The agents' suggestions of the view's table, by text, and deciding them: accept or reject, one at a time, with what
 * became of each said to the person.
 *
 * @packageDocumentation
 */

import { createContext, useCallback, useContext, useMemo, useRef, useState } from "react";

import { useEditorContext, useSuggestions, useToast } from "@parison/module-sdk";

import { messages } from "../../messages.ts";
import type { TranslationTable } from "../../table.ts";
import { agentName } from "../people/names.ts";
import { textSuggestions } from "./textSuggestions.ts";
import type { TextSuggestion, TextSuggestions } from "./textSuggestions.ts";

/** A decision about a suggestion. */
export type SuggestionDecision = "accept" | "reject";

/**
 * What a suggestion shown in the table may do, shared by every text that shows one.
 */
export interface SuggestionActions {
  /**
   * Accepts or rejects a suggestion and says what became of it: in the view's status line when it went through, in a
   * notice when it did not.
   *
   * @param item - the suggestion
   * @param decision - the decision
   */
  readonly decide: (item: TextSuggestion, decision: SuggestionDecision) => void;
  /** The ids of the suggestions being decided right now; their buttons wait. */
  readonly busy: ReadonlySet<string>;
  /**
   * Tells whether the person may decide the suggestions of a language: only someone who may change its texts may.
   *
   * @param locale - the language
   * @returns `true` when the person may accept or reject
   */
  readonly mayDecide: (locale: string) => boolean;
  /** The interface language, for the agents' names. */
  readonly uiLanguage: string;
}

/**
 * The suggestions of the view's table, and what deciding them does.
 */
export interface TableSuggestions {
  /** The suggestions by string and language. */
  readonly byCell: TextSuggestions;
  /** What a shown suggestion may do. */
  readonly actions: SuggestionActions;
}

/** Nothing being decided. */
const NOTHING_BUSY: ReadonlySet<string> = new Set();

/**
 * The context through which every shown suggestion reaches {@link SuggestionActions}, so rows of the grid need not
 * render again while one is decided.
 */
export const SuggestionActionsContext = createContext<SuggestionActions | null>(null);

/**
 * Returns the actions of the shown suggestions.
 *
 * @returns the actions
 * @throws Error outside a {@link SuggestionActionsContext} provider
 */
export function useSuggestionActions(): SuggestionActions {
  const actions = useContext(SuggestionActionsContext);
  if (actions === null) {
    throw new Error("useSuggestionActions is used outside the table's suggestions.");
  }
  return actions;
}

/**
 * Reads the agents' suggestions of the view's table by text, and decides them.
 *
 * @remarks
 * The list follows the host: a suggestion an agent makes, replaces or withdraws, and one someone else decided, appears
 * or goes without a reload. Accepting writes the text on the server; the table shows it as it shows any other
 * person's save, and a text the person had unsaved at the same place is held as a conflict that names the agent. A
 * suggestion that no longer fits answers "stale" and stays, marked outdated, until it is dismissed.
 *
 * @param table - the content as the person sees it
 * @param announce - says a sentence in the view's status line
 * @param mayDecide - tells whether the person may change a language's texts, and so decide its suggestions
 * @param uiLanguage - the interface language
 * @returns the suggestions and their actions
 */
export function useTextSuggestions(
  table: TranslationTable,
  announce: (text: string) => void,
  mayDecide: (locale: string) => boolean,
  uiLanguage: string,
): TableSuggestions {
  const context = useEditorContext();
  const view = useSuggestions(context.document.id);
  const t = messages.useT();
  const toast = useToast();
  const [busy, setBusy] = useState<ReadonlySet<string>>(NOTHING_BUSY);
  // A second click while the first decision travels is ignored, in the same render as well.
  const deciding = useRef(new Set<string>());
  const { open, stale } = view;
  const byCell = useMemo(() => textSuggestions([...open, ...stale], table), [open, stale, table]);

  const accept = view.accept;
  const reject = view.reject;
  const decide = useCallback(
    (item: TextSuggestion, decision: SuggestionDecision): void => {
      const id = item.suggestion.id;
      if (deciding.current.has(id)) {
        return;
      }
      deciding.current.add(id);
      setBusy(new Set(deciding.current));
      const agent = agentName(item.suggestion.agent, uiLanguage);
      const done = (): void => {
        deciding.current.delete(id);
        setBusy(deciding.current.size === 0 ? NOTHING_BUSY : new Set(deciding.current));
      };
      const failed = (): void => {
        toast({ kind: "error", message: t("agents.suggestion.failed") });
      };
      if (decision === "reject") {
        reject(id).then(() => announce(t("agents.suggestion.rejected", { agent })), failed).finally(done);
        return;
      }
      accept(id)
        .then((answer) => {
          if (answer.status === "accepted") {
            announce(t("agents.suggestion.accepted", { agent }));
          } else if (answer.status === "stale") {
            toast({ kind: "info", message: t("agents.suggestion.stale", { agent }) });
          } else {
            toast({ kind: "error", message: t("agents.suggestion.refused", { reason: answer.reason }) });
          }
        }, failed)
        .finally(done);
    },
    [accept, reject, announce, t, toast, uiLanguage],
  );

  const actions = useMemo((): SuggestionActions => ({ decide, busy, mayDecide, uiLanguage }), [decide, busy, mayDecide, uiLanguage]);
  return { byCell, actions };
}
