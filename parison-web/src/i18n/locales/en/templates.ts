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
 * The English texts of folder templates: the Server place and the step of creating a project.
 *
 * @packageDocumentation
 */

/**
 * The English folder template texts.
 */
export const templates = {
  templates: {
  "place": "Templates",
  "title": "Folder templates",
  "purpose": "The folders a new project can start with: the ones you upload and the ones modules bring.",
  "upload": "Upload template",
  "uploaded": "{{name}} is uploaded and offered to new projects.",
  "replaced": "{{name}} is updated.",
  "deleted": "{{name}} is deleted. Projects that started from it keep their folders.",
  "readAgain": "Read again",
  "otherFile": "Choose another file",
  "dismiss": "Dismiss",
  "uploadedTitle": "Uploaded",
  "noneUploaded": "No uploaded templates yet",
  "noneUploadedHint": "Write a YAML file with the folders a project should start with and upload it.",
  "shippedTitle": "From modules",
  "shippedHint": "Modules bring these. You can't delete them, but you can stop offering them.",
  "fromModule": "From {{module}}",
  "changedAt": "Changed {{time}}",
  "changedBy": "Changed by {{name}}, {{time}}",
  "folderCount_one": "{{count}} folder",
  "folderCount_other": "{{count}} folders",
  "offered": "Offered",
  "notOffered": "Not offered",
  "turnOff": "Stop offering",
  "turnOn": "Offer",
  "turnOffNamed": "Stop offering {{name}}",
  "turnOnNamed": "Offer {{name}}",
  "replace": "Replace",
  "replaceNamed": "Replace {{name}} with another file",
  "delete": "Delete",
  "deleteNamed": "Delete {{name}}",
  "deleteTitle": "Delete {{name}}?",
  "deleteText": "New projects can no longer start from it. Projects that started from it keep their folders.",
  "writing": "Writing a template",
  "writingHint": "Put this line at the top of the file, and VS Code or IntelliJ IDEA with the YAML plugin checks it while you write.",
  "schemaLine": "First line of a template",
  "copy": "Copy",
  "copied": "Copied",
  "writingMore": "The schema lists every field and its rules.",
  "schemaLink": "Open the schema",
  "more_one": "and {{count}} more folder",
  "more_other": "and {{count}} more folders",
  "problems_one": "This template can't be used yet: {{count}} problem",
  "problems_other": "This template can't be used yet: {{count}} problems",
  "problemsIn_one": "{{file}} can't be used yet: {{count}} problem",
  "problemsIn_other": "{{file}} can't be used yet: {{count}} problems",
  "at": "Line {{line}}, column {{column}}",
  "type": {
    "mapping": "fields",
    "list": "a list",
    "text": "a text",
    "number": "a number",
    "yes-no": "yes or no",
    "nothing": "nothing",
    "tagged": "a value with its own tag"
  },
  "problem": {
    "syntax": "This isn't valid YAML here ({{detail}}). Check the indentation and the colons.",
    "encoding": "The file isn't saved as UTF-8. Save it as UTF-8 and read it again.",
    "too-large": "The file has {{bytes}} bytes; a template has at most {{max}}.",
    "empty": "There is no template in the file. Write at least a name and the folders.",
    "anchor": "Templates don't use anchors or aliases (& and *). Write the value out where it's needed.",
    "wrong-type": "Expected {{expected}} here, but found {{found}}.",
    "wrong-type-quote": "Expected {{expected}} here, but found {{found}}. Put it in quotes, like \"{{found}}\".",
    "unknown-field": "{{field}} isn't a field of a template. The fields here are: {{allowed}}.",
    "unknown-field-suggestion": "{{field}} isn't a field of a template. Did you mean {{suggestion}}?",
    "missing-field": "{{field}} is missing here; it's required.",
    "duplicate-field": "{{field}} is written twice; it's already on line {{firstLine}}.",
    "format-unsupported": "This Parison reads format {{supported}}, not {{found}}.",
    "list-empty": "The template has no folders. List at least one under folders.",
    "text-blank": "This text is empty. Write something or leave the field out.",
    "text-too-long": "This text has {{length}} characters; the maximum here is {{max}}.",
    "text-control": "This text has a line break or a tab. Keep it on one line.",
    "name-space-at-end": "A folder name can't start or end with a space.",
    "name-separator": "A folder name can't contain {{character}}, which separates folders. Write the inner folder under folders instead.",
    "name-dots": "A folder name can't be made only of dots.",
    "name-taken": "\"{{name}}\" is already used here, by the folder on line {{firstLine}}. Names in one place must differ in more than upper and lower case.",
    "name-taken-language": "In {{language}}, \"{{name}}\" is already used here, by the folder on line {{firstLine}}.",
    "language-tag": "\"{{tag}}\" isn't a language tag. Use a tag like de, ja or pt-BR.",
    "language-duplicate": "{{first}} and {{tag}} are the same language. Keep one.",
    "translation-empty": "This translation holds nothing. Give it a name, a description or both.",
    "translation-without-default": "This translation has a description, but the template has none to translate. Add a description to the template.",
    "too-deep": "This folder is {{depth}} levels deep; a template goes at most {{max}} deep, so an export still works on Windows.",
    "too-many-folders": "A template holds at most {{max}} folders.",
    "module-id": "\"{{id}}\" isn't a module id. A module id looks like acme.tilemap.",
    "module-duplicate": "{{id}} is named twice; it's already on line {{firstLine}}.",
    "too-many-modules": "A folder names at most {{max}} modules.",
    "path-too-long": "This folder's path would have {{length}} characters in an export; a project allows {{max}}. Shorten the names on the way.",
    "path-too-long-language": "In {{language}}, this folder's path would have {{length}} characters in an export; a project allows {{max}}."
  },
  "step": {
    "title": "Which folders should {{project}} start with?",
    "intro": "Start empty and add folders as you go, or start from a structure your team already uses.",
    "empty": "Start empty",
    "emptyHint": "No folders yet. Create them in the explorer when you need them.",
    "own": "Your own template file",
    "ownHint": "A YAML file with the folders, just for this project",
    "chooseFile": "Choose file",
    "ownMissing": "Choose a template file, or start empty.",
    "ownAbout": "The file is used for this project only. After fixing it in your editor, read it again here.",
    "fromFile": "Start from a template file"
  }
},
};
