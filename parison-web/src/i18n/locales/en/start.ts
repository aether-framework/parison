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
 * The English texts for the empty editor and the home screen without a project.
 *
 * @packageDocumentation
 */

/**
 * The English start texts, the reference every other language must match key for key.
 */
export const start = {
  editor: {},
  start: {
    continueHeading: "Where you left off",
    later: "Left for later: {{items}}.",
    laterLanguage: "your language",
    laterAnswer: "Answer now",
    chooseHeading: "What do you do in {{project}}?",
    chooseText: "Until you say, all open work in the project is listed here as yours. Choose what you do, and your own work comes first here and in the explorer.",
    choose: "Choose what I do",
    continue: "Continue",
    continueIn: "Continue in {{document}}",
    lastOpened: "Last opened {{time}}",
    workIn: "Your work in {{language}}",
    work: "Your work",
    openWork: "Open work",
    nothingOpenIn: "Nothing open in {{language}}.",
    nothingOpen: "Nothing open for you.",
    nothingYet: "{{project}} holds no documents yet.",
    createFirst: "Create the first document",
    chooseAreas: "Choose what {{project}} holds",
    inviteText: "Working with others? Add them, and suggest what each of them does.",
    invite: "Invite your team",
    workFailed: "Your open work could not be read.",
    openDocument: "Open {{document}}",
    moreDocuments_one: "Show {{count}} more",
    moreDocuments_other: "Show {{count}} more",
    fewerDocuments: "Show fewer",
    doneDocuments_one: "{{count}} document done",
    doneDocuments_other: "{{count}} documents done",
    otherWork: "Other work",
    since: "Since your last visit",
    sinceVisit: "Since your last visit ({{time}})",
    changesFailed: "What others changed could not be read.",
    changed: "{{name}} changed {{document}}",
    tree: {
      movedToTop: "{{name}} moved “{{document}}” to the top of the project",
      movedManyToTop_one: "{{name}} moved {{count}} document to the top of the project",
      movedManyToTop_other: "{{name}} moved {{count}} documents to the top of the project",
      folderMovedToTop: "{{name}} moved the folder “{{folder}}” to the top of the project",
      moved: "{{name}} moved “{{document}}”",
      movedTo: "{{name}} moved “{{document}}” to {{place}}",
      movedMany_one: "{{name}} moved {{count}} document",
      movedMany_other: "{{name}} moved {{count}} documents",
      movedManyTo_one: "{{name}} moved {{count}} document to {{place}}",
      movedManyTo_other: "{{name}} moved {{count}} documents to {{place}}",
      renamed: "{{name}} renamed “{{before}}” to “{{document}}”",
      deleted: "{{name}} deleted “{{document}}”",
      restored: "{{name}} restored “{{document}}”",
      folderCreated: "{{name}} created the folder “{{folder}}”",
      folderRenamed: "{{name}} renamed the folder “{{before}}” to “{{folder}}”",
      folderMoved: "{{name}} moved the folder “{{folder}}”",
      folderMovedTo: "{{name}} moved the folder “{{folder}}” to {{place}}",
      folderDeleted: "{{name}} deleted the folder “{{folder}}”",
      folderRestored: "{{name}} restored the folder “{{folder}}”",
      fileAdded: "{{name}} added the file “{{file}}”",
      fileReplaced: "{{name}} replaced the file “{{file}}”",
      fileRenamed: "{{name}} renamed the file “{{before}}” to “{{file}}”",
      fileMoved: "{{name}} moved the file “{{file}}”",
      fileMovedToTop: "{{name}} moved the file “{{file}}” to the top of the project",
      fileMovedTo: "{{name}} moved the file “{{file}}” to {{place}}",
      fileDeleted: "{{name}} deleted the file “{{file}}”",
      commentAdded: "{{name}} commented on {{document}}",
      commentReplied: "{{name}} replied to a comment on {{document}}",
      commentResolved: "{{name}} resolved a comment on {{document}}",
      commentReopened: "{{name}} reopened a comment on {{document}}",
    },
    formerMember: "A former member",
    nothingChanged: "Nobody else changed anything since then.",
    moreChanges_one: "Show {{count}} more",
    moreChanges_other: "Show {{count}} more",
    team: "Team",
    teamText: "Everything open in the project, in every language, whoever does it.",
    status: "Where the project stands",
    statusIn: "Where the project stands in {{language}}",
    statusText: "You can read every document here. This is how far each one is.",
    statusFailed: "How far the documents are could not be read.",
    statusNone: "No document says how far it is yet.",
    complete_one: "{{count}} of {{total}} complete",
    complete_other: "{{count}} of {{total}} complete",
    documentComplete: "Complete",
    documentDone: "{{percent}} done",
  },
  home: {
    firstTitle: "No project yet",
    firstText: "Create a project, or import an archive another Parison server exported.",
  },
};
