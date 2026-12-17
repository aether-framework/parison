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
 * The English texts of what changed: the page of what's new, the start page's line, the changelog, the switch under
 * Your account, and Server → Modules.
 *
 * @packageDocumentation
 */

/**
 * The English news texts, the reference every other language must match key for key.
 */
export const news = {
  news: {
    menu: "What's new",
    pageTitle: "New for your work",
    pageIntro: "{{owners}} changed since your last visit. This is what's new for your work in {{project}}.",
    pageIntroMore_one: "{{owners}} changed since your last visit. This is what's new for your work in {{project}}; one more change is in the full list.",
    pageIntroMore_other: "{{owners}} changed since your last visit. This is what's new for your work in {{project}}; {{count}} more changes are in the full list.",
    continue: "Continue to {{project}}",
    showAll: "All changes",
    showMe: "Show me",
    showMeAbout: "Show me: {{title}}",
    documentation: "Docs on {{host}}",
    newTab: "(opens in a new tab)",
    kind: {
      NEW: "New",
      IMPROVED: "Improved",
      FIXED: "Fixed",
      CHANGED: "Changed",
      SECURITY: "Security",
      ACTION_NEEDED: "Action needed",
    },
    kinds: {
      NEW: "New",
      IMPROVED: "Improved",
      FIXED: "Fixed",
      CHANGED: "Changed",
      SECURITY: "Security",
      ACTION_NEEDED: "Action needed",
    },
    changelogTitle: "What's new",
    changelogPurpose: "What changed in Parison and its modules, version by version.",
    changelogPurposeIn: "What changed in Parison and its modules, version by version, with what concerns your work in {{project}} first.",
    filter: "Changes of",
    everything: "Everything",
    noOwner: "Nothing to show here",
    noOwnerHint: "This module is not running on the server, or it has no release notes.",
    running: "Version {{version}} runs on this server.",
    runningSince: "Version {{version}} has been running on this server since {{date}}.",
    before: "Before, it was {{version}}.",
    noReleases: "No release notes yet.",
    withoutNotes: "No release notes yet from {{owners}}.",
    version: "Version {{version}}",
    noneForYouAll_one: "Nothing in this version concerns your work.",
    noneForYouAll_other: "Nothing in these versions concerns your work.",
    noneForYouIn_one: "Nothing in version {{versions}} concerns your work.",
    noneForYouIn_other: "Nothing in versions {{versions}} concerns your work.",
    sinceVisit: "New since your visit",
    also_one: "Also in this version: {{count}} change",
    also_other: "Also in this version: {{count}} changes",
    lineLead: "Since your last visit:",
    lineCount_one: ": {{count}} change",
    lineCount_other: ": {{count}} changes",
    lineAction: "What's new",
    backTo: "Back to {{project}}",
    settingTitle: "What's new",
    settingLabel: "Show what's new after updates",
    settingHint: "Once after an update brings something new for your work, a short page shows it as you enter a project. When this is off, the project's start page still says what changed.",
    settingLink: "What's new",
    story: {
      pause: "Pause",
      play: "Play",
      playSize: "Play, {{size}}",
      controlAbout: "{{words}}: {{name}}",
      enlarge: "Enlarge: {{name}}",
      close: "Close",
      clipFacts_one: "Video, {{count}} second, no sound",
      clipFacts_other: "Video, {{count}} seconds, no sound",
      transcript: "Transcript",
      steps: "Steps",
      more: "More in this version",
      otherArea: "More",
      areaLead: "{{area}}:",
      showAll_one: "Show all {{count}}",
      showAll_other: "Show all {{count}}",
      showFewer: "Show fewer",
      readRelease: "Read version {{version}}",
      contents: "On this page",
      readStory: "Read the whole story",
      readStoryAbout: "Read the whole story: {{title}}",
    },
  },
  serverModules: {
    place: "Modules",
    title: "Modules",
    purpose: "What the server runs, what the last restart changed, and what an update asks of you.",
    actions: "Needs you",
    actionsHint: "An update asks for these steps. Each stays here until an administrator marks it done.",
    actionsNone: "Every step an update asked for is done.",
    doneEarlier_one: "Done earlier ({{count}})",
    doneEarlier_other: "Done earlier ({{count}})",
    quoted: "“{{text}}”",
    lacks: "has no {{languages}} text.",
    changelogOf: "What's new in {{owner}}",
    markDone: "Mark done",
    markedDone: "Marked done.",
    doneBy: "Marked done by {{name}}, {{time}}",
    doneAt: "Marked done {{time}}",
    restart: "Since the last restart",
    restartAt: "Started {{time}}.",
    noChanges: "The last restart changed nothing: the same versions run as before.",
    change: {
      INSTALLED: "installed, version {{to}}",
      UPDATED: "updated from {{from}} to {{to}}",
      DOWNGRADED: "went back from {{from}} to {{to}}",
      REMOVED: "removed; it ran version {{from}}",
    },
    changelog: "What's new",
    data: "Converted data",
    dataHint: "Documents in an older data version are converted when someone opens them. Once saved, an older version of the module cannot read them back.",
    dataNote_one: "{{count}} document is converted to data version {{version}} when it is opened.",
    dataNote_other: "{{count}} documents are converted to data version {{version}} when they are opened.",
    security: "Security",
    securityHint: "Every security change of the installed versions, also those that need nothing from you.",
    installed: "Installed",
    failed: "Failed to load",
    removed: "Removed",
    since: "Runs since {{time}}.",
    previous: "Before, it was {{version}}.",
    warnings: "Warnings",
    untranslated_one: "{{count}} release text without a translation",
    untranslated_other: "{{count}} release texts without a translation",
  },
};
