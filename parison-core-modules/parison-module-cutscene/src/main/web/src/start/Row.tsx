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
 * One of the questions around the steps: where the scene plays, who is in it, when it starts and what is different
 * afterward.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import { ChevronRight } from "lucide-react";
import type { LucideIcon } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import type { ReactElement, ReactNode } from "react";

/** The properties of {@link Row}. */
export interface RowProps {
  /** The sign before it. */
  readonly icon: LucideIcon;
  /** The question. */
  readonly label: string;
  /** The answer in short, for the folded row. */
  readonly value: string;
  /** Whether the answer is still open; nothing is wrong with that. */
  readonly open?: boolean;
  /** Whether it stands unfolded and cannot be folded, as on the first screen. */
  readonly first: boolean;
  /** Whether the person was sent here from elsewhere, which unfolds it. */
  readonly asked?: boolean;
  /** The fields. */
  readonly children: ReactNode;
}

/**
 * Shows a question and, unfolded, its fields.
 *
 * @param props - the question
 * @returns the row
 */
export function Row({ icon: Icon, label, value, open = false, first, asked = false, children }: RowProps): ReactElement {
  const id = useId();
  const [unfolded, setUnfolded] = useState(first);
  const panel = useRef<HTMLDivElement>(null);
  const was = useRef(first);
  // Once the scene has steps the questions make room, but never under the hands of somebody who answers one.
  useEffect(() => {
    if (was.current && !first && panel.current?.contains(document.activeElement) !== true) setUnfolded(false);
    was.current = first;
  }, [first]);
  const [sent, setSent] = useState(false);
  if (sent !== asked) {
    setSent(asked);
    if (asked) setUnfolded(true);
  }
  const shown = first || unfolded;
  const said = (
    <>
      <span className="shrink-0 font-medium">{label}</span>
      {first ? null : <span className={cn("min-w-0 truncate", open ? "text-text-secondary" : "text-foreground")}>{value}</span>}
    </>
  );
  return (
    <div className="flex min-w-0 flex-col">
      {first ? (
        <p id={`${id}-label`} className="text-ui flex items-center gap-2 px-2 pt-2 text-foreground">
          <Icon aria-hidden className="size-4 w-7 shrink-0 text-text-secondary" />
          {said}
        </p>
      ) : (
        <button
          type="button"
          id={`${id}-label`}
          aria-expanded={shown}
          aria-controls={shown ? `${id}-panel` : undefined}
          onClick={() => setUnfolded(!unfolded)}
          className="text-ui flex min-h-8 min-w-0 items-center gap-2 rounded-md px-2 py-1 text-start text-foreground outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring"
        >
          <Icon aria-hidden className="size-4 w-7 shrink-0 text-text-secondary" />
          {said}
          <ChevronRight aria-hidden className={cn("ms-auto size-4 shrink-0 text-text-secondary", shown && "rotate-90")} />
        </button>
      )}
      <div ref={panel}>
        {shown ? (
          <div key="panel" id={`${id}-panel`} role="group" aria-labelledby={`${id}-label`} className="flex min-w-0 flex-col gap-3 ps-11 pe-2 pt-1 pb-3">
            {children}
          </div>
        ) : null}
      </div>
    </div>
  );
}
