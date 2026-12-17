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
 * What the person has to know before they go on: what a colleague took away where they were.
 *
 * @packageDocumentation
 */

import { Button } from "@parison/ui";
import { CircleSlash } from "lucide-react";
import { useSyncExternalStore } from "react";
import type { ReactElement, ReactNode } from "react";

import { putBackAnswer } from "../edit/answers.ts";
import { putBack } from "../edit/nodes.ts";
import { messages } from "../messages.ts";
import type { NodeJson } from "../script/document.ts";
import { partIn } from "./here/notices.ts";
import type { Notice, Notices } from "./here/notices.ts";
import type { DialogTools } from "./tools.ts";

/**
 * One thing to know, with what can be done about it. Its words are a live region of their own, apart from the buttons.
 *
 * @param props - the words and the buttons
 * @returns the line
 */
export function ToldLine({ children, buttons }: { readonly children: ReactNode; readonly buttons: ReactNode }): ReactElement {
  return (
    <div className="flex flex-wrap items-center gap-x-4 gap-y-2 rounded-[10px] bg-state-outdated-wash px-4 py-2.5">
      <p className="text-ui flex max-w-prose min-w-0 flex-1 basis-72 items-start gap-2 text-foreground">
        <CircleSlash aria-hidden className="mt-0.5 size-4 shrink-0 text-state-outdated-text" />
        <span role="status" className="min-w-0 break-words">
          {children}
        </span>
      </p>
      <div className="flex flex-wrap gap-2">{buttons}</div>
    </div>
  );
}

/** The properties of {@link Told}. */
export interface ToldProps {
  /** What was taken away. */
  readonly notices: Notices;
  /** What can be done with the conversation. */
  readonly tools: DialogTools;
  /** Names a part as it was. */
  readonly partName: (node: NodeJson) => string;
}

/**
 * Shows what colleagues took away. Each notice is its own place a screen reader reads out, without its buttons, so
 * nothing is read out again when another notice comes or one goes.
 *
 * @param props - what was taken away
 * @returns the lines
 */
export function Told({ notices, tools, partName }: ToldProps): ReactElement {
  const t = messages.useT();
  const list = useSyncExternalStore(notices.subscribe, notices.read);
  const words = (notice: Notice): string => {
    const part = partIn(notice);
    const place = part === undefined ? t("node.place") : partName(part);
    if (notice.answer !== undefined) return t("notice.answer", { place });
    return notice.count === 0 ? t("notice.part", { place }) : t("notice.partWith", { place, count: notice.count });
  };
  const back = (notice: Notice): void => {
    const edit = notice.answer === undefined ? putBack(notice.before, notice.node) : putBackAnswer(notice.before, notice.node, notice.answer);
    const refusal = tools.edit(edit);
    if (refusal !== null && refusal !== "nothing") return;
    notices.drop(notice.id);
    tools.go(notice.answer === undefined ? notice.node : `${notice.node}/${notice.answer}`);
  };
  return (
    <div className="flex flex-col gap-2">
      {list.map((notice) => (
        <ToldLine
          key={notice.id}
          buttons={
            <>
              <Button variant="secondary" size="sm" onClick={() => back(notice)}>
                {t("act.bringBack")}
              </Button>
              <Button
                variant="tertiary"
                size="sm"
                onClick={() => {
                  notices.drop(notice.id);
                  tools.settle();
                }}
              >
                {t("notice.fine")}
              </Button>
            </>
          }
        >
          {words(notice)}
        </ToldLine>
      ))}
    </div>
  );
}
