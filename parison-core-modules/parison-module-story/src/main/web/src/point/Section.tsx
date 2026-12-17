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
 * One question about a moment with what answers it.
 *
 * @packageDocumentation
 */

import { useId } from "react";
import type { ReactElement, ReactNode } from "react";

/** The properties of {@link Section}. */
export interface SectionFrameProps {
  /** The question. */
  readonly title: string;
  /** What answers it. */
  readonly children: ReactNode;
}

/**
 * Shows a question and its answer, as a group that the question names.
 *
 * @param props - the properties
 * @returns the group
 */
export function Section({ title, children }: SectionFrameProps): ReactElement {
  const id = useId();
  return (
    <section aria-labelledby={id} tabIndex={-1} className="flex flex-col gap-2 outline-none">
      <h2 id={id} className="text-ui font-medium text-foreground">{title}</h2>
      {children}
    </section>
  );
}
