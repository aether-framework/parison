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
 * A thread as it is named everywhere: its color and its name, never the color alone.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import type { ReactElement } from "react";

import { threadFill } from "./palette.ts";

/** The properties of {@link ThreadMark}. */
export interface ThreadMarkProps {
  /** What the thread is called. */
  readonly name: string;
  /** The key of its color. */
  readonly color: string;
  /** Extra classes. */
  readonly className?: string;
}

/**
 * Names a thread.
 *
 * @param props - the properties
 * @returns the color and the name
 */
export function ThreadMark({ name, color, className }: ThreadMarkProps): ReactElement {
  return (
    <span className={cn("inline-flex min-w-0 items-center gap-1.5", className)}>
      <span aria-hidden className={cn("size-2 shrink-0 rounded-full forced-color-adjust-none", threadFill(color))} />
      <span className="truncate">{name}</span>
    </span>
  );
}
