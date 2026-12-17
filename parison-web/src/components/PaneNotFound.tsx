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
 * The notice the shell shows in a pane for a page, project or document that is not there.
 *
 * @remarks
 * Loading and failures come from `@parison/ui`; this notice stays with the shell because it links with the shell's
 * router.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";
import { Link } from "react-router";

/**
 * Shows inside a pane that what was asked for is not there, and where to go instead.
 *
 * @remarks
 * For a page, project or document that does not exist, or no longer does. The message is the page's heading, so a
 * screen reader meets it first, and one link leads on.
 *
 * @param props - the message, where the link leads, and what it says
 * @returns the notice, set where the content would have been
 */
export function PaneNotFound({ message, to, linkLabel }: { message: string; to: string; linkLabel: string }): ReactElement {
  return (
    <div className="flex flex-1 items-start justify-center p-6 sm:pt-12">
      <div className="flex w-full max-w-lg flex-col items-start gap-2">
        <h1 className="text-[0.9375rem] leading-snug font-semibold text-pretty">{message}</h1>
        <Link
          to={to}
          className={
            "rounded-[5px] text-[0.8125rem] text-accent-text underline underline-offset-4 outline-none focus-visible:ring-2 "
            + "focus-visible:ring-ring forced-colors:focus-visible:outline-2 forced-colors:focus-visible:outline-solid"
          }
        >
          {linkLabel}
        </Link>
      </div>
    </div>
  );
}
