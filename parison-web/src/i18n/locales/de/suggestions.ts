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
 * The German texts of suggestions: the project's inbox of changes agents proposed, and the review in a document's
 * header.
 *
 * @packageDocumentation
 */

/**
 * The German suggestion texts.
 */
export const suggestions = {
  suggestions: {
    title: "Vorschläge",
    purpose: "Was Agenten in {{project}} ändern möchten. Nichts ändert sich, bevor jemand es annimmt.",
    forDocument: "Hier stehen die Vorschläge für {{document}}.",
    showAll: "Alle Dokumente zeigen",
    empty: "Nichts wartet",
    emptyHint: "Wenn ein Agent eine Änderung vorschlägt, statt sie zu machen, wartet sie hier, bis jemand sie annimmt oder ablehnt.",
    emptyDocument: "Für dieses Dokument wartet nichts.",
    failed: "Die Vorschläge ließen sich nicht lesen. Parison versucht es wieder, sobald sich etwas ändert.",
    retry: "Erneut versuchen",
    readOnly: "Du kannst diese Vorschläge lesen. Über sie entscheiden Mitglieder, die die Dokumente bearbeiten dürfen.",
    clearStale_one: "Veraltete entfernen ({{count}})",
    clearStale_other: "Veraltete entfernen ({{count}})",
    clearStaleHint: "Veraltete Vorschläge lassen sich nicht mehr annehmen: Worauf sie aufbauten, hat sich geändert. Sie zu entfernen ändert kein Dokument.",
    cleared_one: "{{count}} veralteten Vorschlag entfernt.",
    cleared_other: "{{count}} veraltete Vorschläge entfernt.",
    agent: {
      waiting_one: "{{count}} wartet",
      waiting_other: "{{count}} warten",
      stale_one: "{{count}} veraltet",
      stale_other: "{{count}} veraltet",
    },
    run: {
      label: "Änderungen {{when}}",
      changes_one: "{{count}} Änderung",
      changes_other: "{{count}} Änderungen",
      in: "in {{documents}}",
      more_one: "{{documents}} und {{count}} weiterem",
      more_other: "{{documents}} und {{count}} weiteren",
      why: "Begründung: {{reason}}",
      acceptAll_one: "Annehmen",
      acceptAll_other: "Alle {{count}} annehmen",
      rejectAll_one: "Ablehnen",
      rejectAll_other: "Alle ablehnen",
      rejectTitle_one: "Vorschlag von {{agent}} ablehnen?",
      rejectTitle_other: "{{count}} Vorschläge von {{agent}} ablehnen?",
      rejectText: "Kein Dokument ändert sich. Die Vorschläge sind danach weg und lassen sich nicht zurückholen.",
      rejectConfirm_one: "Ablehnen",
      rejectConfirm_other: "Alle ablehnen",
    },
    item: {
      accept: "Annehmen",
      reject: "Ablehnen",
      clear: "Entfernen",
      acceptNamed: "Annehmen: {{change}}",
      rejectNamed: "Ablehnen: {{change}}",
      clearNamed: "Entfernen: {{change}}",
      stale: "Veraltet: Das hat sich geändert, nachdem der Agent es gelesen hat, daher lässt es sich nicht mehr annehmen.",
      before: "Jetzt",
      after: "Vorschlag",
      open: "{{document}} öffnen",
      newDocument: "Neues Dokument",
    },
    outcome: {
      accepted: "Angenommen: {{change}}",
      stale: "Nicht übernommen: Der Vorschlag war veraltet. Nichts hat sich geändert.",
      refused: "Nicht übernommen: {{reason}}",
      rejected: "Abgelehnt: {{change}}",
      failed: "Das hat nicht geklappt: {{reason}}",
      runAccepted_one: "{{count}} Änderung angenommen.",
      runAccepted_other: "{{count}} Änderungen angenommen.",
      runStale_one: "{{count}} war veraltet und bleibt, wie sie ist.",
      runStale_other: "{{count}} waren veraltet und bleiben, wie sie sind.",
      runRefused_one: "{{count}} wurde nicht übernommen: {{reason}}",
      runRefused_other: "{{count}} wurden nicht übernommen: {{reason}}",
      runRejected_one: "{{count}} Vorschlag abgelehnt.",
      runRejected_other: "{{count}} Vorschläge abgelehnt.",
    },
    value: {
      nothing: "nichts",
      on: "an",
      off: "aus",
      items_one: "{{count}} Eintrag",
      items_other: "{{count}} Einträge",
      fields_one: "{{count}} Feld",
      fields_other: "{{count}} Felder",
      point: "{{x}}, {{y}}",
    },
    change: {
      add: "{{place}} hinzufügen",
      change: "{{place}} ändern",
      remove: "{{place}} entfernen",
      wholeDocument: "das ganze Dokument",
      aDocument: "ein Dokument",
      aLayer: "einer Ebene",
      objectAdd: "Ein Objekt auf {{layer}} hinzufügen",
      objectAddNamed: "„{{name}}“ auf {{layer}} hinzufügen",
      objectDelete: "Ein Objekt auf {{layer}} löschen",
      objectDeleteNamed: "„{{name}}“ auf {{layer}} löschen",
      objectMove: "Ein Objekt auf {{layer}} verschieben",
      objectMoveNamed: "„{{name}}“ auf {{layer}} verschieben",
      objectChange: "Ein Objekt auf {{layer}} ändern",
      objectChangeNamed: "„{{name}}“ auf {{layer}} ändern",
      paint_one: "{{count}} Kachel auf {{layer}} malen",
      paint_other: "{{count}} Kacheln auf {{layer}} malen",
      erase_one: "{{count}} Kachel auf {{layer}} löschen",
      erase_other: "{{count}} Kacheln auf {{layer}} löschen",
      cellAt: "Spalte {{x}}, Zeile {{y}}",
      cellsInRow: "Zeile {{y}}, Spalten {{fromX}} bis {{toX}}",
      cellsInColumn: "Spalte {{x}}, Zeilen {{fromY}} bis {{toY}}",
      cellsInArea: "Spalten {{fromX}} bis {{toX}}, Zeilen {{fromY}} bis {{toY}}",
      documentCreate: "Dokument „{{name}}“ anlegen",
      inFolder: "Ort: {{folder}}",
      top: "oberste Ebene des Projekts",
      documentDelete: "„{{document}}“ löschen",
      documentRename: "„{{document}}“ umbenennen",
      documentMove: "„{{document}}“ in einen anderen Ordner verschieben",
      elsewhere: "sein jetziger Ordner",
      unknown: "Eine Änderung, die diese Parison-Version nicht zeigen kann",
    },
    header: {
      button_one: "{{count}} Vorschlag",
      button_other: "{{count}} Vorschläge",
      title: "Was Agenten hier ändern möchten",
      text: "Nichts ändert sich, bevor du annimmst. Jede Änderung wird genau so übernommen, wie sie vorgeschlagen ist, oder gar nicht.",
      inView: "Dieser Editor zeigt sie dort, wo sie hingehören.",
      openInbox: "Alle Vorschläge des Projekts",
    },
  },
};
