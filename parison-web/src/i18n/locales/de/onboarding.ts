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
 * The German texts of the welcome pages.
 *
 * @packageDocumentation
 */

import type { OnboardingCatalog } from "../catalog.ts";

/**
 * The German welcome texts.
 */
export const onboarding: OnboardingCatalog = {
  welcome: {
    back: "Zurück",
    later: "Später",
    continue: "Weiter",
    step: "Schritt {{index}} von {{count}}",
    emptyTitle: "Noch kein Projekt",
    emptyIntro: "Ein Projekt hält alles, woraus dein Spiel besteht. Leg eins an, sobald du so weit bist.",
    createProject: "Projekt anlegen",
    inTitle: "Du bist drin, {{name}}",
    inIntro: "Noch hat dich niemand zu einem Projekt hinzugefügt.",
    whoCan: "Ein Administrator dieses Servers oder der Eigentümer eines Projekts kann dich hinzufügen. Sobald das passiert, öffnet sich das Projekt hier.",
    checkAgain: "Noch einmal prüfen",
    stillNothing: "Gerade nachgesehen, noch nichts. Diese Seite schaut von selbst weiter nach.",
    ownProject: "Eigenes Projekt anlegen",
    signedInAs: "Angemeldet als {{name}}.",
  },
  motion: {
    pauseLabel: "Bewegung anhalten",
    playLabel: "Bewegung abspielen",
  },
  onboarding: {
    confirm: "Stimmt so",
    turnedOn: "{{name}} ist an.",
    turnedOnWith: "{{name}} ist an, zusammen mit {{modules}}.",
    turnedOnCreated: "Angelegt: {{documents}}. Sobald du hier fertig bist, findest du die Links dazu auf der Seite „Module“.",
    start: "Loslegen",
    activitiesTitle: "Was machst du in {{project}}?",
    activitiesIntro: "Wähle alles, was zu dir gehört. Parison öffnet deine Bereiche und stellt deine Arbeit nach vorn; alles andere bleibt einen Klick entfernt. Unter „So arbeite ich hier“ kannst du es jederzeit ändern.",
    newTitle: "Neu hier: {{modules}}",
    newIntro: "Arbeitest du in {{project}} daran? Wähle, was zu dir gehört, oder heb es dir für später auf.",
    prefillCreated: "Wahrscheinlich machst du vorerst alles. Nimm weg, was nicht zu dir gehört.",
    prefillSuggestion: "Vorgeschlagen von der Person, die dich hinzugefügt hat. Ändere es, wenn es nicht passt.",
    prefillTeam: "Dein Team {{team}} hat das vorgeschlagen. Ändere es, wenn es nicht passt.",
    prefillPrevious: "Das machst du in {{project}}. Hier genauso?",
    chooseAll: "Ich mache alles",
    chooseNone: "Auswahl leeren",
    languageTitle: "In welcher Sprache arbeitest du?",
    languageIntro: "Deine Arbeit in dieser Sprache steht vorn. Du kannst jederzeit wechseln.",
    readTitle: "In welcher Sprache liest du {{project}}?",
    sourceLanguage: "Ausgangssprache des Spiels",
    readIntro: "Wo das Projekt steht, siehst du dann zuerst für diese Sprache.",
    moduleTitle: "Ein paar Angaben zu {{module}}",
    moduleIntro: "Damit von Anfang an griffbereit ist, was du brauchst.",
    noDocuments: "Hier gibt es noch nichts zu wählen. Unter „So arbeite ich hier“ kannst du später darauf zurückkommen.",
    pinned: "Für dich griffbereit",
    yes: "Ja",
    no: "Nein",
    pageFailed: "Dieser Teil von {{module}} konnte nicht angezeigt werden. Du kannst weitermachen; nichts geht verloren.",
    previewTitle: "So ist {{project}} für dich eingerichtet",
    previewIntro: "Schau einmal drüber. Jeder Teil lässt sich hier ändern oder später unter „So arbeite ich hier“.",
    previewWork: "Deine Arbeit zuerst",
    previewNothingOpen: "Gerade ist für dich nichts offen.",
    previewNothingYet: "Im Projekt ist noch nichts. Was du anlegst, steht hier zuerst.",
    languageNeeded: "Wähle eine Sprache, um weiterzugehen.",
    previewAreas: "Im Explorer aufgeklappt",
    previewAllAreas: "Alles, solange du nicht gesagt hast, was du machst.",
    previewNoAreas: "Nichts Bestimmtes; jeder Bereich bleibt einen Klick entfernt.",
    previewLanguage: "Deine Sprache",
    previewPinned: "Griffbereit",
    previewPlaces: "Zuerst offen sind die Ordner mit deinen Dokumenten: {{places}}",
    previewPlacesMore_one: "{{count}} weiterer Ordner",
    previewPlacesMore_other: "{{count}} weitere Ordner",
    previewTop: "die oberste Ebene des Projekts",
    previewLater: "Für später aufgehoben: {{items}}. Die Startseite des Projekts fragt noch einmal.",
    laterLanguage: "deine Sprache",
    change: "Ändern",
    changeLabel: "Ändern: {{part}}",
  },
  firstProject: {
    context: "Neues Projekt",
    firstTitle: "Richte dein erstes Projekt ein",
    firstIntro: "Gib ihm einen Namen und sag, woraus das Spiel besteht. Parison schaltet ein, was passt, und richtet es für dich ein.",
    title: "Neues Projekt",
    intro: "Gib ihm einen Namen und sag, woraus das Spiel besteht, oder leg es nur mit seinem Namen an.",
    notNow: "Nicht jetzt",
    cancel: "Abbrechen",
    name: "Projektname",
    nameMissing: "Gib dem Projekt einen Namen.",
    justName: "Nur anlegen",
    import: "Archiv importieren",
    modulesTitle: "Was gehört in {{project}}?",
    modulesIntro: "Wähle alles, was das Spiel hier braucht. Jede Wahl schaltet ihren Bereich ein; Bereiche kannst du später hinzufügen oder entfernen.",
    create: "Projekt anlegen",
    needs: "Braucht {{names}} und bringt es mit.",
    createEmpty: "Noch nichts gewählt: Das Projekt beginnt leer, und Bereiche lassen sich später einschalten.",
    languagesTitle: "In welchen Sprachen erscheint {{project}}?",
    languagesIntro: "Die Sprache, in der das Spiel geschrieben wird, und die, in die es übersetzt wird.",
    source: "Geschrieben auf",
    others: "Erscheint außerdem auf",
    othersChosen: "Sprachen, in denen es außerdem erscheint",
    removeLanguage: "{{language}} entfernen",
    addLanguage: "Sprache hinzufügen",
    languagesHint: "Sprachen lassen sich jederzeit auf der Seite „Sprachen“ des Projekts hinzufügen oder entfernen.",
  },
};
