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
 * The German texts of what changed: the page of what's new, the start page's line, the changelog, the switch under
 * Your account, and Server → Modules.
 *
 * @packageDocumentation
 */

/**
 * The German news texts.
 */
export const news = {
  news: {
    menu: "Neuigkeiten",
    pageTitle: "Neu für deine Arbeit",
    pageIntro: "Seit deinem letzten Besuch hat sich bei {{owners}} etwas geändert. Das ist neu für deine Arbeit in {{project}}.",
    pageIntroMore_one: "Seit deinem letzten Besuch hat sich bei {{owners}} etwas geändert. Das ist neu für deine Arbeit in {{project}}; eine weitere Änderung steht in der vollständigen Liste.",
    pageIntroMore_other: "Seit deinem letzten Besuch hat sich bei {{owners}} etwas geändert. Das ist neu für deine Arbeit in {{project}}; {{count}} weitere Änderungen stehen in der vollständigen Liste.",
    continue: "Weiter zu {{project}}",
    showAll: "Alle Änderungen",
    showMe: "Zeig es mir",
    showMeAbout: "Zeig es mir: {{title}}",
    documentation: "Doku auf {{host}}",
    newTab: "(öffnet in einem neuen Tab)",
    kind: {
      NEW: "Neu",
      IMPROVED: "Verbessert",
      FIXED: "Behoben",
      CHANGED: "Geändert",
      SECURITY: "Sicherheit",
      ACTION_NEEDED: "Handlungsbedarf",
    },
    kinds: {
      NEW: "Neu",
      IMPROVED: "Verbessert",
      FIXED: "Behoben",
      CHANGED: "Geändert",
      SECURITY: "Sicherheit",
      ACTION_NEEDED: "Handlungsbedarf",
    },
    changelogTitle: "Neuigkeiten",
    changelogPurpose: "Was sich in Parison und seinen Modulen geändert hat, Version für Version.",
    changelogPurposeIn: "Was sich in Parison und seinen Modulen geändert hat, Version für Version; was deine Arbeit in {{project}} betrifft, steht zuerst.",
    filter: "Änderungen von",
    everything: "Alles",
    noOwner: "Hier gibt es nichts zu zeigen",
    noOwnerHint: "Dieses Modul läuft nicht auf dem Server, oder es hat keine Versionshinweise.",
    running: "Auf diesem Server läuft Version {{version}}.",
    runningSince: "Auf diesem Server läuft Version {{version}} seit {{date}}.",
    before: "Vorher war es {{version}}.",
    noReleases: "Noch keine Versionshinweise.",
    withoutNotes: "Noch keine Versionshinweise von {{owners}}.",
    version: "Version {{version}}",
    noneForYouAll_one: "Nichts in dieser Version betrifft deine Arbeit.",
    noneForYouAll_other: "Nichts in diesen Versionen betrifft deine Arbeit.",
    noneForYouIn_one: "Nichts in Version {{versions}} betrifft deine Arbeit.",
    noneForYouIn_other: "Nichts in den Versionen {{versions}} betrifft deine Arbeit.",
    sinceVisit: "Neu seit deinem Besuch",
    also_one: "Außerdem in dieser Version: {{count}} Änderung",
    also_other: "Außerdem in dieser Version: {{count}} Änderungen",
    lineLead: "Seit deinem letzten Besuch:",
    lineCount_one: ": {{count}} Änderung",
    lineCount_other: ": {{count}} Änderungen",
    lineAction: "Neuigkeiten",
    backTo: "Zurück zu {{project}}",
    settingTitle: "Neuigkeiten",
    settingLabel: "Nach Updates zeigen, was neu ist",
    settingHint: "Bringt ein Update etwas Neues für deine Arbeit, zeigt eine kurze Seite es einmal, wenn du ein Projekt betrittst. Ist das aus, sagt die Startseite des Projekts trotzdem, was sich geändert hat.",
    settingLink: "Neuigkeiten",
    story: {
      pause: "Anhalten",
      play: "Abspielen",
      playSize: "Abspielen, {{size}}",
      controlAbout: "{{words}}: {{name}}",
      enlarge: "Vergrößern: {{name}}",
      close: "Schließen",
      clipFacts_one: "Video, {{count}} Sekunde, ohne Ton",
      clipFacts_other: "Video, {{count}} Sekunden, ohne Ton",
      transcript: "Was passiert",
      steps: "Schritte",
      more: "Mehr in dieser Version",
      otherArea: "Weiteres",
      areaLead: "{{area}}:",
      showAll_one: "Alle {{count}} zeigen",
      showAll_other: "Alle {{count}} zeigen",
      showFewer: "Weniger zeigen",
      readRelease: "Version {{version}} lesen",
      contents: "Auf dieser Seite",
      readStory: "Alles dazu lesen",
      readStoryAbout: "Alles dazu lesen: {{title}}",
    },
  },
  serverModules: {
    place: "Module",
    title: "Module",
    purpose: "Was der Server ausführt, was der letzte Neustart geändert hat und was ein Update von dir braucht.",
    actions: "Braucht dich",
    actionsHint: "Ein Update verlangt diese Schritte. Jeder bleibt hier, bis ein Administrator ihn als erledigt markiert.",
    actionsNone: "Jeder Schritt, den ein Update verlangt hat, ist erledigt.",
    doneEarlier_one: "Früher erledigt ({{count}})",
    doneEarlier_other: "Früher erledigt ({{count}})",
    quoted: "„{{text}}“",
    lacks: "hat keinen Text auf {{languages}}.",
    changelogOf: "Neuigkeiten von {{owner}}",
    markDone: "Als erledigt markieren",
    markedDone: "Als erledigt markiert.",
    doneBy: "Von {{name}} als erledigt markiert, {{time}}",
    doneAt: "Als erledigt markiert, {{time}}",
    restart: "Seit dem letzten Neustart",
    restartAt: "Gestartet: {{time}}.",
    noChanges: "Der letzte Neustart hat nichts geändert: Es laufen dieselben Versionen wie vorher.",
    change: {
      INSTALLED: "installiert, Version {{to}}",
      UPDATED: "aktualisiert von {{from}} auf {{to}}",
      DOWNGRADED: "zurück von {{from}} auf {{to}}",
      REMOVED: "entfernt; es lief Version {{from}}",
    },
    changelog: "Neuigkeiten",
    data: "Umgewandelte Daten",
    dataHint: "Dokumente in einer älteren Datenversion werden umgewandelt, wenn jemand sie öffnet. Einmal gespeichert, kann eine ältere Version des Moduls sie nicht mehr lesen.",
    dataNote_one: "{{count}} Dokument wird beim Öffnen auf Datenversion {{version}} umgewandelt.",
    dataNote_other: "{{count}} Dokumente werden beim Öffnen auf Datenversion {{version}} umgewandelt.",
    security: "Sicherheit",
    securityHint: "Jede Sicherheitsänderung der installierten Versionen, auch die, die nichts von dir brauchen.",
    installed: "Installiert",
    failed: "Konnte nicht geladen werden",
    removed: "Entfernt",
    since: "Läuft seit {{time}}.",
    previous: "Vorher war es {{version}}.",
    warnings: "Warnungen",
    untranslated_one: "{{count}} Versionstext ohne Übersetzung",
    untranslated_other: "{{count}} Versionstexte ohne Übersetzung",
  },
};
