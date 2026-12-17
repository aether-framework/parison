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

import { Button, cn } from "@parison/ui";
import { Check, Copy } from "lucide-react";
import { useId, useState, type ReactElement } from "react";

/**
 * The properties of {@link CopyField}.
 */
export interface CopyFieldProps {
  /** The label above the text, already translated. */
  readonly label: string;
  /** The text to copy, such as a one-time link or a token. */
  readonly text: string;
  /**
   * The text to show instead, when reading it differs from what is copied, such as a key in groups of four whose
   * spaces must not reach the clipboard.
   *
   * @defaultValue the text to copy
   */
  readonly shown?: string;
  /** The button's text before copying. */
  readonly copyLabel: string;
  /** The button's text, and the announcement, after copying. */
  readonly copiedLabel: string;
  /**
   * Leaves out the box around the text, where the field already sits on a card of its own.
   *
   * @defaultValue false
   */
  readonly bare?: boolean;
  /** Extra classes for the field. */
  readonly className?: string;
}

/**
 * A secret shown once, such as an invitation link or an API token, with a button that copies it.
 *
 * @remarks
 * The text is in the same skeleton as every key, selectable as a whole. Copying uses the clipboard where the browser
 * allows it; where it does not (a plain-HTTP address, a refused permission), the text is selected instead, so the
 * person copies it with the keyboard. A screen reader hears when it was copied.
 *
 * @param props - the label, the text, how it is shown and the button's words
 * @returns the field
 */
export function CopyField({ label, text, shown, copyLabel, copiedLabel, bare = false, className }: CopyFieldProps): ReactElement {
  const [copied, setCopied] = useState(false);
  const id = useId();
  const copy = (): void => {
    const select = (): void => {
      const node = document.getElementById(id);
      const selection = window.getSelection();
      if (node !== null && selection !== null) {
        selection.selectAllChildren(node);
      }
    };
    if (navigator.clipboard === undefined) {
      select();
      return;
    }
    navigator.clipboard.writeText(text).then(() => setCopied(true), select);
  };
  return (
    <div className={cn("flex flex-col gap-1.5", className)}>
      <span id={`${id}-label`} className="text-ui font-medium">
        {label}
      </span>
      <div className={cn("flex items-stretch gap-2", !bare && "rounded-[10px] border border-foreground/15 bg-background/45 p-1.5")}>
        <code
          id={id}
          aria-labelledby={`${id}-label`}
          className={cn("min-w-0 flex-1 self-center py-1 font-mono text-ui select-all", !bare && "px-2", shown === undefined ? "break-all" : "break-words")}
        >
          {shown ?? text}
        </code>
        <Button type="button" variant="secondary" size="sm" className="shrink-0 self-center" onClick={copy}>
          {copied ? <Check aria-hidden className="size-3.5" /> : <Copy aria-hidden className="size-3.5" />}
          {copied ? copiedLabel : copyLabel}
        </Button>
      </div>
      <p aria-live="polite" className="sr-only">
        {copied ? copiedLabel : ""}
      </p>
    </div>
  );
}
