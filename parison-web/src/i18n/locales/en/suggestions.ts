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
 * The English texts of suggestions: the project's inbox of changes agents proposed, and the review in a document's
 * header.
 *
 * @packageDocumentation
 */

/**
 * The English suggestion texts.
 */
export const suggestions = {
  suggestions: {
    title: "Suggestions",
    purpose: "What agents want to change in {{project}}. Nothing changes until someone accepts it.",
    forDocument: "Showing the suggestions for {{document}}.",
    showAll: "Show all documents",
    empty: "Nothing is waiting",
    emptyHint: "When an agent suggests a change instead of making it, the change waits here until someone accepts or rejects it.",
    emptyDocument: "Nothing is waiting for this document.",
    failed: "The suggestions could not be read. Parison tries again as soon as anything changes.",
    retry: "Try again",
    readOnly: "You can read these suggestions. Members who may edit the documents decide them.",
    clearStale_one: "Clear out-of-date ({{count}})",
    clearStale_other: "Clear out-of-date ({{count}})",
    clearStaleHint: "Out-of-date suggestions can no longer be accepted: what they were based on changed. Clearing them changes no document.",
    cleared_one: "Cleared {{count}} out-of-date suggestion.",
    cleared_other: "Cleared {{count}} out-of-date suggestions.",
    agent: {
      waiting_one: "{{count}} waiting",
      waiting_other: "{{count}} waiting",
      stale_one: "{{count}} out of date",
      stale_other: "{{count}} out of date",
    },
    run: {
      label: "Changes from {{when}}",
      changes_one: "{{count}} change",
      changes_other: "{{count}} changes",
      in: "in {{documents}}",
      more_one: "{{documents}} and {{count}} more",
      more_other: "{{documents}} and {{count}} more",
      why: "Why: {{reason}}",
      acceptAll_one: "Accept",
      acceptAll_other: "Accept all {{count}}",
      rejectAll_one: "Reject",
      rejectAll_other: "Reject all",
      rejectTitle_one: "Reject {{agent}}’s suggestion?",
      rejectTitle_other: "Reject {{count}} suggestions by {{agent}}?",
      rejectText: "No document changes. The suggestions are gone and cannot be brought back.",
      rejectConfirm_one: "Reject",
      rejectConfirm_other: "Reject all",
    },
    item: {
      accept: "Accept",
      reject: "Reject",
      clear: "Clear",
      acceptNamed: "Accept: {{change}}",
      rejectNamed: "Reject: {{change}}",
      clearNamed: "Clear: {{change}}",
      stale: "Out of date: this changed after the agent looked at it, so it can no longer be accepted.",
      before: "Now",
      after: "Suggested",
      open: "Open {{document}}",
      newDocument: "New document",
    },
    outcome: {
      accepted: "Accepted: {{change}}",
      stale: "Not applied: it had gone out of date. Nothing changed.",
      refused: "Not applied: {{reason}}",
      rejected: "Rejected: {{change}}",
      failed: "That did not work: {{reason}}",
      runAccepted_one: "Accepted {{count}} change.",
      runAccepted_other: "Accepted {{count}} changes.",
      runStale_one: "{{count}} had gone out of date and was left as it is.",
      runStale_other: "{{count}} had gone out of date and were left as they are.",
      runRefused_one: "{{count}} was not applied: {{reason}}",
      runRefused_other: "{{count}} were not applied: {{reason}}",
      runRejected_one: "Rejected {{count}} suggestion.",
      runRejected_other: "Rejected {{count}} suggestions.",
    },
    value: {
      nothing: "nothing",
      on: "on",
      off: "off",
      items_one: "{{count}} item",
      items_other: "{{count}} items",
      fields_one: "{{count}} field",
      fields_other: "{{count}} fields",
      point: "{{x}}, {{y}}",
    },
    change: {
      add: "Add {{place}}",
      change: "Change {{place}}",
      remove: "Remove {{place}}",
      wholeDocument: "the whole document",
      aDocument: "a document",
      aLayer: "a layer",
      objectAdd: "Add an object to {{layer}}",
      objectAddNamed: "Add “{{name}}” to {{layer}}",
      objectDelete: "Delete an object from {{layer}}",
      objectDeleteNamed: "Delete “{{name}}” from {{layer}}",
      objectMove: "Move an object on {{layer}}",
      objectMoveNamed: "Move “{{name}}” on {{layer}}",
      objectChange: "Change an object on {{layer}}",
      objectChangeNamed: "Change “{{name}}” on {{layer}}",
      paint_one: "Paint {{count}} tile on {{layer}}",
      paint_other: "Paint {{count}} tiles on {{layer}}",
      erase_one: "Erase {{count}} tile on {{layer}}",
      erase_other: "Erase {{count}} tiles on {{layer}}",
      cellAt: "Column {{x}}, row {{y}}",
      cellsInRow: "Row {{y}}, columns {{fromX}} to {{toX}}",
      cellsInColumn: "Column {{x}}, rows {{fromY}} to {{toY}}",
      cellsInArea: "Columns {{fromX}} to {{toX}}, rows {{fromY}} to {{toY}}",
      documentCreate: "Create the document “{{name}}”",
      inFolder: "Folder: {{folder}}",
      top: "top of the project",
      documentDelete: "Delete “{{document}}”",
      documentRename: "Rename “{{document}}”",
      documentMove: "Move “{{document}}” to another folder",
      elsewhere: "its folder now",
      unknown: "A change this version of Parison cannot show",
    },
    header: {
      button_one: "{{count}} suggestion",
      button_other: "{{count}} suggestions",
      title: "What agents want to change here",
      text: "Nothing changes until you accept. Each change is applied exactly as suggested, or not at all.",
      inView: "This editor shows them where they belong.",
      openInbox: "All suggestions of the project",
    },
  },
};
