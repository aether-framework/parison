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
 * The browser tab's title: what is in front, then where it is, then the product, so a person with many tabs, or a
 * screen reader announcing the page, knows which one this is.
 *
 * @packageDocumentation
 */

import { useEffect } from "react";

/** The product's name, the last part of every title and the whole title where nothing more is known. */
export const PRODUCT_TITLE = "Parison";

/**
 * Builds a title from its parts, the most specific first, leaving out empty ones.
 *
 * @example
 * ```ts
 * pageTitle(["Dialogue Sonnenbach", "Starely"]); // "Dialogue Sonnenbach · Starely · Parison"
 * ```
 *
 * @param parts - what is in front and where it is, most specific first; `null`, `undefined` and empty parts are skipped
 * @returns the title, ending in the product's name
 */
export function pageTitle(parts: readonly (string | null | undefined)[]): string {
  return [...parts.filter((part): part is string => typeof part === "string" && part.trim() !== ""), PRODUCT_TITLE].join(" · ");
}

/**
 * Sets the browser tab's title while the calling component is shown.
 *
 * @remarks
 * The title is set after every change of its parts. When the component goes away the product's name stays, until the
 * next page sets its own.
 *
 * @param parts - what is in front and where it is, most specific first
 */
export function useDocumentTitle(parts: readonly (string | null | undefined)[]): void {
  const title = pageTitle(parts);
  useEffect(() => {
    document.title = title;
    return () => {
      document.title = PRODUCT_TITLE;
    };
  }, [title]);
}
