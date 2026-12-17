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
 * A line below a field that says something about it.
 *
 * @packageDocumentation
 */

import { CircleAlert } from "lucide-react";
import type { ReactElement, ReactNode } from "react";

/** The properties of {@link Hint}. */
export interface HintProps {
  /** Whether something is wrong, which an icon says besides the color. */
  readonly problem?: boolean;
  /** The words. */
  readonly children: ReactNode;
}

/**
 * Draws a line below a field.
 *
 * @param props - the words
 * @returns the line
 */
export function Hint({ problem = false, children }: HintProps): ReactElement {
  if (!problem) return <p className="text-caption text-text-secondary">{children}</p>;
  return (
    <p role="status" className="text-caption flex items-start gap-1.5 text-state-problem-text">
      <CircleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" />
      <span className="min-w-0">{children}</span>
    </p>
  );
}
