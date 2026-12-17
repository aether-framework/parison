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
 * The English texts for the project switcher, the tabs, the path bar and the document screen.
 *
 * @packageDocumentation
 */

/**
 * The English frame texts, the reference every other language must match key for key.
 */
export const frame = {
  editor: {
    history: {
      undone: "Undone",
      undoneLabel: "Undone: {{label}}",
      redone: "Redone",
      redoneLabel: "Redone: {{label}}",
    },
    switchProjectCurrent: "{{project}}, switch project",
    noProjects: "No projects yet.",
    chooseProject: "Choose a project",
    openDocuments: "Open documents",
    closeTab: "Close {{name}}",
    closeThisTab: "Close the tab",
    documentNotFound: "This document does not exist, or it was deleted.",
    toProject: "Back to the project",
    explorerWidth: "{{width}} pixels wide",
    changed: "changed {{time}}",
    changedBy: "changed {{time}} by {{name}}",
    tabHint: "Middle click or Delete closes the tab",
    previewTab: "preview, the next place you open replaces it",
    previewHint: "Double click or Enter keeps this place open; the next place you open replaces it otherwise",
    keepTab: "Keep {{name}} open",
    resizeExplorer: "Resize the explorer",
    hideExplorer: "Hide the explorer",
    showExplorer: "Show the explorer",
    facetProgress: "{{name}}: {{done}} of {{total}} done",
    moreTabs_one: "{{count}} more",
    moreTabs_other: "{{count}} more",
    allTabs: "All open tabs",
    tabFailed: "not saved",
    tabPinned: "pinned",
    unpinTab: "Unpin {{name}}",
    tabMenu: {
      label: "{{name}}",
      close: "Close",
      closeOthers: "Close others",
      closeLeft: "Close to the left",
      closeRight: "Close to the right",
      closeSaved: "Close saved",
      closeAll: "Close all",
      closeAllButPinned: "Close all but pinned",
      keep: "Keep open",
      pin: "Pin tab",
      unpin: "Unpin tab",
      reveal: "Show in explorer",
      copyName: "Copy name",
      copyLocation: "Copy folder path",
      copyLink: "Copy link",
      copiedName: "Name copied",
      copiedLocation: "Folder path copied",
      copiedLink: "Link copied",
      copyFailed: "This browser did not allow copying.",
      noOthers: "There are no other tabs",
      othersPinned: "The other tabs are pinned",
      firstTab: "This is the first tab",
      leftPinned: "The tabs to the left are pinned",
      lastTab: "This is the last tab",
      rightPinned: "The tabs to the right are pinned",
      allPinned: "Every tab is pinned",
      allUnsaved: "Every tab has unsaved changes",
      pinnedOrUnsaved: "Every tab is pinned or has unsaved changes",
      atTop: "It sits at the top of the project, in no folder",
    },
    unsavedClose: {
      titleOne: "Save “{{name}}” before closing?",
      titleMany: "Save {{count}} documents before closing?",
      descriptionOne: "Its latest changes have not reached the server yet.",
      descriptionMany: "Their latest changes have not reached the server yet.",
      list: "Documents with unsaved changes",
      conflictTitleOne: "Close “{{name}}” before deciding its conflict?",
      conflictTitleMany: "Close {{count}} documents before deciding their conflicts?",
      conflictKeep: "Close and decide later",
      conflictDiscard: "Drop my versions",
      conflicts_one: "{{count}} conflict waits for your decision. Closing keeps it in this browser, and opening the document again offers it.",
      conflicts_other: "{{count}} conflicts wait for your decision. Closing keeps them in this browser, and opening the document again offers them.",
      save: "Save and close",
      discard: "Discard changes",
      cancel: "Cancel",
      saving: "Saving…",
      stillUnsavedOne: "“{{name}}” could not be saved and stays open. Try again, discard its changes, or cancel.",
      stillUnsavedMany: "{{count}} documents could not be saved and stay open. Try again, discard their changes, or cancel.",
      undiscardedOne: "“{{name}}” stays open: some of its changes were already on their way to the server and cannot be discarded. Save and close, or cancel.",
      undiscardedMany: "{{count}} documents stay open: some of their changes were already on their way to the server and cannot be discarded. Save and close, or cancel.",
    },
  },
};
