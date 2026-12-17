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
 * Says on a screen that its document is not being saved because one text in it is too long or one list has too many entries,
 * also when that is on another screen.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import type { ContentContext, DocumentHandle, JsonPath } from "@parison/module-sdk";
import { Button, StateIcon } from "@parison/ui";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import { LIST_LIMIT, overLimit } from "../model/limits.ts";

/** The properties of {@link SavingStopped}. */
export interface SavingStoppedProps<T> {
  /** The document. */
  readonly document: DocumentHandle<T>;
  /** What is not saved, as a sentence, such as "Nothing in this story is saved at the moment.". */
  readonly told: string;
  /** Names a place of the document, as its document type does. */
  readonly placeOf: (path: JsonPath, content: T, context: ContentContext) => string;
  /** Returns what brings the person to the text or list: `here` if it is on the screen and says so itself, `null` for no way. */
  readonly wayTo: (path: JsonPath) => (() => void) | "here" | null;
}

/**
 * Shows nothing while everything fits. Put it at the top of every screen of a document with long texts: the server
 * takes a document whole or not at all, so one text that is too long stops every other change too.
 *
 * @typeParam T - the content of the document
 * @param props - the properties
 * @returns the message, read aloud when it appears, with the way to what is over its limit
 */
export function SavingStopped<T>({ document, told, placeOf, wayTo }: SavingStoppedProps<T>): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const over = document.canEdit ? overLimit(document.content) : null;
  const way = over === null ? "here" : wayTo(over.path);
  return (
    <div className="flex flex-col items-start gap-2 empty:hidden">
      <div role="status" className="empty:hidden">
        {over === null || way === "here" ? null : (
          <p className="text-ui flex items-start gap-1.5 text-foreground">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            <span className="text-pretty">
              <span className="font-medium">{told}</span> {t(over.kind === "text" ? "field.stopped" : "field.tooMany", {
                place: placeOf(over.path, document.content, { language }),
                limit: new Intl.NumberFormat(language).format(LIST_LIMIT),
              })}
            </span>
          </p>
        )}
      </div>
      {typeof way !== "function" ? null : (
        <Button variant="secondary" size="sm" onClick={way}>
          {t(over?.kind === "list" ? "field.toTooMany" : "field.toTooLong")}
        </Button>
      )}
    </div>
  );
}
