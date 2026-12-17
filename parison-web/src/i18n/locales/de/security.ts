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
 * The German texts for second factors and passkeys.
 *
 * @packageDocumentation
 */

import type { SecurityCatalog } from "../catalog.ts";

/**
 * The German security texts.
 */
export const security: SecurityCatalog = {
  secondStep: {
    title: "Bestätige, dass du es bist",
    intro: "Anmeldung als {{name}}.",
    ended: "Die Anmeldung hat zu lange gedauert oder zu viele falsche Codes gesehen. Gib dein Passwort noch einmal ein.",
    notYou: "Nicht du?",
    startOver: "Neu beginnen",
    totpLabel: "Code aus deiner Authenticator-App",
    totpHint: "Sechs Ziffern. Die App zeigt alle 30 Sekunden einen neuen.",
    recoveryLabel: "Wiederherstellungscode",
    recoveryHint: "Jeder Code gilt einmal. Du kannst ihn mit oder ohne Bindestrich eingeben.",
    passkeyText: "Nutze den Passkey auf diesem Gerät oder auf deinem Handy.",
    canceled: "Abgebrochen. Versuch es noch einmal oder wähle unten einen anderen Weg.",
    usePasskey: "Passkey verwenden",
    submit: "Anmelden",
    switch: {
      TOTP: "Authenticator-App verwenden",
      PASSKEY: "Passkey verwenden",
      RECOVERY_CODE: "Wiederherstellungscode verwenden",
    },
    lostAll: "Nichts davon zur Hand? Wer diesen Server verwaltet, kann deinen zweiten Faktor entfernen.",
  },
  setUpStep: {
    title: "Zweiten Faktor einrichten",
    intro: "Anmeldung als {{name}}. Dieser Server verlangt neben dem Passwort einen zweiten Faktor; das Einrichten "
      + "dauert eine Minute.",
    choose: "Wähle einen zweiten Faktor",
    nothingPossible: "Dieser Browser kann keinen zweiten Faktor einrichten, den dieser Server annimmt. Versuch es mit "
      + "einem anderen Browser.",
    TOTP: {
      name: "Authenticator-App",
      text: "Ein sechsstelliger Code aus einer App auf deinem Handy.",
    },
    PASSKEY: {
      name: "Passkey",
      text: "Dein Fingerabdruck, dein Gesicht oder die Geräte-PIN, auf diesem Gerät oder deinem Handy.",
    },
    totpSubmit: "Einschalten und anmelden",
    passkeySubmit: "Passkey erstellen und anmelden",
    codesTitle: "Bewahre deine Wiederherstellungscodes auf",
    codesIntro: "Wenn du dein Handy oder deinen Passkey verlierst, meldet dich ein Wiederherstellungscode stattdessen an.",
    codesNote: "Diese Codes siehst du nur jetzt. Neue erstellst du unter Dein Konto.",
    continue: "Weiter zu Parison",
    change: "Ändern",
  },
  factors: {
    deviceLabel: "{{browser}} auf {{system}}",
    passkeyName: "Name des Passkeys",
    passkeyNamePlaceholder: "Zum Beispiel Arbeitslaptop",
    passkeyNameHint: "Damit du deine Passkeys später auseinanderhältst.",
    canceled: "Abgebrochen. Nichts wurde geändert.",
    nothingSaved: "Abgebrochen. Nichts wurde gespeichert.",
    scanStep: "1. Scanne diesen Code mit deiner Authenticator-App",
    typeStep: "1. Trag diesen Schlüssel in deine Authenticator-App ein",
    keyOnlyLabel: "Schlüssel",
    qrLabel: "QR-Code für deine Authenticator-App",
    keyLabel: "Oder tippe diesen Schlüssel ein",
    keyCopy: "Kopieren",
    keyCopied: "Kopiert",
    openInApp: "Auf diesem Handy? In der Authenticator-App öffnen",
    codeStep: "2. Gib den Code ein, den die App zeigt",
    code: "Sechsstelliger Code",
    codesFileHeading: "Parison-Wiederherstellungscodes",
    codesIntro_one: "Der Code gilt einmal. Bewahre ihn bei deinen Passwörtern auf, nicht auf dem Handy, mit dem du dich "
      + "anmeldest.",
    codesIntro_other: "Jeder der {{count}} Codes gilt einmal. Bewahre sie bei deinen Passwörtern auf, nicht auf dem "
      + "Handy, mit dem du dich anmeldest.",
    codesLabel: "Wiederherstellungscodes",
    codesCopy: "Alle kopieren",
    codesCopied: "Kopiert",
    codesSave: "Als Textdatei speichern",
    codesSaved: "Gespeichert",
  },
  confirmIdentity: {
    title: "Bestätige, dass du es bist",
    description: "Das ist eine heikle Änderung, deshalb prüft Parison noch einmal, ob du es wirklich bist.",
    wrong: "Das hat nicht gepasst. Versuch es noch einmal.",
    usePasskey: "Passkey verwenden",
    confirm: "Bestätigen",
    password: "Dein Passwort",
    passkeyText: "Nutze den Passkey auf diesem Gerät oder auf deinem Handy.",
    switch: {
      passkey: "Passkey verwenden",
      password: "Passwort verwenden",
      code: "Code aus der Authenticator-App verwenden",
    },
  },
  accountSecurity: {
    title: "Anmeldung und Sicherheit",
    hint: "Ein zweiter Faktor schützt dein Konto, auch wenn jemand dein Passwort erfährt.",
    standing: {
      due: "Dieser Server bittet dich, bis {{time}} einen zweiten Faktor einzurichten. Danach verlangt ihn die Anmeldung.",
      required: "Dein Konto hat einen zweiten Faktor, wie dieser Server es verlangt.",
      protected: "Dein Konto hat einen zweiten Faktor. Ein Passwort allein meldet niemanden an.",
      passwordOnly: "Nur dein Passwort schützt dein Konto.",
    },
    totp: "Authenticator-App",
    totpOn: "Eingeschaltet",
    totpSince: "Eingeschaltet seit {{time}}",
    totpOff: "Ein sechsstelliger Code aus einer App auf deinem Handy, abgefragt nach dem Passwort.",
    totpSetUp: "Einrichten",
    totpTurnOn: "Einschalten",
    totpTurnedOn: "Deine Authenticator-App ist eingeschaltet",
    totpRemoveTitle: "Authenticator-App ausschalten?",
    totpRemoveText: "Die Anmeldung fragt nicht mehr nach einem Code aus der App.",
    totpRemoveConfirm: "Ausschalten",
    totpRemoved: "Die Authenticator-App ist ausgeschaltet",
    passkeys: "Passkeys",
    passkeysNone: "Melde dich mit Fingerabdruck, Gesicht oder Geräte-PIN an, statt ein Passwort zu tippen.",
    passkeyAdd: "Passkey hinzufügen",
    passkeysUnavailable: "Passkeys brauchen die Adresse dieses Servers. Der Administrator trägt sie unter "
      + "Servereinstellungen ein.",
    passkeysUnsupported: "Dieser Browser kann keine Passkeys erstellen.",
    passkeyCreate: "Passkey erstellen",
    passkeyAdded: "{{name}} ist hinzugefügt",
    passkeyRemoveTitle: "{{name}} entfernen?",
    passkeyRemoveText: "Du kannst dich nicht mehr mit {{name}} anmelden.",
    passkeyRemoveConfirm: "Passkey entfernen",
    passkeyRemoved: "{{name}} ist entfernt",
    passkeyRemovedUnnamed: "Der Passkey ist entfernt",
    passkeyLine: "Hinzugefügt {{added}} · zuletzt verwendet {{used}}",
    passkeyUsed: "Zuletzt verwendet {{used}}",
    neverUsed: "nie",
    rename: "Umbenennen",
    renameNamed: "{{name}} umbenennen",
    remove: "Entfernen",
    removeNamed: "{{name}} entfernen",
    codes: "Wiederherstellungscodes",
    codesNone: "Noch keine. Erstelle sie, damit du dich auch ohne Handy oder Passkey anmelden kannst.",
    codesLater: "Die Codes kommen mit deinem ersten zweiten Faktor.",
    codesFew_one: "Nur noch {{count}} von {{total}}. Erstelle neue, bevor sie ausgehen.",
    codesFew_other: "Nur noch {{count}} von {{total}}. Erstelle neue, bevor sie ausgehen.",
    codesLeft_one: "{{count}} von {{total}} übrig, erstellt {{made}}",
    codesLeft_other: "{{count}} von {{total}} übrig, erstellt {{made}}",
    codesMake: "Codes erstellen",
    codesNew: "Neue Codes erstellen",
    codesNewTitle: "Neue Wiederherstellungscodes erstellen?",
    codesNewText: "Deine bisherigen Wiederherstellungscodes gelten sofort nicht mehr.",
    codesNewConfirm: "Neue Codes erstellen",
    codesKept: "Ich habe sie aufbewahrt",
  },
  secondFactorNotice: {
    text: "Dieser Server bittet dich, bis {{time}} einen zweiten Faktor einzurichten.",
    setUp: "Jetzt einrichten",
  },
  secondFactorRemoval: {
    action: "Zweiten Faktor entfernen…",
    title: "Zweiten Faktor von {{name}} entfernen?",
    text: "Für jemanden, der Handy oder Passkeys verloren und keinen Wiederherstellungscode mehr hat. Vergewissere "
      + "dich, dass wirklich {{name}} fragt.",
    consequence: "Authenticator-App, Wiederherstellungscodes und Passkeys werden entfernt. Die Anmeldung geht dann mit dem Passwort, und ein neuer zweiter Faktor lässt sich einrichten.",
    consequenceNoPassword: "Authenticator-App, Wiederherstellungscodes und Passkeys werden entfernt. Ohne Passwort braucht es dann einen Link zum Zurücksetzen; er wird als Nächstes erstellt.",
    confirm: "Zweiten Faktor entfernen",
    done: "Der zweite Faktor von {{name}} ist entfernt",
    confirmAndLink: "Entfernen und Link erstellen",
  },
  secondFactorPolicy: {
    title: "Zweiter Faktor",
    hint: "Ob Benutzer neben dem Passwort eine Authenticator-App oder einen Passkey verwenden müssen.",
    who: "Verlangt von",
    options: {
      NOBODY: "Niemandem",
      ADMINISTRATORS: "Administratoren",
      EVERYONE: "Allen",
    },
    descriptions: {
      NOBODY: "Alle können einen für ihr eigenes Konto einschalten.",
      ADMINISTRATORS: "Wer diesen Server verwaltet, muss einen einrichten.",
      EVERYONE: "Jeder Benutzer muss einen einrichten.",
    },
    grace: "Zeit zum Einrichten, in Stunden",
    graceHint_one: "Nach {{count}} Stunde verlangt die Anmeldung das Einrichten.",
    graceHint_other: "Nach {{count}} Stunden verlangt die Anmeldung das Einrichten.",
    graceInvalid: "Gib 0 bis 720 Stunden ein.",
    graceBlocked: "Korrigiere zuerst die Zeit zum Einrichten.",
    providers: "Wer sich über einen Anbieter anmeldet, etwa das Single Sign-on deiner Firma, nutzt stattdessen dessen "
      + "zweiten Faktor.",
    save: "Regel speichern",
    saved: "Die Regel für den zweiten Faktor ist gespeichert",
    graceNow: "Ab der nächsten Anmeldung.",
    affects_one: "Das betrifft {{count}} Benutzer ohne zweiten Faktor: {{names}}.",
    affects_other: "Das betrifft {{count}} Benutzer ohne zweiten Faktor: {{names}}.",
    affectsMore_one: "{{count}} weitere",
    affectsMore_other: "{{count}} weitere",
    you: "dich",
    affectsNobody: "Alle, die es betrifft, haben schon einen zweiten Faktor.",
    youOnly: "Das betrifft nur dich: Du hast noch keinen zweiten Faktor.",
    youToo: "Du hast auch noch keinen.",
    setUpYours: "Richte deinen unter Dein Konto ein",
    affectsNow: "Bei der nächsten Anmeldung müssen sie ihn einrichten.",
    affectsGrace_one: "Ab der nächsten Anmeldung haben sie {{count}} Stunde Zeit.",
    affectsGrace_other: "Ab der nächsten Anmeldung haben sie {{count}} Stunden Zeit.",
  },
  passkeySignIn: {
    button: "Mit Passkey anmelden",
    canceled: "Abgebrochen. Melde dich mit deinem Passwort an oder versuch den Passkey noch einmal.",
    failed: "Dieser Passkey gehört zu keinem Konto auf diesem Server.",
  },
  joinPasskey: {
    text: "Dein Browser erstellt einen Passkey und bewahrt ihn auf diesem Gerät oder deinem Handy auf. Du meldest dich "
      + "mit Fingerabdruck, Gesicht oder Geräte-PIN an.",
    submit: "Passkey erstellen und beitreten",
    introOne: "Du kommst als {{displayName}} dazu, mit dem Benutzernamen {{username}}. Erstelle einen Passkey, um "
      + "beizutreten.",
  },
};
