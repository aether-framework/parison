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
 * The marks that tell an inherited value from an own one: a line with an icon and words, never color alone, and the
 * buttons that customize an inherited value or bring the inherited one back.
 *
 * @packageDocumentation
 */

import { openDocument } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { CornerLeftUp, PenLine } from "lucide-react";
import type { ReactElement } from "react";

import { sectionMessages } from "./messages.ts";
import type { SlotState } from "./model/slots.ts";

/** The properties of {@link SlotLine}. */
export interface SlotLineProps {
  /** Whether the value is inherited, own or not set. */
  readonly state: SlotState;
  /**
   * Names an archetype.
   *
   * @param id - the archetype's document id
   * @returns its name
   */
  readonly nameOf: (id: string) => string;
  /** Whether the person may change the document. */
  readonly readOnly: boolean;
  /** Copies the inherited value into the document. */
  readonly onCustomize: () => void;
  /** Takes the own value away so the inherited one shows again. */
  readonly onReset: () => void;
}

/**
 * Says where a whole value comes from and offers the matching step: "Customize" for an inherited value, "Use the
 * archetype's again" for an own value over an inherited one. Shows nothing for an own value with nothing beneath or
 * for no value at all.
 *
 * @param props - the state, how to name archetypes, and the two steps
 * @returns the line, or `null`
 */
export function SlotLine({ state, nameOf, readOnly, onCustomize, onReset }: SlotLineProps): ReactElement | null {
  const t = sectionMessages.useT();
  if (state.kind === "inherited") {
    const name = nameOf(state.from);
    return (
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
        <InheritedMark from={state.from} name={name} />
        {readOnly ? null : (
          <Button variant="secondary" size="sm" onClick={onCustomize} title={t("inherit.customizeHint", { name })}>
            {t("inherit.customize")}
          </Button>
        )}
      </div>
    );
  }
  if (state.kind === "own" && state.underneathFrom !== undefined) {
    const name = nameOf(state.underneathFrom);
    return (
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
        <span className="text-caption inline-flex items-center gap-1.5 text-foreground">
          <PenLine aria-hidden className="size-3.5" />
          {t("inherit.ownOver", { name })}
        </span>
        {readOnly ? null : (
          <Button variant="ghost" size="sm" onClick={onReset}>
            {t("inherit.reset", { name })}
          </Button>
        )}
      </div>
    );
  }
  return null;
}

/** The properties of {@link InheritedMark}. */
export interface InheritedMarkProps {
  /** The archetype's document id. */
  readonly from: string;
  /** The archetype's name. */
  readonly name: string;
}

/**
 * Marks a value as inherited: an icon, the words "Inherited from" and the archetype's name, which opens it.
 *
 * @param props - the archetype
 * @returns the mark
 */
export function InheritedMark({ from, name }: InheritedMarkProps): ReactElement {
  const t = sectionMessages.useT();
  return (
    <span className="text-caption inline-flex items-center gap-1.5 text-text-secondary">
      <CornerLeftUp aria-hidden className="size-3.5" />
      <button
        type="button"
        className="rounded-sm underline decoration-border underline-offset-4 hover:text-foreground hover:decoration-current focus-visible:outline-2 focus-visible:outline-ring"
        onClick={() => openDocument(from)}
        title={t("inherit.open", { name })}
      >
        {t("inherit.from", { name })}
      </button>
    </span>
  );
}
