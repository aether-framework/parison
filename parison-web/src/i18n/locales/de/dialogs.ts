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
 * The German texts for the dialogs for documents and projects, and the data view.
 *
 * @packageDocumentation
 */

import type { DialogsCatalog } from "../catalog.ts";

/**
 * The German dialogs texts.
 */
export const dialogs: DialogsCatalog = {
  editor: {
    nameTaken: "„{{name}}“ gibt es in diesem Ordner schon.",
    newDocument: "Neues Dokument",
    newDocumentOf: "Neu: {{type}}",
    createsIn: "Wird in {{place}} von {{project}} angelegt.",
    deleteTitle: "„{{name}}“ löschen?",
    deleteKind: "{{type}} in {{area}}. Gleich danach kannst du das in der Meldung rückgängig machen.",
    deleteKindOnly: "Gleich danach kannst du das in der Meldung rückgängig machen.",
    deleteLostIn_one: "{{count}} Eintrag in {{languages}} geht mit.",
    deleteLostIn_other: "{{count}} Einträge in {{languages}} gehen mit.",
    deleteLostItems_one: "{{count}} Eintrag geht mit.",
    deleteLostItems_other: "{{count}} Einträge gehen mit.",
    deleteLostAll: "Alles darin geht mit.",
    deleteAction: "„{{name}}“ löschen",
    newName: "Neuer Name",
    contentArea: "Inhaltsbereich",
    documentType: "Was angelegt wird",
    documentName: "Name",
    create: "Anlegen",
    createOf: "{{type}} anlegen",
    alreadyThere: "Schon da",
    onlyOne: "{{type}} gibt es nur einmal pro Projekt. In deinem gibt es schon „{{name}}“.",
    onlyOneInTrash: "{{type}} gibt es nur einmal pro Projekt, und deins liegt im Papierkorb: „{{name}}“. Es behält seinen Platz, bis der Papierkorb geleert wird.",
    onlyOneHidden: "{{type}} gibt es nur einmal pro Projekt, und deins hat schon eins, an einer Stelle, die du nicht öffnen kannst.",
    openExisting: "„{{name}}“ öffnen",
  },
  newProject: {
    importOr: "Oder mit einem Archiv beginnen",
  },
  dataView: {
    noEditorTitle: "Für diesen Inhalt gibt es noch keinen Editor",
    otherVersionTitle: "Der Editor passt noch nicht zu diesem Dokument",
    insteadTitle: "Die Daten statt des Editors",
    offTitle: "Nur lesbar, solange sein Modul aus ist",
    reason: "Parison hat für diese Art von Inhalt keinen Editor, deshalb kannst du ihn hier lesen, aber nicht ändern.",
    headOnly: "Hier steht nur der Kopf: Das Dokument ist in Teilen gespeichert, und seine Teile sind hier ausgelassen.",
    showAs: "Daten anzeigen als",
    outline: "Gliederung",
    json: "JSON",
    fields_one: "{{count}} Feld",
    fields_other: "{{count}} Felder",
    items_one: "{{count}} Element",
    items_other: "{{count}} Elemente",
    noFields: "keine Felder",
    noItems: "keine Elemente",
    single: "ein einzelner Wert",
    item: "Element {{number}}",
    yes: "Ja",
    no: "Nein",
    empty: "Leer",
    emptyText: "Leerer Text",
    more_one: "{{count}} weiteres anzeigen",
    more_other: "{{count}} weitere von {{total}} anzeigen",
  },
};
