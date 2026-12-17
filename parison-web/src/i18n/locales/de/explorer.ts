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
 * The German texts for the explorer tree, its menus and its empty states.
 *
 * @packageDocumentation
 */

import type { ExplorerCatalog } from "../catalog.ts";

/**
 * The German explorer texts.
 */
export const explorer: ExplorerCatalog = {
  editor: {
    keyDelete: "Entf",
    newDocumentIn: "Neues Dokument in {{folder}}",
    loadingTree: "Projektbaum wird geladen …",
    emptyTree: "Noch keine Inhaltsbereiche.",
    emptyTreeAction: "Module wählen",
    contentHeading: "Inhalte",
    placesHeading: "Projekt",
    contentsOf: "Inhalte von {{project}}",
    collapseAll: "Alle einklappen",
    open: "Öffnen",
    rename: "Umbenennen",
    delete: "Löschen",
    changedSince: "Seit deinem letzten Besuch von {{name}} geändert",
    unsavedHere: "Ungespeicherte Änderungen in diesem Browser",
    workingIn: "Ich arbeite in",
    noLanguageFocus: "Alle Sprachen",
    accountMenu: "{{name}}, Konto",
    interfaceLanguage: "Sprache der Oberfläche",
    theme: "Darstellung",
    howIWorkIn: "So arbeite ich in {{project}}",
    facetShare: "{{done}} von {{total}} fertig",
    shareDone: "{{percent}} erledigt",
    sourceLanguage: "{{language}} (Ausgangssprache)",
  },
  presence: {
    person: "{{name}}",
    openBy: "Gerade geöffnet von {{names}}",
    here_one: "{{names}} ist hier",
    here_other: "{{names}} sind hier",
    offline: "Verbinde neu…",
    offlineHint: "Die Live-Verbindung ist unterbrochen. Wer noch hier ist, siehst du wieder, sobald sie zurück ist.",
    waiting: "Wartet auf das Speichern…",
    waitingHint: "Der Server ist gerade ausgelastet. Deine Änderungen bleiben erhalten und werden gespeichert, sobald er sie annimmt.",
  },
};
