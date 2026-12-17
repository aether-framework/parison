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
 * Small pieces the legal pages share: dates, the reading frame of a document and its facts line.
 *
 * @packageDocumentation
 */

import type { ReactNode } from "react";
import { useTranslation } from "react-i18next";

import type { LegalDocumentKind } from "@/api/legal";

/**
 * A day, written out in the reader's language, such as "December 1, 2026".
 *
 * @param iso - the instant as an ISO-8601 string, or a plain day such as `2026-12-01`, which is the same day everywhere
 * @param language - the reader's language
 * @returns the day
 */
export function legalDate(iso: string, language: string): string {
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? iso : new Intl.DateTimeFormat(language, { dateStyle: "long", ...(/^\d{4}-\d{2}-\d{2}$/.test(iso) ? { timeZone: "UTC" } : {}) }).format(date);
}

/**
 * The words for a document's kind, when it has no title of its own yet.
 *
 * @param kind - the kind
 * @returns the translation key
 */
export function kindKey(kind: LegalDocumentKind): string {
  return `legal.kind.${kind}`;
}

/** The properties of {@link VersionFacts}. */
export interface VersionFactsProps {
  /** The version's label. */
  label: string;
  /** When it applies from, if said. */
  effectiveAt?: string | null;
  /** When it was published, if it was. */
  publishedAt?: string | null;
}

/**
 * The line under a document's title that says which version it is and since when it applies.
 *
 * @param props - the version
 * @returns the line
 */
export function VersionFacts({ label, effectiveAt, publishedAt }: VersionFactsProps): ReactNode {
  const { t, i18n } = useTranslation();
  const since = effectiveAt ?? publishedAt ?? null;
  return (
    <p className="text-ui text-text-secondary">
      {since === null
        ? t("legal.version", { label })
        : t(effectiveAt ? "legal.versionEffective" : "legal.versionPublished", { label, date: legalDate(since, i18n.language) })}
    </p>
  );
}
