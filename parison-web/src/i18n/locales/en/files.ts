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
 * The English texts of files: uploading them, a file's tab with its revisions, and the picker modules open.
 *
 * @packageDocumentation
 */

/**
 * The English texts of files, the reference every other language must match key for key.
 */
export const files = {
  files: {
    upload: {
      unreadableMany_other: "{{count}} files don’t read as the images their names say; they are kept as plain files.",
      unreadableMany_one: "{{count}} file doesn’t read as the image its name says; it is kept as a plain file.",
      unreadable: "“{{name}}” doesn’t read as a {{kind}} image, so it is kept as a plain file.",
      foldersSkipped_other: "{{count}} folders were left out; drop the files inside them instead.",
      foldersSkipped_one: "{{count}} folder was left out; drop the files inside it instead.",
      tooMuch: "These files are larger together than one upload takes, 1 GB. Upload them in parts.",
      tooMany: "{{count}} files are more than one upload takes, at most {{max}}. Upload them in parts.",
      canceled: "The upload to {{where}} was canceled; nothing was added.",
      cancelNamed: "Cancel uploading {{what}}",
      cancel: "Cancel",
      notInTypes: "Grouped by type, the tree has no folders to upload into. Switch to the folders to drop files.",
      commandMenuTop: "Upload files to the top…",
      command: "Upload files",
      commandIn: "Upload files into {{folder}}",
      commandMenu: "Upload files here…",
      dropHere: "Drop to upload into {{folder}}",
      cannotHere: "You cannot add files to {{folder}}",
      top: "the top of the project",
      listLabel: "Uploads",
      files_one: "{{count}} file",
      files_other: "{{count}} files",
      sending: "Uploading {{what}} to {{where}}",
      checking: "Checking {{what}} in {{where}}…",
      show: "Show",
      doneOne: "Uploaded “{{name}}” to {{where}}.",
      doneMany_one: "Uploaded {{count}} file to {{where}}.",
      doneMany_other: "Uploaded {{count}} files to {{where}}.",
      refused: "“{{name}}” was not uploaded, so nothing was added. {{why}}",
      failed: "The upload did not go through. Check the connection and try again.",
    },
    drop: {
      notHere: "Open a document or a file to drop files on it, or drop them on a folder in the explorer.",
      cannotReplace: "You cannot replace “{{name}}”.",
      upload: "Drop to upload into {{where}}",
      replaceOne: "Drop one file to replace “{{name}}”.",
      replace: "Drop to replace “{{name}}”",
    },
    view: {
      backFailed: "Going back did not work for “{{name}}”. {{why}}",
      backAgain: "Revision {{number}} of “{{name}}” is current again.",
      downloadNamed: "Download revision {{number}}",
      restoreNamed: "Make revision {{number}} current",
      compareNamed: "Compare revision {{number}} with the current one",
      uploadedAs: "uploaded as {{name}}",
      sameAs: "same as revision {{number}}",
      notFound: "This file does not exist, or you cannot see it.",
      changed: "changed {{time}}",
      replace: "Replace…",
      play: "Play",
      pause: "Pause",
      stageRegion: "Image",
      stageSound: "Sound",
      length: "Length",
      notPlayable: "This revision is not a sound that can be played. You can still download it.",
      aside: "About this file",
      details: "Details",
      where: "Folder",
      pixels: "Size",
      frames: "Frames",
      size: "File size",
      kind: "Kind",
      kinds: {
        svg: "Vector image (SVG)",
        png: "PNG image",
        jpeg: "JPEG image",
        gif: "GIF image",
        webp: "WebP image",
        wav: "Sound (WAV)",
        ogg: "Sound (Ogg)",
        mp3: "Sound (MP3)",
        extension: "{{extension}} file",
        other: "File",
      },
      usedIn: "Used in",
      revisionsCommand: "Revisions…",
      loadingRevisions: "Loading the revisions…",
      revision: "Revision {{number}}",
      currentRevision: "Revision {{number}}, current",
      addedBy: "{{name}}, {{time}}",
      someone: "A former member",
      show: "Show {{revision}}",
      compare: "Compare",
      restore: "Make current",
      restored: "Revision {{number}} of “{{name}}” is current again, as a new revision.",
      showing: "Showing revision {{number}} of {{count}}.",
      backToCurrent: "Back to the current revision",
      compareHow: "How to compare",
      sideBySide: "Side by side",
      swipeMode: "Swipe",
      endCompare: "End comparison",
      swipe: "Swipe between the revisions",
      swipeValue: "{{percent}} % {{first}}, the rest {{second}}",
      zoomIn: "Zoom in",
      zoomOut: "Zoom out",
      fit: "Fit to the window",
      actualSize: "Actual size",
      zoomIs: "Zoom",
      zoomKeys: "+ and − zoom, 0 fits, 1 is actual size",
      stage: "{{name}} at {{zoom}}",
      otherText: "Parison keeps this file with its revisions and exports it as it is, but cannot show it.",
      svgText: "SVG files are offered as downloads. Parison keeps them with their revisions and exports them as they are.",
    },
    picker: {
      px: "{{width}} × {{height}} px",
      svg: "SVG, offered as a download only",
      titleImage: "Choose an image",
      titleSound: "Choose a sound",
      descriptionSound: "For {{module}}: sounds from this project, as WAV, Ogg or MP3. Files it cannot take are shown with the reason.",
      notSound: "Not a sound that can be played",
      titleFile: "Choose a file",
      descriptionImage: "For {{module}}: images from this project. Files it cannot take are shown with the reason.",
      descriptionFile: "For {{module}}: files from this project.",
      search: "Search files",
      searchPlaceholder: "Search the whole project",
      upload: "Upload…",
      where: "Folder",
      top: "Project",
      results: "search results",
      listLabel: "Files in {{place}}",
      found_one: "{{count}} file matches “{{query}}”.",
      found_other: "{{count}} files match “{{query}}”.",
      noMatch: "No file matches “{{query}}”.",
      empty: "Nothing here yet.",
      emptyUpload: "Nothing here yet. Upload files into this folder, or open another one.",
      folder: "Folder",
      current: "Current",
      notImage: "Not an image",
      wrongType: "Not a type this field takes",
      cancel: "Cancel",
      choose: "Choose",
      chooseNamed: "Choose “{{name}}”",
    },
  },
};
