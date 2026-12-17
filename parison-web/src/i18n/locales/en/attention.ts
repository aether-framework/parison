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
 * The English texts of what needs attention: the problems checks found in a project's documents, in the project's
 * view, in a document's header and beside each document in the explorer.
 *
 * @packageDocumentation
 */

/**
 * The English texts of what needs attention, the reference every other language must match key for key.
 */
export const attention = {
  attention: {
    title: "Needs attention",
    purpose: "What is wrong in the documents of {{project}}, found each time one is stored. Fix it in the document and it leaves this list.",
    severity: {
      error: "Error",
      warning: "Warning",
      info: "Note",
    },
    count_one: "{{count}} problem",
    count_other: "{{count}} problems",
    errors_one: "{{count}} error",
    errors_other: "{{count}} errors",
    warnings_one: "{{count}} warning",
    warnings_other: "{{count}} warnings",
    notes_one: "{{count}} note",
    notes_other: "{{count}} notes",
    mark: "Needs attention: {{summary}}",
    checking: "Checking the latest changes…",
    failed: "The list could not be read, so it may be out of date.",
    retry: "Read again",
    empty: "Nothing needs attention",
    emptyHint: "When a check finds something wrong in a document, it shows up here and next to the document.",
    open: "Open {{document}}",
    at: "At {{place}}",
    header: {
      title: "What needs attention here",
      text: "Found by the checks when this document was last stored.",
      showAll: "Everything that needs attention",
    },
  },
};
