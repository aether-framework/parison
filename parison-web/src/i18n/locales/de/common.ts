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
 * The German texts for shared texts: the app name, buttons, theme and language names, roles, and time words.
 *
 * @packageDocumentation
 */

import type { CommonCatalog } from "../catalog.ts";

/**
 * The German common texts.
 */
export const common: CommonCatalog = {
  common: {
    breadcrumb: "Pfad",
    activeNow_one: "{{count}} gerade aktiv",
    activeNow_other: "{{count}} gerade aktiv",
    activeNowHint: "Hat in den letzten 15 Minuten etwas geändert",
    activeNowProjectHint: "Hat in den letzten 15 Minuten in diesem Projekt etwas geändert",
    themeLight: "Hell",
    themeDark: "Dunkel",
    themeSystem: "Wie das System",
    appName: "Parison",
    loading: "Wird geladen …",
    retry: "Erneut versuchen",
    cancel: "Abbrechen",
    listSeparator: ", ",
    signOut: "Abmelden",
    language: "Sprache",
    machineTranslated: "Maschinell übersetzt",
    machineTranslatedNote: "Maschinell übersetzt: noch nicht von einem Muttersprachler geprüft. Korrekturen sind willkommen.",
    unreachable: "Der Parison-Server ist nicht erreichbar. Prüfe, ob er läuft, und versuche es dann erneut.",
    notFound: "Diese Seite gibt es nicht.",
    toProjects: "Zurück zu den Projekten",
    tagline: "Die Werkstatt für die Rohdaten deines Spiels",
    showPassword: "Passwort anzeigen",
    hidePassword: "Passwort verbergen",
    signedInAs: "Angemeldet als {{name}}",
    account: "Konto",
    menu: "Menü",
    closeMenu: "Menü schließen",
    mainNavigation: "Hauptnavigation",
  },
  roles: {
    administrator: "Serveradministrator",
    VIEWER: "Betrachter",
    COMMENTER: "Kommentator",
    EDITOR: "Bearbeiter",
    ADMIN: "Admin",
    OWNER: "Eigentümer",
  },
  time: {
    never: "nie",
  },
};
