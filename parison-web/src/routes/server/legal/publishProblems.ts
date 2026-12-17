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
 * The reasons the server refuses to publish a legal draft, read and worded.
 *
 * @packageDocumentation
 */

import { LEGAL_PUBLISH_INVALID_TYPE } from "@parison/module-sdk/host";
import type { TFunction } from "i18next";

import { ApiError } from "@/api/client";
import type { PublishError } from "@/api/legal";

/**
 * Reads the reasons a draft cannot be published from a refusal, if it is one.
 *
 * @param error - the failure
 * @returns the reasons, or `null` for any other failure
 */
export function publishErrorsOf(error: unknown): PublishError[] | null {
  if (!(error instanceof ApiError) || error.status !== 422 || error.type !== LEGAL_PUBLISH_INVALID_TYPE) return null;
  const errors = (error.body as { errors?: unknown } | undefined)?.errors;
  if (!Array.isArray(errors)) return [];
  return errors.filter((one): one is PublishError => typeof one === "object" && one !== null && typeof (one as PublishError).message === "string");
}

/**
 * Words one reason a publish was refused for, in the page's language. The language a reason concerns is named
 * beside it, so the words leave it out; a reason this page does not know keeps the server's words.
 *
 * @param problem - the reason
 * @param t - the translation
 * @returns the words
 */
export function publishReason(problem: PublishError, t: TFunction): string {
  switch (problem.code) {
    case "NO_TEXT":
      return t("legal.publish.reasons.noText");
    case "FALLBACK_LANGUAGE_MISSING":
      return t("legal.publish.reasons.fallbackMissing");
    case "EMPTY_TEXT":
      return t("legal.publish.reasons.emptyText");
    case "UNRESOLVED_PLACEHOLDER": {
      const placeholder = /\[\[([^\]]+)\]\]/.exec(problem.message)?.[1];
      return placeholder ? t("legal.publish.reasons.placeholder", { placeholder: `[[${placeholder}]]` }) : t("legal.publish.reasons.placeholderAny");
    }
    case "TOO_COMPLEX":
      return t("legal.publish.reasons.tooComplex");
    default:
      return problem.message;
  }
}
