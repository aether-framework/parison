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

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { account as deAccount } from "./de/account.ts";
import { admin as deAdmin } from "./de/admin.ts";
import { common as deCommon } from "./de/common.ts";
import { dialogs as deDialogs } from "./de/dialogs.ts";
import { explorer as deExplorer } from "./de/explorer.ts";
import { frame as deFrame } from "./de/frame.ts";
import { notices as deNotices } from "./de/notices.ts";
import { places as dePlaces } from "./de/places.ts";
import { security as deSecurity } from "./de/security.ts";
import { providers as deProviders } from "./de/providers.ts";
import { securityLog as deSecurityLog } from "./de/securityLog.ts";
import { start as deStart } from "./de/start.ts";
import { news as deNews } from "./de/news.ts";
import { demo as deDemo } from "./de/demo.ts";
import { folders as deFolders } from "./de/folders.ts";
import { templates as deTemplates } from "./de/templates.ts";
import { organizations as deOrganizations } from "./de/organizations.ts";
import { shortcuts as deShortcuts } from "./de/shortcuts.ts";
import { onboarding as deOnboarding } from "./de/onboarding.ts";
import { importFiles as deImportFiles } from "./de/importFiles.ts";
import { problems as deProblems } from "./de/problems.ts";
import { permissions as dePermissions } from "./de/permissions.ts";
import { agents as deAgents } from "./de/agents.ts";
import { legal as deLegal } from "./de/legal.ts";
import { account as enAccount } from "./en/account.ts";
import { admin as enAdmin } from "./en/admin.ts";
import { common as enCommon } from "./en/common.ts";
import { dialogs as enDialogs } from "./en/dialogs.ts";
import { explorer as enExplorer } from "./en/explorer.ts";
import { frame as enFrame } from "./en/frame.ts";
import { notices as enNotices } from "./en/notices.ts";
import { places as enPlaces } from "./en/places.ts";
import { security as enSecurity } from "./en/security.ts";
import { providers as enProviders } from "./en/providers.ts";
import { securityLog as enSecurityLog } from "./en/securityLog.ts";
import { start as enStart } from "./en/start.ts";
import { news as enNews } from "./en/news.ts";
import { demo as enDemo } from "./en/demo.ts";
import { folders as enFolders } from "./en/folders.ts";
import { templates as enTemplates } from "./en/templates.ts";
import { organizations as enOrganizations } from "./en/organizations.ts";
import { shortcuts as enShortcuts } from "./en/shortcuts.ts";
import { onboarding as enOnboarding } from "./en/onboarding.ts";
import { importFiles as enImportFiles } from "./en/importFiles.ts";
import { problems as enProblems } from "./en/problems.ts";
import { permissions as enPermissions } from "./en/permissions.ts";
import { agents as enAgents } from "./en/agents.ts";
import { legal as enLegal } from "./en/legal.ts";
import { account as jaAccount } from "./ja/account.ts";
import { admin as jaAdmin } from "./ja/admin.ts";
import { common as jaCommon } from "./ja/common.ts";
import { dialogs as jaDialogs } from "./ja/dialogs.ts";
import { explorer as jaExplorer } from "./ja/explorer.ts";
import { frame as jaFrame } from "./ja/frame.ts";
import { notices as jaNotices } from "./ja/notices.ts";
import { places as jaPlaces } from "./ja/places.ts";
import { security as jaSecurity } from "./ja/security.ts";
import { providers as jaProviders } from "./ja/providers.ts";
import { securityLog as jaSecurityLog } from "./ja/securityLog.ts";
import { start as jaStart } from "./ja/start.ts";
import { news as jaNews } from "./ja/news.ts";
import { demo as jaDemo } from "./ja/demo.ts";
import { folders as jaFolders } from "./ja/folders.ts";
import { templates as jaTemplates } from "./ja/templates.ts";
import { organizations as jaOrganizations } from "./ja/organizations.ts";
import { shortcuts as jaShortcuts } from "./ja/shortcuts.ts";
import { onboarding as jaOnboarding } from "./ja/onboarding.ts";
import { importFiles as jaImportFiles } from "./ja/importFiles.ts";
import { problems as jaProblems } from "./ja/problems.ts";
import { permissions as jaPermissions } from "./ja/permissions.ts";
import { agents as jaAgents } from "./ja/agents.ts";
import { legal as jaLegal } from "./ja/legal.ts";

/**
 * Lists the paths of all texts of a catalog fragment, such as `editor.open`, sorted.
 *
 * @param value - a text or an object of texts
 * @param prefix - the path of `value`, empty at the top
 * @returns the sorted paths of the texts below `value`
 */
function paths(value: unknown, prefix = ""): string[] {
  if (typeof value === "string") {
    return [prefix];
  }
  return Object.entries(value as Record<string, unknown>)
    .flatMap(([key, child]) => paths(child, prefix === "" ? key : `${prefix}.${key}`))
    .sort();
}

const AREAS = {
  common: { en: enCommon, de: deCommon, ja: jaCommon },
  account: { en: enAccount, de: deAccount, ja: jaAccount },
  admin: { en: enAdmin, de: deAdmin, ja: jaAdmin },
  explorer: { en: enExplorer, de: deExplorer, ja: jaExplorer },
  frame: { en: enFrame, de: deFrame, ja: jaFrame },
  start: { en: enStart, de: deStart, ja: jaStart },
  notices: { en: enNotices, de: deNotices, ja: jaNotices },
  places: { en: enPlaces, de: dePlaces, ja: jaPlaces },
  dialogs: { en: enDialogs, de: deDialogs, ja: jaDialogs },
  security: { en: enSecurity, de: deSecurity, ja: jaSecurity },
  providers: { en: enProviders, de: deProviders, ja: jaProviders },
  securityLog: { en: enSecurityLog, de: deSecurityLog, ja: jaSecurityLog },
  news: { en: enNews, de: deNews, ja: jaNews },
  demo: { en: enDemo, de: deDemo, ja: jaDemo },
  folders: { en: enFolders, de: deFolders, ja: jaFolders },
  templates: { en: enTemplates, de: deTemplates, ja: jaTemplates },
  organizations: { en: enOrganizations, de: deOrganizations, ja: jaOrganizations },
  shortcuts: { en: enShortcuts, de: deShortcuts, ja: jaShortcuts },
  onboarding: { en: enOnboarding, de: deOnboarding, ja: jaOnboarding },
  importFiles: { en: enImportFiles, de: deImportFiles, ja: jaImportFiles },
  problems: { en: enProblems, de: deProblems, ja: jaProblems },
  permissions: { en: enPermissions, de: dePermissions, ja: jaPermissions },
  agents: { en: enAgents, de: deAgents, ja: jaAgents },
  legal: { en: enLegal, de: deLegal, ja: jaLegal },
};

describe("the interface catalogs", () => {
  for (const [area, languages] of Object.entries(AREAS)) {
    for (const code of ["de", "ja"] as const) {
      it(`${code} has exactly the keys of the English ${area} texts`, () => {
        assert.deepEqual(paths(languages[code]), paths(languages.en));
      });
    }
  }

  it("gives no key to two areas", () => {
    const seen = new Map<string, string>();
    for (const [area, languages] of Object.entries(AREAS)) {
      for (const path of paths(languages.en)) {
        assert.equal(seen.get(path), undefined, `${path} is in ${seen.get(path)} and ${area}`);
        seen.set(path, area);
      }
    }
  });
});
