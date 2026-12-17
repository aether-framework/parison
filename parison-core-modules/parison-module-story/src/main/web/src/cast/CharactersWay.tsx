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
 * Says what keeps the person from choosing a character, and shows the way to where characters are made.
 *
 * @packageDocumentation
 */

import { openDocument } from "@parison/module-sdk";
import { Button, StateIcon } from "@parison/ui";
import type { ReactElement } from "react";

import { castMessages } from "./messages.ts";
import type { Characters } from "./useCharacters.ts";

/** The properties of {@link CharactersWay}. */
export interface CharactersWayProps {
  /** The characters of the project. */
  readonly characters: Characters;
  /** Whether the person may make changes here; somebody who only reads is not sent to make characters. */
  readonly canEdit: boolean;
  /** Whether the way is the one thing to do on the screen. */
  readonly main?: boolean;
}

/**
 * Shows nothing while there are characters to choose from. It makes none by itself: the person goes to the module
 * that does.
 *
 * @param props - the properties
 * @returns what is in the way, or `null`
 */
export function CharactersWay({ characters, canEdit, main = false }: CharactersWayProps): ReactElement | null {
  const t = castMessages.useT();
  const { status, names, list, retry } = characters;
  if (status === "off") return <p className="text-ui text-pretty text-text-secondary">{t("characters.off")}</p>;
  if (status === "loading") return <p role="status" className="text-ui text-text-secondary">{t("characters.reading")}</p>;
  if (status === "error") {
    return (
      <div role="alert" className="flex flex-col items-start gap-2">
        <p className="text-ui flex items-start gap-2 text-foreground">
          <StateIcon state="problem" className="mt-0.5 shrink-0" />
          {t("characters.unread")}
        </p>
        <Button variant="secondary" size="sm" onClick={retry}>{t("characters.readAgain")}</Button>
      </div>
    );
  }
  if (names.size > 0) return null;
  return (
    <div className="flex flex-col items-start gap-3">
      <p className="text-ui text-pretty text-text-secondary">{t("characters.none")}{canEdit && list === null ? ` ${t("characters.noCast")}` : ""}</p>
      {canEdit && list !== null ? <Button variant={main ? "primary" : "secondary"} onClick={() => openDocument(list)}>{t("characters.goTo")}</Button> : null}
    </div>
  );
}
