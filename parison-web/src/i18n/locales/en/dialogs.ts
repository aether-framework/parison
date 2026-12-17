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
 * The English texts for the dialogs for documents and projects, and the data view.
 *
 * @packageDocumentation
 */

/**
 * The English dialogs texts, the reference every other language must match key for key.
 */
export const dialogs = {
  editor: {
    nameTaken: "“{{name}}” already exists in this folder.",
    newDocument: "New document",
    newDocumentOf: "New {{type}}",
    createsIn: "Added to {{place}} in {{project}}.",
    deleteTitle: "Delete “{{name}}”?",
    deleteKind: "{{type}} in {{area}}. You can undo this right after, from the notice that follows.",
    deleteKindOnly: "You can undo this right after, from the notice that follows.",
    deleteLostIn_one: "{{count}} entry in {{languages}} goes with it.",
    deleteLostIn_other: "{{count}} entries in {{languages}} go with it.",
    deleteLostItems_one: "{{count}} entry goes with it.",
    deleteLostItems_other: "{{count}} entries go with it.",
    deleteLostAll: "Everything in it goes with it.",
    deleteAction: "Delete {{name}}",
    newName: "New name",
    contentArea: "Content area",
    documentType: "What to create",
    documentName: "Name",
    create: "Create",
    createOf: "Create {{type}}",
    alreadyThere: "Already there",
    onlyOne: "A project has only one {{type}}, and yours has one already: “{{name}}”.",
    onlyOneInTrash: "A project has only one {{type}}, and yours is in the trash: “{{name}}”. It keeps its place until the trash is emptied.",
    onlyOneHidden: "A project has only one {{type}}, and yours has one already, in a place you cannot open.",
    openExisting: "Open “{{name}}”",
  },
  newProject: {
    importOr: "Or start from an archive",
  },
  dataView: {
    noEditorTitle: "No editor for this content yet",
    otherVersionTitle: "The editor does not fit this document yet",
    insteadTitle: "Showing the data instead of the editor",
    offTitle: "Read only while its module is off",
    reason: "Parison has no editor for this kind of content, so you can read it here but not change it.",
    headOnly: "Only the head is shown: this document is stored in parts, and its parts are left out here.",
    showAs: "Show the data as",
    outline: "Outline",
    json: "JSON",
    fields_one: "{{count}} field",
    fields_other: "{{count}} fields",
    items_one: "{{count}} item",
    items_other: "{{count}} items",
    noFields: "no fields",
    noItems: "no items",
    single: "a single value",
    item: "Item {{number}}",
    yes: "Yes",
    no: "No",
    empty: "Empty",
    emptyText: "Empty text",
    more_one: "Show {{count}} more",
    more_other: "Show {{count}} more of {{total}}",
  },
};
