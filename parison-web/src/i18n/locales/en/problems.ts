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
 * The English texts of what the server reports in typed form: paths beyond the limits on exported paths, and what an
 * import changed or left out.
 *
 * @packageDocumentation
 */

/**
 * The English texts of typed problems and notes, the reference every other language must match key for key.
 */
export const problems = {
  problems: {
    path: {
      title: "Some paths would not unpack on Windows",
      intro: "Each is too deep or too long for an export to unpack on Windows:",
      tooDeep: "{{value}} folders deep; at most {{limit}}",
      tooLong: "{{value}} characters; at most {{limit}}",
      more_one: "and {{count}} more",
      more_other: "and {{count}} more",
      exportAdvice: "Rename or move them, or lift the limits in the project's settings, then export again.",
      changeAdvice: "Choose a shorter name or a place higher up, or have a project administrator lift the limits.",
    },
    notes: {
      title: "What the import changed",
      top: "at the top of the project",
      inFolder: "in “{{path}}”",
      numbered: {
        folder: "Two folders were named “{{name}}” {{place}}; the one that came later is now called “{{renamed}}”.",
        document: "Two documents were named “{{name}}” {{place}}; the one that came later is now called “{{renamed}}”.",
        file: "Two files were named “{{name}}” {{place}}; the one that came later is now called “{{renamed}}”.",
      },
      pinDropped: "“{{name}}” showed fixed revisions of files that the archive does not carry, so it shows those files as the archive has them now.",
      pathsUnresolved_one: "“{{name}}” names a file the upload doesn't have: {{paths}}. It keeps the path, and shows the file as soon as you upload one there.",
      pathsUnresolved_other: "“{{name}}” names {{count}} files the upload doesn't have: {{paths}}. It keeps the paths, and shows each file as soon as you upload one there.",
      referencesLeft_one: "“{{name}}” still names an entry of the original project in one of its texts: {{paths}}. A module that knows its references failed or is missing, so check there what it should point to.",
      referencesLeft_other: "“{{name}}” still names {{count}} entries of the original project in its texts: {{paths}}. A module that knows its references failed or is missing, so check there what it should point to.",
      restrictionDropped: "The folder “{{folder}}” was restricted in the project it came from. Only an owner or administrator of this project may restrict folders, so it is open as the project roles allow.",
      accessLeftOut_one: "The folder “{{folder}}” stays restricted, but {{who}} has no role in this project and was left out. Give them a role, then add them to the folder's access again.",
      accessLeftOut_other: "The folder “{{folder}}” stays restricted, but {{who}} have no role in this project and were left out. Give them a role, then add them to the folder's access again.",
      team: "the team “{{name}}”",
      person: "“{{name}}”",
    },
  },
};
