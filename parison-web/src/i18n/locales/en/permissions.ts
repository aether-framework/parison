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
 * The English texts of what a person or a team may do in a project, module by module, and of what agents may do
 * there.
 *
 * @packageDocumentation
 */

/**
 * The English permission texts, the reference every other language must match key for key.
 */
export const permissions = {
  permissions: {
    can: {
      ask: "What can {{name}} do here?",
      askTeam: "What can team {{team}} do here?",
      role: "{{name}} works here as {{role}}.",
      roleTeam: "The team works here as {{role}}.",
      exempt: "As {{role}}, {{name}} can do everything here. Rules never narrow owners and administrators.",
      exemptTeam: "As {{role}}, the team can do everything here. Rules never narrow owners and administrators.",
      noModules: "This project has no modules turned on yet.",
      kinds: {
        change: "Changes",
        read: "Only reads",
        none: "Doesn't see",
      },
      only: "only {{values}}",
      onlyScope: "{{scope}}: only {{values}}",
      teamsToo_one: "{{name}} also works here through team {{teams}}. What a team gives is narrowed on the team, under Teams.",
      teamsToo_other: "{{name}} also works here through the teams {{teams}}. What a team gives is narrowed on the team, under Teams.",
      teamMore: "A member's own role, or another team, can give them more.",
    },
    narrow: {
      title: "Narrow it",
      hint: "Rules only take away. Each one narrows what {{name}}'s own role, {{role}}, gives in one module.",
      hintTeam: "Rules only take away. Each one narrows what the team's role, {{role}}, gives its members in one module.",
      exempt: "Owners and administrators can't be narrowed. To narrow {{name}}, give a lower role first.",
      viaTeamsOnly: "{{name}} works here only through teams, so it is narrowed on the team, under Teams.",
      moduleOf: "What {{name}} can do in {{module}}",
      options: {
        change: "Can change",
        changeHint: "As far as the role allows",
        see: "Can see",
        seeHint: "As far as the role allows",
        read: "Can only read",
        readHint: "Opens everything, changes nothing",
        none: "Can't see",
        noneHint: "The module's documents aren't there for them",
      },
      languages: "languages",
      limit: "Only certain {{scope}}",
      limitHint: "Reads all of {{module}}, changes only what is chosen.",
      values: "{{scope}} {{name}} may change in {{module}}",
      empty: "With nothing chosen, {{name}} can only read {{module}}.",
      noValues: "{{module}} offers nothing to choose from yet.",
      changed: {
        CHANGE: "{{name}} can change {{module}} again.",
        READ: "{{name}} can now only read {{module}}.",
        NONE: "{{name}} no longer sees {{module}}.",
      },
      undo: "Undo",
      busy: "Another change is being saved.",
    },
    agentPolicy: {
      title: "Agents",
      hint: "An agent works for one person and never does more than that person may. What you set here holds for every agent in this project, whatever its person allowed it.",
      off: "Agents are switched off for this project. What is set here applies once they are switched on.",
      ownersOnly: "Only the project's owners change this.",
      mode: "When an agent changes something here",
      modes: {
        ACCEPT_ALL: {
          label: "Its person decides",
          hint: "An agent saves what its connection allows and suggests only where the connection says so.",
        },
        SUGGEST_PER_AREA: {
          label: "Deleting always waits",
          hint: "Deleting becomes a suggestion; for everything else each connection decides, area by area.",
        },
        SUGGEST_DELICATE: {
          label: "Only new things are saved",
          hint: "Adding is saved; changing or deleting what exists becomes a suggestion.",
        },
        SUGGEST_FIRST: {
          label: "Agents only suggest",
          hint: "Nothing changes until a person accepts.",
        },
      },
      actionsTitle: "What agents may do here",
      actions: {
        READ: "Read",
        ADD: "Add",
        CHANGE: "Change",
        DELETE: "Delete",
        COMMENT: "Comment",
      },
      actionHints: {
        READ: "Always: an agent needs to see what it works on.",
        ADD: "New documents, entries and objects.",
        CHANGE: "Edit what exists.",
        DELETE: "Remove documents, entries and objects.",
        COMMENT: "Leave comments for people.",
      },
      verbs: {
        READ: "read",
        ADD: "add",
        CHANGE: "change",
        DELETE: "delete",
        COMMENT: "comment",
      },
      mayDo: "Agents may {{actions}} here.",
      acceptByOther: "Someone else accepts an agent's suggestions",
      acceptByOtherHint: "The person behind an agent can't accept its suggestions themselves.",
      acceptByOtherOn: "Someone other than the agent's person accepts its suggestions.",
      newWriteTools: "Writing tools that modules add later work at once",
      newWriteToolsHint: "Off: a new writing tool waits until the person behind each agent allows it. Reading tools always work.",
      newWriteToolsOn: "Writing tools that modules add later work at once for every agent.",
      saved: "Agents in {{project}}: {{mode}}.",
      undo: "Undo",
    },
  },
};
