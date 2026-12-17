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
 * The German texts for the project switcher, the tabs, the path bar and the document screen.
 *
 * @packageDocumentation
 */

import type { FrameCatalog } from "../catalog.ts";

/**
 * The German frame texts.
 */
export const frame: FrameCatalog = {
  editor: {
    history: {
      undone: "Rückgängig gemacht",
      undoneLabel: "Rückgängig gemacht: {{label}}",
      redone: "Wiederhergestellt",
      redoneLabel: "Wiederhergestellt: {{label}}",
    },
    switchProjectCurrent: "{{project}}, Projekt wechseln",
    noProjects: "Noch keine Projekte.",
    chooseProject: "Projekt wählen",
    openDocuments: "Offene Dokumente",
    closeTab: "{{name}} schließen",
    closeThisTab: "Tab schließen",
    documentNotFound: "Dieses Dokument gibt es nicht, oder es wurde gelöscht.",
    toProject: "Zurück zum Projekt",
    explorerWidth: "{{width}} Pixel breit",
    changed: "geändert {{time}}",
    changedBy: "geändert {{time}} von {{name}}",
    tabHint: "Mittelklick oder Entf schließt den Tab",
    previewTab: "Vorschau, der nächste geöffnete Ort ersetzt sie",
    previewHint: "Doppelklick oder Eingabe hält diesen Ort offen; sonst ersetzt ihn der nächste Ort, den du öffnest",
    keepTab: "{{name}} offen halten",
    resizeExplorer: "Breite des Explorers ändern",
    hideExplorer: "Explorer ausblenden",
    showExplorer: "Explorer einblenden",
    facetProgress: "{{name}}: {{done}} von {{total}} fertig",
    moreTabs_one: "{{count}} weiterer",
    moreTabs_other: "{{count}} weitere",
    allTabs: "Alle offenen Tabs",
    tabFailed: "nicht gespeichert",
    tabPinned: "angeheftet",
    unpinTab: "{{name}} lösen",
    tabMenu: {
      label: "{{name}}",
      close: "Schließen",
      closeOthers: "Andere schließen",
      closeLeft: "Links davon schließen",
      closeRight: "Rechts davon schließen",
      closeSaved: "Gespeicherte schließen",
      closeAll: "Alle schließen",
      closeAllButPinned: "Alle außer angehefteten schließen",
      keep: "Offen halten",
      pin: "Tab anheften",
      unpin: "Tab lösen",
      reveal: "Im Explorer zeigen",
      copyName: "Namen kopieren",
      copyLocation: "Ordnerpfad kopieren",
      copyLink: "Link kopieren",
      copiedName: "Name kopiert",
      copiedLocation: "Ordnerpfad kopiert",
      copiedLink: "Link kopiert",
      copyFailed: "Dieser Browser hat das Kopieren nicht erlaubt.",
      noOthers: "Es gibt keine anderen Tabs",
      othersPinned: "Die anderen Tabs sind angeheftet",
      firstTab: "Das ist der erste Tab",
      leftPinned: "Die Tabs links davon sind angeheftet",
      lastTab: "Das ist der letzte Tab",
      rightPinned: "Die Tabs rechts davon sind angeheftet",
      allPinned: "Alle Tabs sind angeheftet",
      allUnsaved: "Alle Tabs haben ungespeicherte Änderungen",
      pinnedOrUnsaved: "Jeder Tab ist angeheftet oder hat ungespeicherte Änderungen",
      atTop: "Es liegt oben im Projekt, in keinem Ordner",
    },
    unsavedClose: {
      titleOne: "„{{name}}“ vor dem Schließen speichern?",
      titleMany: "{{count}} Dokumente vor dem Schließen speichern?",
      descriptionOne: "Seine letzten Änderungen sind noch nicht auf dem Server.",
      descriptionMany: "Ihre letzten Änderungen sind noch nicht auf dem Server.",
      list: "Dokumente mit ungespeicherten Änderungen",
      conflictTitleOne: "„{{name}}“ schließen, bevor du den Konflikt entschieden hast?",
      conflictTitleMany: "{{count}} Dokumente schließen, bevor du ihre Konflikte entschieden hast?",
      conflictKeep: "Schließen, später entscheiden",
      conflictDiscard: "Meine Fassungen verwerfen",
      conflicts_one: "{{count}} Konflikt wartet auf deine Entscheidung. Beim Schließen bleibt er in diesem Browser, und beim nächsten Öffnen des Dokuments wird er dir angeboten.",
      conflicts_other: "{{count}} Konflikte warten auf deine Entscheidung. Beim Schließen bleiben sie in diesem Browser, und beim nächsten Öffnen des Dokuments werden sie dir angeboten.",
      save: "Speichern und schließen",
      discard: "Änderungen verwerfen",
      cancel: "Abbrechen",
      saving: "Wird gespeichert …",
      stillUnsavedOne: "„{{name}}“ ließ sich nicht speichern und bleibt offen. Versuch es noch einmal, verwirf die Änderungen oder brich ab.",
      stillUnsavedMany: "{{count}} Dokumente ließen sich nicht speichern und bleiben offen. Versuch es noch einmal, verwirf die Änderungen oder brich ab.",
      undiscardedOne: "„{{name}}“ bleibt offen: Ein Teil der Änderungen war schon auf dem Weg zum Server und lässt sich nicht mehr verwerfen. Speichere und schließe, oder brich ab.",
      undiscardedMany: "{{count}} Dokumente bleiben offen: Ein Teil ihrer Änderungen war schon auf dem Weg zum Server und lässt sich nicht mehr verwerfen. Speichere und schließe, oder brich ab.",
    },
  },
};
