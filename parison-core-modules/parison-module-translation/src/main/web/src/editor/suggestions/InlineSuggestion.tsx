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
 * An agent's suggestion shown where its text is: in a cell of the grid and under the field of the Work view.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import { Button, StateLabel, cn } from "@parison/ui";
import { Bot, Check, X } from "lucide-react";

import { messages } from "../../messages.ts";
import { agentName } from "../people/names.ts";
import { READING } from "../work/words.ts";
import type { TextSuggestion } from "./textSuggestions.ts";
import { useSuggestionActions } from "./useTextSuggestions.ts";

/**
 * The properties of {@link InlineSuggestion}.
 */
export interface InlineSuggestionProps {
  /** The suggestion. */
  readonly item: TextSuggestion;
  /**
   * Whether it stands in a grid cell: smaller, and its buttons are no tab stops, because the grid's cells are reached
   * with the arrow keys and Alt+Shift+Y and Alt+Shift+N decide the suggestion of the cell in focus.
   */
  readonly inCell: boolean;
  /** How many more suggestions of other agents wait for the same text, shown once this one is decided. */
  readonly more?: number;
  /** Called after a button decided the suggestion, to give the focus back to where the person works. */
  readonly onDecided?: () => void;
}

/**
 * An agent's suggestion beside the text it would replace: who proposes it, the proposed text, and Accept and Reject.
 *
 * @remarks
 * It is a proposal and waits for someone, so it wears the review hue on a dashed full border: not yet part of the
 * table. A suggestion whose text moved on since says *Outdated* with its icon and offers only to dismiss it. Someone
 * who may not change the language sees the suggestion without the buttons. Neither button is the view's primary
 * action: accepting is a decision, not the job the view exists for.
 *
 * @param props - the suggestion and where it stands
 * @returns the suggestion
 */
export function InlineSuggestion(props: InlineSuggestionProps): ReactElement {
  const { item, inCell } = props;
  const t = messages.useT();
  const actions = useSuggestionActions();
  const agent = agentName(item.suggestion.agent, actions.uiLanguage);
  const busy = actions.busy.has(item.suggestion.id);
  const mayDecide = actions.mayDecide(item.locale);
  const reason = item.suggestion.reason;
  const decide = (decision: "accept" | "reject"): void => {
    actions.decide(item, decision);
    props.onDecided?.();
  };
  const buttonClass = inCell ? "h-6 gap-1 px-1.5 text-caption [&_svg]:size-3.5" : undefined;
  return (
    <div
      data-suggestion={item.suggestion.id}
      data-outdated={item.outdated ? "" : undefined}
      className={cn(
        "flex min-w-0 flex-col rounded-md border border-dashed",
        inCell ? "mt-1.5 gap-1 px-2 py-1.5" : "gap-2 px-3 py-2.5",
        item.outdated ? "border-state-outdated/60 bg-state-outdated-wash" : "border-state-progress/70 bg-state-progress-wash",
        "forced-colors:border-[CanvasText]",
      )}
    >
      <p className="flex min-w-0 items-center gap-1.5 text-caption text-text-secondary">
        <Bot aria-hidden className="size-3.5 shrink-0" />
        <span className="min-w-0 truncate" title={reason === null || reason === "" ? agent : `${agent}: ${reason}`}>
          {t("agents.suggestion.by", { agent })}
        </span>
        {item.outdated ? (
          <span className="ms-auto shrink-0" title={t("agents.suggestion.outdatedHint")}>
            <StateLabel state="outdated" label={t("agents.suggestion.outdated")} />
          </span>
        ) : null}
      </p>
      {item.proposed === null ? (
        <p className={cn("text-ui text-foreground", item.outdated && "text-text-secondary")}>{t("agents.suggestion.removal")}</p>
      ) : (
        <p lang={item.locale} dir="auto" className={cn(inCell ? "text-ui" : READING, "min-w-0 whitespace-pre-wrap break-words", item.outdated ? "text-text-secondary" : "text-foreground")}>
          {item.proposed}
        </p>
      )}
      {reason === null || reason === "" || inCell ? null : <p className="text-caption text-text-secondary">{t("agents.suggestion.reason", { reason })}</p>}
      {item.outdated ? <p className="sr-only">{t("agents.suggestion.outdatedHint")}</p> : null}
      {!mayDecide ? null : (
        <div className="flex flex-wrap items-center justify-end gap-1">
          {(props.more ?? 0) > 0 ? <span className="me-auto text-caption text-text-secondary">+{props.more}</span> : null}
          {item.outdated ? null : (
            <Button
              type="button"
              variant="secondary"
              size="sm"
              className={buttonClass}
              disabled={busy}
              tabIndex={inCell ? -1 : undefined}
              aria-keyshortcuts={inCell ? "Alt+Shift+Y" : undefined}
              // A button in a cell keeps the focus on the cell, where the grid's keys work.
              onMouseDown={inCell ? (event) => event.preventDefault() : undefined}
              onClick={() => decide("accept")}
            >
              <Check aria-hidden />
              {t("agents.suggestion.accept")}
            </Button>
          )}
          <Button
            type="button"
            variant="tertiary"
            size="sm"
            className={buttonClass}
            disabled={busy}
            tabIndex={inCell ? -1 : undefined}
            aria-keyshortcuts={inCell ? "Alt+Shift+N" : undefined}
            onMouseDown={inCell ? (event) => event.preventDefault() : undefined}
            onClick={() => decide("reject")}
          >
            <X aria-hidden />
            {item.outdated ? t("agents.suggestion.dismiss") : t("agents.suggestion.reject")}
          </Button>
        </div>
      )}
    </div>
  );
}
