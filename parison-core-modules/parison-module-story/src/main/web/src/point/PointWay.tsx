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
 * Where a moment stands among the others, and the way to them.
 *
 * @packageDocumentation
 */

import { openDocument } from "@parison/module-sdk";
import { Button, IconButton } from "@parison/ui";
import { ArrowDown, ArrowLeft, ArrowUp } from "lucide-react";
import type { ReactElement } from "react";

import type { StoryPoint } from "../model/points.ts";

import { pointMessages } from "./messages.ts";

/** The properties of {@link PointWay}. */
export interface PointWayProps {
  /** The document id of the moment. */
  readonly id: string;
  /** The document id of the story; `null` while there is none to go to. */
  readonly storyId: string | null;
  /** The moments in order. */
  readonly points: readonly StoryPoint[];
}

/**
 * Shows the way back to the list, the moment's number, and the moments before and after it.
 *
 * @param props - the properties
 * @returns the way
 */
export function PointWay({ id, storyId, points }: PointWayProps): ReactElement {
  const t = pointMessages.useT();
  const at = points.findIndex((point) => point.id === id);
  const before = points[at - 1];
  const after = points[at + 1];
  return (
    <nav aria-label={t("way.label")} className="flex min-h-9 flex-wrap items-center gap-2">
      {storyId === null ? null : (
        <Button variant="tertiary" size="sm" className="-ml-2" onClick={() => openDocument(storyId, { intent: { tab: "moments" } })}>
          <ArrowLeft aria-hidden />
          {t("way.back")}
        </Button>
      )}
      {at === -1 ? null : (
        <div className="ml-auto flex items-center gap-2">
          <span className="text-ui figures text-text-secondary">{t("way.place", { number: at + 1, count: points.length })}</span>
          <IconButton size="compact" variant="tertiary" disabled={before === undefined} label={t("way.before", { title: before?.content.title ?? "" })} icon={<ArrowUp aria-hidden />} onClick={() => { if (before !== undefined) openDocument(before.id); }} />
          <IconButton size="compact" variant="tertiary" disabled={after === undefined} label={t("way.after", { title: after?.content.title ?? "" })} icon={<ArrowDown aria-hidden />} onClick={() => { if (after !== undefined) openDocument(after.id); }} />
        </div>
      )}
    </nav>
  );
}
