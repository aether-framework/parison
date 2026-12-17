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
 * The field that names a folder or a document in its row of the project tree: renaming one, or naming a new folder.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import { useEffect, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { nameProblem } from "@/editor/explorer/folderTree";

/**
 * The properties of {@link RenameField}.
 */
export interface RenameFieldProps {
  /** Identifies the field's note; the id of the folder or document, or any key unique in the tree. */
  id: string;
  /** The name the field starts with; empty for a new folder. */
  initial: string;
  /** What the field is called for assistive technology. */
  label?: string;
  /** Whether something else in the same folder already has a name, ignoring case. */
  taken: (name: string) => boolean;
  /** Called with the name to take, and whether the focus goes back to the row (it does not when the field was left). */
  onDone: (name: string, refocus: boolean) => void;
  /** Called when the old name stays, and whether the focus goes back to the row. */
  onCancel: (refocus: boolean) => void;
  /** Told the name typed so far, empty while nothing was changed, so it can be given back when the row disappears. */
  onTyped?: (name: string) => void;
}

/**
 * A name edited in its row of the tree.
 *
 * @remarks
 * The field takes the focus when it appears, with the name selected. Enter takes the name and Escape keeps the old
 * one; both hand the focus back to the row. Leaving the field takes the name too, unless it cannot be taken: then the
 * old name stays. While the name is taken in the folder (ignoring case) or breaks a rule every name follows (a `/` or
 * `\`, a control character, only dots, more than 100 characters), the field says so in a note under it and Enter does
 * nothing; an empty name says nothing until Enter, which then keeps the old name. The field is marked with
 * `data-rename`, so a menu that opened it can hand it the focus once the menu has closed. `onTyped` hears the name
 * while it is typed: a field whose row disappears, because someone else deleted the entry, calls neither `onDone` nor
 * `onCancel`.
 *
 * @example
 * ```tsx
 * <RenameField id={document.id} initial={document.name} taken={isTaken} onDone={(name) => rename(document, name)} onCancel={() => stop()} />
 * ```
 *
 * @param props - the id, the starting name, the field's name, whether a name is taken, what finishing and canceling
 *   do, and who hears what is typed
 * @returns the field
 */
export function RenameField({ id, initial, label, taken, onDone, onCancel, onTyped }: RenameFieldProps): ReactElement {
  const { t } = useTranslation();
  const [value, setValue] = useState(initial);
  const [first] = useState(initial);
  useEffect(() => onTyped?.(value === first ? "" : value.trim()), [value, first, onTyped]);
  const rule = nameProblem(value);
  const problem = rule === "empty" ? null : rule !== null ? t(`folders.nameProblem.${rule}`) : taken(value) ? t("editor.nameTaken", { name: value.trim() }) : null;
  const blocked = problem !== null || rule === "empty";
  return (
    <span className="relative flex min-w-0 flex-1 items-center gap-0.5">
      <input
        autoFocus
        data-rename
        aria-label={label ?? t("editor.newName")}
        aria-invalid={problem !== null}
        aria-describedby={problem !== null ? `rename-${id}` : undefined}
        value={value}
        maxLength={200}
        onChange={(event) => setValue(event.target.value)}
        onClick={(event) => event.stopPropagation()}
        onFocus={(event) => event.target.select()}
        onKeyDown={(event) => {
          event.stopPropagation();
          if (event.key === "Enter" && !event.nativeEvent.isComposing) {
            if (rule === "empty") {
              onCancel(true);
            } else if (!blocked) {
              onDone(value, true);
            }
          } else if (event.key === "Escape") {
            onCancel(true);
          }
        }}
        onBlur={() => (blocked ? onCancel(false) : onDone(value, false))}
        className={cn(
          "h-6 min-w-0 flex-1 rounded-[5px] border bg-background px-1.5 text-ui outline-none",
          problem !== null ? "border-state-problem" : "border-ring",
        )}
      />
      {problem !== null ? (
        <span
          id={`rename-${id}`}
          role="alert"
          className="absolute top-full left-0 z-20 mt-1 max-w-[18rem] rounded-[6px] border border-state-problem bg-background px-2 py-1 text-caption font-normal text-pretty text-state-problem-text shadow-md"
        >
          {problem}
        </span>
      ) : null}
    </span>
  );
}
