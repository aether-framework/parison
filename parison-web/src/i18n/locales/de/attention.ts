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
 * The German texts of what needs attention: the problems checks found in a project's documents, in the project's
 * view, in a document's header and beside each document in the explorer.
 *
 * @packageDocumentation
 */

/**
 * The German texts of what needs attention.
 */
export const attention = {
  attention: {
    title: "Braucht Aufmerksamkeit",
    purpose: "Was in den Dokumenten von {{project}} nicht stimmt, geprüft bei jedem Speichern. Behebst du es im Dokument, verschwindet es aus dieser Liste.",
    severity: {
      error: "Fehler",
      warning: "Warnung",
      info: "Hinweis",
    },
    count_one: "{{count}} Problem",
    count_other: "{{count}} Probleme",
    errors_one: "{{count}} Fehler",
    errors_other: "{{count}} Fehler",
    warnings_one: "{{count}} Warnung",
    warnings_other: "{{count}} Warnungen",
    notes_one: "{{count}} Hinweis",
    notes_other: "{{count}} Hinweise",
    mark: "Braucht Aufmerksamkeit: {{summary}}",
    checking: "Die letzten Änderungen werden geprüft …",
    failed: "Die Liste konnte nicht gelesen werden und ist vielleicht nicht aktuell.",
    retry: "Neu lesen",
    empty: "Nichts braucht Aufmerksamkeit",
    emptyHint: "Findet eine Prüfung etwas in einem Dokument, steht es hier und neben dem Dokument.",
    open: "{{document}} öffnen",
    at: "Bei {{place}}",
    header: {
      title: "Was hier Aufmerksamkeit braucht",
      text: "Gefunden von den Prüfungen, als dieses Dokument zuletzt gespeichert wurde.",
      showAll: "Alles, was Aufmerksamkeit braucht",
    },
  },
};
