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
 * The view project types open in until their editor exists: a short note that the document is kept but not shown
 * yet.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import { messages } from "./messages.ts";
import "./module.css";

/**
 * Says that the document is kept as it was brought in and cannot be shown here yet.
 *
 * @remarks
 * It reads nothing of the document, so opening a large map costs nothing beyond the shell's own work.
 *
 * @returns the note
 */
export function ReadOnlyNote(): ReactElement {
  const t = messages.useT();
  return (
    <div className="flex min-h-0 flex-1 flex-col items-start gap-2 px-6 py-8">
      <h2 className="text-title text-foreground">{t("readOnly.title")}</h2>
      <p className="max-w-[60ch] text-ui text-text-secondary">{t("readOnly.body")}</p>
    </div>
  );
}
