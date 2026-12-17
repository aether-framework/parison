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
 * The German texts for the empty editor and the home screen without a project.
 *
 * @packageDocumentation
 */

import type { StartCatalog } from "../catalog.ts";

/**
 * The German start texts.
 */
export const start: StartCatalog = {
  editor: {},
  start: {
    continueHeading: "Wo du aufgehört hast",
    later: "Für später aufgehoben: {{items}}.",
    laterLanguage: "deine Sprache",
    laterAnswer: "Jetzt beantworten",
    chooseHeading: "Was machst du in {{project}}?",
    chooseText: "Solange du nichts gewählt hast, steht hier die ganze offene Arbeit des Projekts. Wähle, was du machst, dann kommt deine eigene Arbeit hier und im Explorer zuerst.",
    choose: "Auswählen, was ich mache",
    continue: "Weitermachen",
    continueIn: "In {{document}} weitermachen",
    lastOpened: "Zuletzt geöffnet {{time}}",
    workIn: "Deine Arbeit in {{language}}",
    work: "Deine Arbeit",
    openWork: "Offene Arbeit",
    nothingOpenIn: "Nichts offen in {{language}}.",
    nothingOpen: "Nichts offen für dich.",
    nothingYet: "In {{project}} gibt es noch keine Dokumente.",
    createFirst: "Erstes Dokument anlegen",
    chooseAreas: "Wählen, was {{project}} enthält",
    inviteText: "Arbeitest du mit anderen? Füge sie hinzu und schlag vor, was jeder von ihnen macht.",
    invite: "Team einladen",
    workFailed: "Deine offene Arbeit konnte nicht gelesen werden.",
    openDocument: "{{document}} öffnen",
    moreDocuments_one: "{{count}} weiteres zeigen",
    moreDocuments_other: "{{count}} weitere zeigen",
    fewerDocuments: "Weniger zeigen",
    doneDocuments_one: "{{count}} Dokument fertig",
    doneDocuments_other: "{{count}} Dokumente fertig",
    otherWork: "Weitere Arbeit",
    since: "Seit deinem letzten Besuch",
    sinceVisit: "Seit deinem letzten Besuch ({{time}})",
    changesFailed: "Was andere geändert haben, konnte nicht gelesen werden.",
    changed: "{{name}} hat {{document}} geändert",
    tree: {
      movedToTop: "{{name}} hat „{{document}}“ auf die oberste Ebene des Projekts verschoben",
      movedManyToTop_one: "{{name}} hat {{count}} Dokument auf die oberste Ebene des Projekts verschoben",
      movedManyToTop_other: "{{name}} hat {{count}} Dokumente auf die oberste Ebene des Projekts verschoben",
      folderMovedToTop: "{{name}} hat den Ordner „{{folder}}“ auf die oberste Ebene des Projekts verschoben",
      moved: "{{name}} hat „{{document}}“ verschoben",
      movedTo: "{{name}} hat „{{document}}“ nach {{place}} verschoben",
      movedMany_one: "{{name}} hat {{count}} Dokument verschoben",
      movedMany_other: "{{name}} hat {{count}} Dokumente verschoben",
      movedManyTo_one: "{{name}} hat {{count}} Dokument nach {{place}} verschoben",
      movedManyTo_other: "{{name}} hat {{count}} Dokumente nach {{place}} verschoben",
      renamed: "{{name}} hat „{{before}}“ in „{{document}}“ umbenannt",
      deleted: "{{name}} hat „{{document}}“ gelöscht",
      restored: "{{name}} hat „{{document}}“ wiederhergestellt",
      folderCreated: "{{name}} hat den Ordner „{{folder}}“ angelegt",
      folderRenamed: "{{name}} hat den Ordner „{{before}}“ in „{{folder}}“ umbenannt",
      folderMoved: "{{name}} hat den Ordner „{{folder}}“ verschoben",
      folderMovedTo: "{{name}} hat den Ordner „{{folder}}“ nach {{place}} verschoben",
      folderDeleted: "{{name}} hat den Ordner „{{folder}}“ gelöscht",
      folderRestored: "{{name}} hat den Ordner „{{folder}}“ wiederhergestellt",
      fileAdded: "{{name}} hat die Datei „{{file}}“ hinzugefügt",
      fileReplaced: "{{name}} hat die Datei „{{file}}“ ersetzt",
      fileRenamed: "{{name}} hat die Datei „{{before}}“ in „{{file}}“ umbenannt",
      fileMoved: "{{name}} hat die Datei „{{file}}“ verschoben",
      fileMovedToTop: "{{name}} hat die Datei „{{file}}“ ganz nach oben im Projekt verschoben",
      fileMovedTo: "{{name}} hat die Datei „{{file}}“ nach {{place}} verschoben",
      fileDeleted: "{{name}} hat die Datei „{{file}}“ gelöscht",
      commentAdded: "{{name}} hat {{document}} kommentiert",
      commentReplied: "{{name}} hat auf einen Kommentar zu {{document}} geantwortet",
      commentResolved: "{{name}} hat einen Kommentar zu {{document}} erledigt",
      commentReopened: "{{name}} hat einen Kommentar zu {{document}} wieder geöffnet",
    },
    formerMember: "Ein ehemaliges Mitglied",
    nothingChanged: "Seitdem hat niemand sonst etwas geändert.",
    moreChanges_one: "{{count}} weitere zeigen",
    moreChanges_other: "{{count}} weitere zeigen",
    team: "Team",
    teamText: "Alles Offene im Projekt, in jeder Sprache, egal wer es erledigt.",
    status: "Stand des Projekts",
    statusIn: "Stand des Projekts auf {{language}}",
    statusText: "Du kannst hier jedes Dokument lesen und siehst, wie weit es ist.",
    statusFailed: "Wie weit die Dokumente sind, konnte nicht gelesen werden.",
    statusNone: "Noch kein Dokument sagt, wie weit es ist.",
    complete_one: "{{count}} von {{total}} fertig",
    complete_other: "{{count}} von {{total}} fertig",
    documentComplete: "Fertig",
    documentDone: "{{percent}} erledigt",
  },
  home: {
    firstTitle: "Noch kein Projekt",
    firstText: "Lege ein Projekt an oder importiere ein Archiv, das ein anderer Parison-Server exportiert hat.",
  },
};
