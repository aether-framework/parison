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
 * The German texts for first-run setup and sign-in screens.
 *
 * @packageDocumentation
 */

import type { AccountCatalog } from "../catalog.ts";

/**
 * The German account texts.
 */
export const account: AccountCatalog = {
  setup: {
    title: "Parison einrichten",
    intro: "Auf diesem Server gibt es noch keine Konten. Lege den ersten Administrator an; alle anderen lädst du danach "
      + "ein.",
    username: "Benutzername",
    displayName: "Anzeigename",
    password: "Passwort",
    submit: "Administrator anlegen",
    note: "Als Nächstes: ein Befehl, der dich zurückbringt, falls du dein Passwort einmal verlierst.",
    displayNameHint: "Das sieht dein Team neben deinen Änderungen.",
    usernameHint: "Damit meldest du dich an. Aus deinem Namen gebildet; ändere ihn, wenn du magst.",
    passwordHint: "Mindestens 12 Zeichen. Ein kurzer Satz, den du dir merkst, eignet sich gut.",
    publicUrlLocal: "Diese Adresse öffnet nur dieser Rechner. Nimm die Adresse, unter der dein Team den Server erreicht, damit Einladungslinks funktionieren.",
    publicUrl: "Adresse dieses Servers",
    publicUrlHint: "Hier öffnet dein Team Parison. Einladungslinks beginnen damit; du kannst sie später ändern.",
    problems: {
      displayName: { missing: "Gib den Namen ein, den dein Team sehen soll." },
      username: {
        missing: "Gib einen Benutzernamen ein.",
        invalid: "Verwende 3 bis 32 Kleinbuchstaben, Ziffern, „.“, „_“ und „-“, beginnend mit einem Buchstaben oder einer Ziffer.",
      },
      password: { missing: "Wähle ein Passwort.", short: "Verwende mindestens 12 Zeichen." },
    },
  },
  recovery: {
    title: "Dein Weg zurück hinein",
    intro: "Falls du dich einmal nicht mehr anmelden kannst, führe diesen Befehl auf dem Rechner aus, auf dem Parison "
      + "läuft. Er gibt einen einmaligen Link aus, mit dem du ein neues Passwort wählst. Parison zeigt ihn nur jetzt.",
    stop: "Mit der eingebauten Datenbank beendest du Parison, bevor du ihn ausführst.",
    copyFailed: "Kopieren ging nicht. Der Befehl ist markiert; drücke Strg+C oder ⌘C.",
    command: "Wiederherstellungsbefehl",
    copy: "Kopieren",
    copied: "Kopiert",
    note: "Bewahre ihn bei deinen anderen Notizen zu diesem Server auf, wo du ihn auch in einem Jahr findest.",
    continue: "Weiter zu Parison",
  },
  login: {
    title: "Bei Parison anmelden",
    intro: "Verwende den Benutzernamen und das Passwort, das du beim Annehmen deiner Einladung gewählt hast.",
    username: "Benutzername",
    password: "Passwort",
    submit: "Anmelden",
    help: "Anmeldung nicht möglich?",
    noAccount: "Noch kein Konto? Man kommt per Einladung dazu: Bitte den Administrator dieses Servers, dich hinzuzufügen.",
    failed: "Benutzername oder Passwort stimmen nicht, oder das Konto ist deaktiviert.",
  },
};
