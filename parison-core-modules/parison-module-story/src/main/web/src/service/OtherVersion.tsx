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
 * The choice between what the person wrote and what a colleague saved at the same place.
 *
 * @packageDocumentation
 */

import type { DocumentConflict } from "@parison/module-sdk";
import { Button, StateIcon } from "@parison/ui";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";

/** The properties of {@link OtherVersion}. */
export interface OtherVersionProps {
  /** The conflict at the place, or `undefined` for none. */
  readonly conflict: DocumentConflict | undefined;
  /** What is saved at the place, as people read it; empty if nothing is. */
  readonly theirs: string;
  /** Whether what the place is in was removed, such as the note of a text, so that the choice is whether it comes back. */
  readonly removed?: boolean;
  /** Whether the person may write at the moment. */
  readonly canEdit: boolean;
  /** Runs after a choice, when the buttons go away, to put the keyboard back into the field. */
  readonly onDecided: () => void;
}

/** How a choice is worded: what happened, what becomes of the person's version, and the two buttons. */
interface Wording {
  /** What happened. */
  readonly told: Parameters<ReturnType<typeof messages.useT>>[0];
  /** What becomes of the person's version until they choose. */
  readonly waiting: "field.waiting" | "field.waitingRemoved" | "field.waitingOwnRemoval";
  /** The button for the person's version. */
  readonly mine: "field.mine" | "field.mineRemoved" | "field.mineOwnRemoval";
  /** The button for the other version. */
  readonly theirs: "field.theirs" | "field.theirsRemoved" | "field.theirsOwnRemoval";
}

/**
 * Words a choice.
 *
 * @param conflict - the conflict
 * @param nothing - whether nothing is saved at the place
 * @param removed - whether a colleague removed what the place is in
 * @returns the keys of the texts
 */
function wordingOf(conflict: DocumentConflict, nothing: boolean, removed: boolean): Wording {
  if (conflict.refused === true) return { told: nothing ? "field.refusedEmpty" : "field.refused", waiting: "field.waiting", mine: "field.mine", theirs: "field.theirs" };
  if (removed) return { told: "field.removed", waiting: "field.waitingRemoved", mine: "field.mineRemoved", theirs: "field.theirsRemoved" };
  if (conflict.mine === undefined) return { told: "field.ownRemoval", waiting: "field.waitingOwnRemoval", mine: "field.mineOwnRemoval", theirs: "field.theirsOwnRemoval" };
  return { told: nothing ? "field.deleted" : "field.changed", waiting: "field.waiting", mine: "field.mine", theirs: "field.theirs" };
}

/**
 * Says under a field who changed it meanwhile, shows what is saved, and offers both versions. Shows nothing while
 * there is nothing to choose, and is read aloud when there is.
 *
 * @param props - the properties
 * @returns the choice
 */
export function OtherVersion({ conflict, theirs, removed = false, canEdit, onDecided }: OtherVersionProps): ReactElement {
  const t = messages.useT();
  const wording = conflict === undefined ? null : wordingOf(conflict, theirs === "", removed);
  return (
    <div className="flex flex-col gap-2 empty:hidden">
      <div aria-live="polite" className="flex flex-col gap-2">
        {conflict === undefined || wording === null ? null : (
          <>
            <p className="text-ui flex items-start gap-1.5 text-foreground">
              <StateIcon state="outdated" className="mt-0.5 shrink-0" />
              {t(wording.told, { person: conflict.by?.displayName ?? t("field.someone") })}
            </p>
            {theirs === "" ? null : <blockquote className="text-reading rounded-md bg-muted px-3 py-2 wrap-anywhere whitespace-pre-wrap text-foreground">{theirs}</blockquote>}
            <p className="text-ui text-text-secondary">{t(wording.waiting)}</p>
          </>
        )}
      </div>
      {conflict === undefined || wording === null ? null : (
        <div className="flex flex-wrap gap-2">
          <Button
            variant="secondary"
            size="sm"
            disabled={!canEdit}
            onClick={() => {
              conflict.keepMine();
              onDecided();
            }}
          >
            {t(wording.mine)}
          </Button>
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              conflict.takeTheirs();
              onDecided();
            }}
          >
            {t(wording.theirs)}
          </Button>
        </div>
      )}
    </div>
  );
}
