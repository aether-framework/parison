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
 * The German texts for signing in through providers.
 *
 * @packageDocumentation
 */

import type { ProvidersCatalog } from "../catalog.ts";

/**
 * The German texts of signing in through providers.
 */
export const providers: ProvidersCatalog = {
  providerSignIn: {
    intro: "Melde dich mit einem Konto an, das du schon hast, oder mit Benutzername und Passwort.",
    button: "Mit {{name}} anmelden",
    orPassword: "oder mit deinem Passwort",
    leaving: "{{name}} wird geöffnet …",
    theProvider: "der Anbieter",
    matched: "{{name}} sagt, deine bestätigte E-Mail-Adresse ist {{email}}, und ein Konto hier hat sie schon. Melde "
      + "dich mit dem Passwort dieses Kontos an; danach bringt dich Parison zu Dein Konto, um {{name}} zu verbinden.",
    list: "Über einen Anbieter anmelden",
  },
  providerProblems: {
    unknown: "{{name}} kennt dich, aber mit keinem Konto auf diesem Server verbunden. Bitte den "
      + "Administrator dieses Servers um eine Einladung und nimm sie mit {{name}} an.",
    "link-existing": "Deine E-Mail-Adresse gehört hier schon zu einem Konto. Melde dich mit dessen Passwort an; "
      + "danach bringt dich Parison zu Dein Konto, um {{name}} zu verbinden.",
    "not-allowed": "{{name}} hat dich angemeldet, aber dieser Server lässt nur Benutzer herein, die seine Bedingungen "
      + "erfüllen. Wende dich an den Administrator dieses Servers.",
    disabled: "Dein Konto auf diesem Server ist deaktiviert. Wende dich an den Administrator dieses Servers.",
    removed: "Dein Konto wurde von diesem Server entfernt. Wende dich an den Administrator, falls das ein Irrtum ist.",
    taken: "Dieses {{name}}-Konto ist hier mit dem Konto eines anderen Benutzers verbunden. Melde dich zuerst bei "
      + "{{name}} ab und nimm ein anderes {{name}}-Konto, oder wende dich an den Administrator dieses Servers.",
    already: "Du hast schon ein anderes {{name}}-Konto verbunden. Trenne es zuerst, um dieses zu verbinden.",
    mismatch: "Das war nicht das {{name}}-Konto, das du verbunden hast. Melde dich dort mit dem verbundenen Konto an.",
    failed: "Die Antwort von {{name}} ließ sich nicht prüfen, deshalb wurde niemand angemeldet. Versuch es noch "
      + "einmal; passiert es wieder, sag dem Administrator dieses Servers Bescheid.",
    canceled: "Die Anmeldung bei {{name}} wurde abgebrochen. Nichts hat sich geändert.",
    expired: "Das hat zu lange gedauert oder wurde in einem anderen Browser beendet. Fang noch einmal an.",
    "provider-off": "{{name}} ist auf diesem Server gerade abgeschaltet. Melde dich anders an oder frag den "
      + "Administrator.",
    link: "Diese Einladung funktioniert nicht mehr. Bitte die Person, die dich eingeladen hat, um einen neuen Link.",
    "second-factor": "{{name}} hat dich ohne zweiten Faktor angemeldet, und dieser Server nimmt Anmeldungen mit "
      + "{{name}} nur mit einem an. Melde dich bei {{name}} mit deinem zweiten Faktor an, oder frag den "
      + "Administrator dieses Servers.",
    "not-fresh": "{{name}} hat dich gerade nicht erneut anmelden lassen, darum bestätigt es nicht, dass du es bist. "
      + "Versuch es noch einmal und melde dich bei {{name}} an, wenn es fragt.",
    "no-address": "Die Anmeldung mit {{name}} ist noch nicht bereit: Erst muss ein Administrator die "
      + "öffentliche Adresse dieses Servers in den Servereinstellungen setzen.",
  },
  providerJoin: {
    introOne: "Du trittst als {{displayName}} bei, mit dem Benutzernamen {{username}}. Melde dich mit {{name}} an, um "
      + "den Beitritt abzuschließen.",
    text: "{{name}} öffnet sich und bittet dich, dich dort anzumelden. Danach kommst du zurück, bei Parison angemeldet.",
    submit: "Weiter mit {{name}}",
  },
  identities: {
    title: "Konten, mit denen du dich anmeldest",
    hint: "Verbinde ein Konto, das du schon hast, etwa das deines Studios, und melde dich damit an.",
    connectedAs: "Verbunden als {{name}}",
    connected: "Verbunden",
    line: "Verbunden {{linked}}, zuletzt benutzt {{used}}",
    lineNeverUsed: "Verbunden {{linked}}, noch nicht zum Anmelden benutzt",
    off: "Auf diesem Server gerade abgeschaltet, meldet also niemanden an.",
    connect: "{{name}} verbinden",
    disconnect: "Trennen",
    disconnectNamed: "{{name}} trennen",
    onlyWay: "So meldest du dich an, deshalb bleibt es verbunden. Füge zuerst einen Passkey hinzu, um es zu trennen.",
    disconnectTitle: "{{name}} trennen?",
    disconnectText: "Du kannst dich nicht mehr mit {{name}} anmelden. Du kannst es jederzeit wieder verbinden.",
    disconnectConfirm: "Trennen",
    disconnected: "{{name}} ist getrennt.",
    justConnected: "{{name}} ist verbunden. Ab jetzt kannst du dich damit anmelden.",
    justConfirmed: "Du hast mit {{name}} bestätigt, dass du es bist. Starte die Änderung jetzt noch einmal; für ein "
      + "paar Minuten braucht sie keine weitere Bestätigung.",
    connectNow: "Verbinde jetzt {{name}}, damit du dich ab jetzt damit anmelden kannst.",
    noPassword: "Du hast auf diesem Server kein Passwort: Du meldest dich über {{names}} an.",
    noPasswordPasskeys: "Du hast auf diesem Server kein Passwort: Du meldest dich mit einem Passkey an.",
  },
  confirmProvider: {
    text: "{{name}} öffnet sich und bittet dich, dich anzumelden. Du kommst auf diese Seite zurück; starte dann die "
      + "Änderung noch einmal.",
    textResume: "{{name}} öffnet sich und bittet dich, dich anzumelden. Du kommst auf diese Seite zurück, und Parison "
      + "führt die Änderung weiter.",
    done: "Du hast mit {{name}} bestätigt, dass du es bist. Starte die Änderung jetzt noch einmal; für ein paar "
      + "Minuten braucht sie keine weitere Bestätigung.",
    button: "Weiter mit {{name}}",
    switch: "Stattdessen mit {{name}} bestätigen",
  },
  providerStanding: {
    providersOnly: "Du meldest dich über {{names}} an. Dein Konto schützt die eigene Anmeldung des Anbieters.",
    passwordAndProviders: "Dein Passwort schützt die Anmeldung hier; die Anmeldung über {{names}} schützt der "
      + "Anbieter mit seiner eigenen Anmeldung.",
  },
  serverSignIn: {
    place: "Anmeldung",
    purpose: "Wie Benutzer hereinkommen, und wer darf.",
    add: "Anmeldeweg hinzufügen",
    methods: "Wege zur Anmeldung",
    methodsHint: "Jeder Weg, auf dem sich jemand an diesem Server anmelden kann. Ein abgeschalteter Weg zeigt keine "
      + "Schaltfläche.",
    password: "Passwort",
    passwordEveryone: "Alle, die eines haben.",
    passwordRestricted: "Nur Benutzer, die keinen Anbieter verbunden haben, und Administratoren.",
    passwordRule: "Wer einen Anbieter verbunden hat, muss sich damit anmelden",
    passwordRuleHint: "Das Passwort dieser Benutzer funktioniert auf der Anmeldeseite nicht mehr. Administratoren behalten ihres immer, "
      + "damit niemand ausgesperrt ist, wenn ein Anbieter ausfällt.",
    passwordRuleSaved: "Gespeichert, wer sich mit Passwort anmelden darf.",
    passwordRuleConfirmTitle: "Anmeldung über den Anbieter verlangen?",
    passwordRuleConfirmText: "Wer einen Anbieter verbunden hat, meldet sich ab jetzt nur noch damit an; das Passwort funktioniert auf der Anmeldeseite nicht mehr. Administratoren behalten ihres.",
    passwordRuleConfirm: "Anbieter verlangen",
    passwordRuleAffects_one: "Das betrifft {{count}} Benutzer: {{names}}.",
    passwordRuleAffects_other: "Das betrifft {{count}} Benutzer: {{names}}.",
    passwordRuleAffectsNobody: "Niemand verliert gerade eine Anmeldemöglichkeit.",
    on: "An",
    off: "Abgeschaltet",
    people_one: "{{count}} Benutzer verbunden",
    people_other: "{{count}} Benutzer verbunden",
    nobody: "Noch niemand verbunden",
    none: "Noch kein Anbieter",
    noneHint: "Benutzer melden sich mit Passwort oder Passkey an. Füge einen Anbieter hinzu, etwa das Keycloak deines "
      + "Studios, Microsoft Entra ID oder Discord, dann melden sie sich mit dem Konto an, das sie schon haben.",
    typeNames: {
      OIDC: "OpenID Connect",
      ENTRA: "Microsoft Entra ID",
      DISCORD: "Discord",
    },
    typeTexts: {
      OIDC: "Keycloak, Authentik, Google und andere Anbieter, die OpenID Connect sprechen.",
      ENTRA: "Die Arbeits- und Schulkonten einer Microsoft-365-Organisation.",
      DISCORD: "Die Mitglieder des Discord-Servers deiner Community.",
    },
    notFound: "Diesen Anmeldeweg gibt es nicht. Vielleicht wurde er entfernt.",
    passkeys: "Passkeys",
    passkeysEveryone: "Alle legen ihre eigenen unter Dein Konto an und melden sich mit Fingerabdruck, Gesicht oder "
      + "Geräte-PIN an.",
    passkeysRestricted: "Nur Benutzer, die keinen Anbieter verbunden haben, und Administratoren. Alle legen ihre "
      + "eigenen unter Dein Konto an.",
    passkeysNeedAddress: "Ein Passkey gehört zur Adresse des Servers, darum brauchen Passkeys zuerst die öffentliche "
      + "Adresse.",
    passkeysSetAddress: "Öffentliche Adresse festlegen",
  },
  newProvider: {
    unsavedName: "der neuen Anmeldemethode",
    title: "Anmeldeweg hinzufügen",
    purpose: "Verbinde einen Anbieter, bei dem deine Benutzer schon ein Konto haben. Er startet abgeschaltet.",
    typeStep: "Womit melden sich deine Benutzer an?",
    nameStep: "Die Schaltfläche benennen",
    label: "Text der Schaltfläche",
    labelHint: "Man sieht „Mit … anmelden“ und diesen Text.",
    labelPlaceholder: {
      OIDC: "Studio-Keycloak",
      ENTRA: "Microsoft",
      DISCORD: "Discord",
    },
    key: "Adressname",
    keyHint: "Teil der Adressen unten. Er lässt sich später nicht ändern.",
    keyInvalid: "1 bis 64 Kleinbuchstaben, Ziffern, Punkte, Bindestriche oder Unterstriche.",
    addressesStep: "Diese Adressen in {{target}} eintragen",
    addressesHint: "Lege dort einen Client an (auch Anwendung oder App-Registrierung genannt) und gib ihm diese Adressen.",
    connectStep: "Eintragen, was du dort bekommen hast",
    targets: {
      OIDC: "deinen Anbieter",
      ENTRA: "Microsoft Entra ID",
      DISCORD: "das Discord Developer Portal",
    },
    save: "Speichern (bleibt aus)",
    incomplete: "Zum Speichern fehlen noch Angaben aus Schritt 4: die Client-ID und, bei OpenID Connect, der Aussteller.",
    created: "{{name}} ist gespeichert, abgeschaltet. Teste es als Nächstes.",
    keyLine: "Seine Adressen verwenden",
    keyChange: "Ändern",
  },
  addresses: {
    redirect: "Weiterleitungsadresse",
    redirectHint: {
      OIDC: "Auch gültige Redirect-URI oder Callback-URL genannt.",
      ENTRA: "Unter Authentifizierung, eine Web-Plattform mit dieser Umleitungs-URI.",
      DISCORD: "Unter OAuth2, Redirects.",
    },
    backChannel: "Adresse für Back-Channel-Abmeldung",
    backChannelHint: "Damit kann der Anbieter die Parison-Sitzungen eines Benutzers beenden, wenn er sich dort abmeldet "
      + "oder entfernt wird.",
    signOutReturn: "Adresse nach dem Abmelden",
    signOutReturnHint: "Auch Post-Logout-Redirect-URI genannt.",
    copy: "Kopieren",
    copied: "Kopiert",
    noPublicUrl: "Die Adressen beginnen mit der öffentlichen Adresse des Servers, und die ist nicht gesetzt. Setze sie "
      + "zuerst in den Servereinstellungen.",
    toSettings: "Servereinstellungen öffnen",
  },
  connection: {
    title: "Verbindung",
    hint: "Was Parison braucht, um mit dem Anbieter zu sprechen. Nur du siehst diese Werte.",
    issuer: "Issuer",
    issuerHint: "Die Adresse des Realms oder der Anwendung, etwa https://id.example.com/realms/studio. Den Rest liest "
      + "Parison von dort.",
    authority: "Anmeldeadresse",
    authorityHint: "Leer lassen für die von Microsoft, login.microsoftonline.com.",
    base: "Discord-Adresse",
    baseHint: "Leer lassen für discord.com.",
    otherAddress: "Andere Adresse verwenden",
    tenant: "Mandant",
    tenantHint: "Eine Mandanten-ID oder -Domain für eine Organisation; „organizations“ oder „common“, um Benutzer "
      + "mehrerer hereinzulassen.",
    allowedTenants: "Erlaubte Mandanten-IDs",
    allowedTenantsHint: "Eine pro Zeile. Mit „organizations“ oder „common“ kommen nur Benutzer dieser Mandanten herein.",
    clientId: "Client-ID",
    clientIdHint: "Auch Anwendungs-ID genannt.",
    secret: "Client-Geheimnis",
    secretHint: {
      OIDC: "Leer lassen für einen öffentlichen Client.",
      ENTRA: "Unter Zertifikate & Geheimnisse. Kopiere den Wert, nicht die ID.",
      DISCORD: "Unter OAuth2, Client Secret.",
    },
    secretStored: "Ein Geheimnis ist gespeichert. Gib ein neues ein, um es zu ersetzen.",
    save: "Verbindung speichern",
    saved: "Verbindung gespeichert.",
    blockedClientId: "Gib zuerst die Client-ID ein.",
    blockedIssuer: "Gib zuerst den Issuer ein.",
    blockedTenants: "Liste zuerst die erlaubten Tenant-IDs auf.",
  },
  providerDetail: {
    movedOn: "an",
    movedOff: "aus",
    movedNone: "leer",
    moved: "Jemand anderes hat das inzwischen gespeichert: {{value}}. Wenn du jetzt speicherst, ersetzt du es durch deine Eingabe.",
    movedSecret: "Jemand anderes hat diese Verbindung inzwischen geändert, auch das Client-Geheimnis könnte geändert worden sein. Wenn du jetzt speicherst, ersetzt du es durch deins.",
    gone: "Jemand hat diesen Anmeldeweg entfernt, deshalb lässt sich das nicht speichern. Deine Eingaben bleiben hier stehen, bis du die Seite verlässt.",
    purpose: "{{type}}. Wie man sich damit anmeldet, und wer darf.",
    turnOn: "Einschalten",
    turnOff: "Abschalten",
    turnedOn: "{{name}} ist an: Die Schaltfläche steht auf der Anmeldeseite.",
    turnedOff: "{{name}} ist abgeschaltet. Niemand kann sich damit anmelden, bis es wieder an ist.",
    stateOn: "An: Man sieht „Mit {{name}} anmelden“.",
    stateOff: "Abgeschaltet: Niemand sieht die Schaltfläche.",
    steps: "Bevor du es einschaltest",
    stepTest: "Mit deinem eigenen Konto testen",
    stepGroups: "Gruppen Teams zuordnen, wenn du magst",
    remove: "Diesen Anmeldeweg entfernen",
    removeTitle: "{{name}} entfernen?",
    removeText_one: "{{count}} Benutzer verliert diesen Weg zur Anmeldung, und die Gruppenzuordnungen werden entfernt. "
      + "Das lässt sich nicht rückgängig machen.",
    removeText_other: "{{count}} Benutzer verlieren diesen Weg zur Anmeldung, und die Gruppenzuordnungen werden "
      + "entfernt. Das lässt sich nicht rückgängig machen.",
    removeConfirm: "Entfernen",
    removed: "{{name}} ist entfernt.",
    removeHint: "Um ihn vorerst zu stoppen, schalte ihn stattdessen ab.",
    stepTested: "Mit deinem eigenen Konto getestet",
    stepWhoExisting: "Wer es benutzen darf: Benutzer, die hier schon ein Konto haben",
    stepWhoNew: "Wer es benutzen darf: auch Personen ohne Konto, wenn sie die Bedingungen erfüllen",
    turnOnTitle: "{{name}} einschalten?",
    turnOnExisting: "Alle sehen „Mit {{name}} anmelden“. Wer hier schon ein Konto hat, kann es benutzen; alle anderen werden abgewiesen.",
    turnOnNew: "Alle sehen „Mit {{name}} anmelden“. Wer kein Konto hat, bekommt eines, wenn sie die Bedingungen erfüllen.",
    turnOnTested: "Der letzte Test ist durchgegangen.",
    turnOnUntested: "Noch niemand hat es getestet.",
  },
  providerTest: {
    title: "Test-Anmeldung",
    hint: "Melde dich mit deinem eigenen Konto bei {{name}} an und sieh, was es Parison mitteilt. Niemand wird "
      + "angemeldet oder verbunden.",
    start: "Anmeldung testen",
    again: "Noch einmal testen",
    waiting: "Melde dich im geöffneten Fenster bei {{name}} an. Diese Seite zeigt das Ergebnis, wenn du zurückkommst.",
    popupNote: "Öffnet sich kein Fenster, hat der Browser es blockiert; der Test läuft dann in diesem Tab.",
    opening: "{{name}} wird für einen Test geöffnet …",
    closing: "Das Ergebnis steht im anderen Fenster. Dieses kannst du schließen.",
    received: "Was {{name}} gesagt hat",
    by: "{{name}} hat {{time}} getestet",
    name: "Name",
    email: "E-Mail",
    verified: "Bestätigt",
    notVerified: "Nicht bestätigt",
    notVerifiedHint: "Parison ordnet eine unbestätigte Adresse nie einem Konto zu.",
    noEmail: "Keine Adresse",
    username: "Benutzername dort",
    groups: "Gruppen",
    roles: "Rollen",
    noGroups: "Keine Gruppen. Falls du welche erwartet hast, prüfe unten den Gruppen-Claim und den Mapper des Anbieters.",
    tenant: "Mandant",
    member: "Im geforderten Discord-Server",
    notMember: "Nicht im geforderten Discord-Server",
    outcome: {
      "signs-in": "Eine echte Anmeldung würde {{account}} anmelden.",
      "creates-account": "Eine echte Anmeldung würde für diesen Benutzer ein neues Konto anlegen.",
      "link-existing": "Es gibt ein Konto mit dieser bestätigten Adresse ({{account}}). Dieser Benutzer würde sich zuerst "
        + "mit ihrem Passwort anmelden und dann {{name}} verbinden.",
      unknown: "Eine echte Anmeldung ließe niemanden herein: Kein Konto ist verbunden, und wer kein Konto hat, kommt "
        + "nicht herein.",
      "not-allowed": "Eine echte Anmeldung würde abgelehnt: {{unmet}}.",
      disabled: "Eine echte Anmeldung würde abgelehnt: Das Konto {{account}} ist abgeschaltet.",
      removed: "Eine echte Anmeldung würde abgelehnt: Das Konto {{account}} wurde entfernt.",
    },
    unmet: {
      domain: "Die Adresse liegt in keiner erlaubten E-Mail-Domain",
      group: "Der Benutzer ist nicht in der geforderten Gruppe",
      server: "Der Benutzer ist nicht im geforderten Discord-Server",
      role: "Dem Benutzer fehlt die geforderte Discord-Rolle",
    },
    refused: "Der Test ging nicht durch",
    details: "Details",
    issuer: "Issuer",
    subject: "Subject",
    claims: "Alles, was gesendet wurde",
    serverSaid: "Der Server sagte: {{message}}",
    notConfirmed: "Der Test hat nicht begonnen: Du hast nicht bestätigt, dass du es bist. Schließ dieses Fenster und versuch es noch einmal.",
  },
  who: {
    title: "Wer es benutzen darf",
    hint: "Bedingungen gelten für alle, die sich mit {{name}} anmelden.",
    choice: "Wer sich mit {{name}} anmelden darf",
    existing: "Benutzer, die hier schon ein Konto haben",
    existingText: "Auch Benutzer, die du einlädst. Alle anderen werden abgewiesen. Die sichere Wahl.",
    newAccounts: "Auch Personen ohne Konto",
    newAccountsText: "Wer noch kein Konto hat, bekommt bei der ersten Anmeldung eins, noch ohne Projekt. Braucht mindestens eine "
      + "Bedingung unten.",
    domains: "E-Mail-Domains",
    domainsHint: "Eine pro Zeile, etwa studio.example. Nur bestätigte Adressen zählen. Leer lässt jede Adresse herein.",
    domainsEntra: "Entra ID bestätigt keine Adressen und lässt sich deshalb nicht nach E-Mail-Domain begrenzen; seine "
      + "erlaubten Mandanten sind die Bedingung.",
    group: "Geforderte Gruppe",
    groupHint: "Nur Benutzer in dieser Gruppe kommen herein. Leer für keine Gruppe.",
    guild: "Discord-Server-ID",
    guildHint: "Nur Mitglieder dieses Servers kommen herein. Rechtsklick auf den Server in Discord mit aktiviertem "
      + "Entwicklermodus, dann Server-ID kopieren.",
    role: "ID der geforderten Rolle",
    roleHint: "Nur Mitglieder mit dieser Rolle kommen herein. Braucht die Server-ID.",
    needsCondition: "Bevor sich Personen ohne Konto anmelden dürfen, lege fest, wer: eine E-Mail-Domain, eine Gruppe "
      + "oder einen Discord-Server.",
    save: "Speichern, wer es benutzen darf",
    saved: "Gespeichert, wer {{name}} benutzen darf.",
    blocked: "Lege oben zuerst eine Bedingung fest.",
  },
  groups: {
    title: "Gruppen und Teams",
    hint: "Bei der Anmeldung bringen die Gruppen eines Benutzers ihn in Teams. Wen du von Hand zu einem Team hinzufügst, "
      + "der bleibt.",
    claim: "Gruppen-Claim",
    claimHint: "Der Claim des Tokens, der die Gruppen auflistet. Leer für „{{default}}“.",
    removeOnLoss: "Benutzer aus einem Team entfernen, wenn sie seine Gruppe verlassen",
    removeOnLossHint: "Wird bei jeder Anmeldung geprüft.",
    mappings: "Teams, die sich aus Gruppen füllen",
    noMappings: "Noch füllt keine Gruppe ein Team.",
    mappingIn: "{{team}} in {{organization}}",
    unmap: "Entfernen",
    unmapNamed: "{{team}} nicht mehr aus {{group}} füllen",
    newGroup: "Gruppe",
    newTeam: "Team",
    chooseTeam: "Team wählen",
    map: "Hinzufügen",
    mapped: "Benutzer in {{group}} kommen bei ihrer nächsten Anmeldung in {{team}}.",
    noTeams: "Es gibt noch kein Team, das dir gehört. Lege eines unter Organisationen an.",
    notOwner: "Teams von Organisationen, die dir nicht gehören, stehen hier nicht; deren Eigentümer ordnen sie zu.",
    admin: "Eine Gruppe diesen Server verwalten lassen",
    adminHint: "Alle, die {{name}} in diese Gruppe steckt, werden bei ihrer nächsten Anmeldung hier Administrator.",
    adminWarning: "Alle, die {{name}} in diese Gruppe steckt, kontrollieren diesen Server: Benutzer, Einstellungen, "
      + "Anmeldung und jedes Projekt. Wähle eine Gruppe, in der nur wenige vertrauenswürdige Mitglieder sind.",
    adminGroup: "Administratorgruppe",
    save: "Gruppen speichern",
    saved: "Gruppen von {{name}} gespeichert.",
    seen: "Im Test gesehen:",
    adminGroupNeeded: "Nenne die Gruppe oder wähle eine, die der Test gezeigt hat.",
    adminConfirmTitle: "Alle in „{{group}}“ zu Administratoren machen?",
    adminConfirm: "Zu Administratoren machen",
    blocked: "Nenne zuerst die Administratorgruppe.",
    mapBlocked: "Gib eine Gruppe ein und wähle ein Team, um die Zuordnung hinzuzufügen.",
  },
  button: {
    title: "Schaltfläche",
    hint: "Wie die Schaltfläche auf der Anmeldeseite aussieht.",
    icon: "Symbol",
    iconNames: {
      key: "Schlüssel",
      building: "Gebäude",
      gamepad: "Gamepad",
      shield: "Schild",
      users: "Benutzer",
      globe: "Globus",
    },
    preview: "Vorschau",
    save: "Schaltfläche speichern",
    saved: "Schaltfläche gespeichert.",
    blocked: "Gib zuerst den Text der Schaltfläche ein.",
  },
  providerFactor: {
    title: "Zweiter Faktor",
    hint: "Wer nach dem zweiten Faktor fragt, wenn sich jemand mit {{name}} anmeldet.",
    checks: "{{name}} prüft selbst einen zweiten Faktor",
    checksOn: "Parison fragt nach keinem eigenen zweiten Faktor und lehnt eine Anmeldung ab, deren Antwort von "
      + "{{name}} keinen zeigt. Schalte das nur ein, wenn {{name}} alle nach einem Code, einem Schlüssel oder einer App "
      + "fragt.",
    checksOff: "Nach {{name}} fragt Parison nach dem eigenen zweiten Faktor des Benutzers, wenn er einen hat oder dieser "
      + "Server einen verlangt. Schalte das ein, wenn {{name}} schon nach einem Code, einem Schlüssel oder einer App "
      + "fragt.",
    values: "Werte, die ihn zeigen",
    valuesHint: "Ein amr- oder acr-Wert pro Zeile, so wie {{name}} ihn schickt. Leer nimmt die üblichen: {{defaults}}.",
    discord: "Discord sagt nie, ob es einen zweiten Faktor geprüft hat. Darum fragt Parison nach einer Anmeldung mit "
      + "Discord nach dem eigenen zweiten Faktor des Benutzers, wenn er einen hat oder dieser Server einen verlangt.",
    save: "Zweiten Faktor speichern",
    saved: "Gespeichert, wer bei {{name}} den zweiten Faktor prüft.",
  },
  signOut: {
    title: "Abmelden",
    hint: "Was das Abmelden hier bei {{name}} bewirkt, und was das Abmelden dort hier bewirkt.",
    logout: "Auch von {{name}} abmelden",
    logoutHint: "Das Abmelden von Parison meldet den Benutzer dann auch dort ab. Lass es aus für Konten, die Benutzer "
      + "auch anderswo nutzen.",
    save: "Abmelden speichern",
    saved: "Gespeichert, wie das Abmelden mit {{name}} funktioniert.",
    unavailable: "{{name}} nennt keine Abmeldeadresse, darum kann das Abmelden von Parison dort niemanden abmelden.",
    backChannel: "Wer sich bei {{name}} abmeldet, wird auch hier abgemeldet, sobald die Back-Channel-Logout-Adresse "
      + "unter Verbindung in {{name}} eingetragen ist.",
    backChannelNoAddress: "Das Abmelden bei {{name}} kann Benutzer auch hier abmelden; lege die öffentliche Adresse "
      + "des Servers fest, um die Adresse für {{name}} zu bekommen.",
    backChannelDiscord: "Discord sagt Parison nicht, wenn sich jemand dort abmeldet; hier bleibt der Benutzer angemeldet.",
  },
  unsaved: {
    marker: "Nicht gespeichert",
    waiting: "Eine andere Änderung wird gerade gespeichert.",
    title: "Ohne Speichern verlassen?",
    text_one: "Deine Änderungen an {{sections}} sind nicht gespeichert und gehen verloren.",
    text_other: "Deine Änderungen an {{sections}} sind nicht gespeichert und gehen verloren.",
    leave: "Ohne Speichern verlassen",
    stay: "Bleiben",
  },
};
