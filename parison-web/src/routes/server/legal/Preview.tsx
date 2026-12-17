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
 * The preview of a legal text while it is written.
 *
 * @packageDocumentation
 */

import { TriangleAlert } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { LegalMarkdown } from "@/legal/markdown";

/**
 * The text as people will read it. One that cannot be laid out is shown as it was written, with the
 * reason; it cannot be published that way either.
 *
 * @param props - the text and its language
 * @returns the preview
 */
export function LegalPreview({ source, lang }: { source: string; lang: string }): ReactElement {
  const { t } = useTranslation();
  if (source.trim() === "") {
    return <p className="text-ui text-text-secondary">{t("legal.editor.previewEmpty")}</p>;
  }
  return (
    <LegalMarkdown source={source} lang={lang} unshown={(
      <p className="flex items-start gap-2 text-ui text-pretty">
        <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0 text-state-problem-text" />
        {t("legal.editor.previewTooComplex")}
      </p>
    )} />
  );
}
