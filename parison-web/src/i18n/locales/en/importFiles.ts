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
 * The English texts of bringing files from elsewhere into a new project.
 *
 * @packageDocumentation
 */

/**
 * The English texts of the file import, the reference every other language must match key for key.
 */
export const importFiles = {
  importFiles: {
    context: "New project",
    entry: "Bring in files from a folder",
    sourceTitle: "Bring in your files",
    sourceIntro: "Choose the folder your game's content lives in, or a ZIP of it. Parison shows what it recognizes and where everything lands before it creates anything.",
    chooseFolder: "Choose a folder",
    chooseZip: "Choose a ZIP file",
    dropHint: "Or drop a folder or a ZIP file here.",
    reading: "Reading {{name}}…",
    cancel: "Cancel",
    previewTitle: "What comes in",
    sentence: "{{text}}.",
    summary_one: "{{count}} document comes in",
    summary_other: "{{count}} documents come in",
    summaryFolders_one: "{{count}} folder appears",
    summaryFolders_other: "{{count}} folders appear",
    summaryKept_one: "{{count}} file is kept as it is",
    summaryKept_other: "{{count}} files are kept as they are",
    summarySkipped_one: "{{count}} is left out",
    summarySkipped_other: "{{count}} are left out",
    name: "Project name",
    nameMissing: "Give the project a name.",
    create: "Create project",
    otherFiles: "Choose other files",
    chooseTitle: "Who takes these?",
    chooseHint: "Several areas can read these files. Choose one for each, or keep the file as it is.",
    choose: "Choose",
    comesInTitle: "Comes in",
    comesInHint: "Each file becomes a document of the area named next to it, in the folder it lies in.",
    unknownTitle: "No area reads these",
    unknownHint: "They are left out unless you keep them. A kept file stays as it is in its folder, and every export gives it back unchanged.",
    keepAll: "Keep all",
    keepNone: "Leave all out",
    keep: "Keep {{name}} as it is",
    top: "Top of the project",
    folderTitle: "Folders that appear",
    asType: "{{type}}, {{format}}",
    asKept: "Keep as it is",
    asSkipped: "Leave out",
    asFolder: "A folder of single files",
    takesAs: "What becomes of {{name}}",
    directory: "Folder read as one document",
    cannotRead: "Cannot be read",
    badName: "Its name, or a folder's above it, cannot be used in Parison, so it is left out.",
    skippedLinks_one: "{{count}} link to another file was left out.",
    skippedLinks_other: "{{count}} links to other files were left out.",
    systemFiles_one: "{{count}} file your system added on its own was left out.",
    systemFiles_other: "{{count}} files your system added on their own were left out.",
    pathLimit: "Some folders lie too deep or have too long a path for Windows. Make the layout flatter or the names shorter, and choose the files again.",
    blocked: "This cannot be imported as it is",
    nothing: "Nothing in these files is brought in yet. Keep some of them, or choose other files.",
    archiveTitle: "This is a Parison project archive",
    archiveIntro: "It holds everything Parison keeps about a project, its history and access included. Import it as an archive to get the project back whole.",
    importArchive: "Import the archive",
    doneTitle: "{{project}} is ready",
    doneIntro: "Before you start, here is what the import changed:",
    openProject: "Open the project",
    doneLeftOut_one: "{{count}} file was left out, as the preview showed.",
    doneLeftOut_other: "{{count}} files were left out, as the preview showed.",
  },
};
