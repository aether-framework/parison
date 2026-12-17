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
 * Tells a person that the stage does not show all of the map in view, and whether more will come.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import { messages } from "../../messages.ts";
import type { PartsProgress } from "../partsLoader.ts";

/**
 * A note in the stage's upper corner while something in view is missing that should be there. Parts that are still read
 * need none, and neither does a place where the map is empty.
 *
 * @param props - how far the parts in view are
 * @returns the note, empty while nothing is wrong, so that a screen reader hears it once it fills
 */
export function StageNote(props: { readonly progress: PartsProgress }): ReactElement {
  const t = messages.useT();
  const text = props.progress === "failed" ? t("extend.stage.partFailed") : props.progress === "unreadable" ? t("extend.stage.partUnreadable") : null;
  return (
    <div role="status" className="pointer-events-none absolute inset-x-2 top-2 flex">
      {text === null ? null : <p className="max-w-full rounded-md border border-border bg-card px-2 py-1 text-ui text-foreground">{text}</p>}
    </div>
  );
}
