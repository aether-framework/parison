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
 * The Japanese texts of the shell, composed from one file per area.
 *
 * @packageDocumentation
 */

import type { Catalog } from "../catalog.ts";
import { common } from "./common.ts";
import { account } from "./account.ts";
import { admin } from "./admin.ts";
import { explorer } from "./explorer.ts";
import { frame } from "./frame.ts";
import { start } from "./start.ts";
import { notices } from "./notices.ts";
import { places } from "./places.ts";
import { dialogs } from "./dialogs.ts";
import { shortcuts } from "./shortcuts.ts";
import { organizations } from "./organizations.ts";
import { security } from "./security.ts";
import { providers } from "./providers.ts";
import { securityLog } from "./securityLog.ts";
import { onboarding } from "./onboarding.ts";
import { news } from "./news.ts";
import { demo } from "./demo.ts";
import { folders } from "./folders.ts";
import { files } from "./files.ts";
import { templates } from "./templates.ts";
import { importFiles } from "./importFiles.ts";
import { problems } from "./problems.ts";
import { permissions } from "./permissions.ts";
import { agents } from "./agents.ts";
import { suggestions } from "./suggestions.ts";
import { attention } from "./attention.ts";
import { legal } from "./legal.ts";

/**
 * The Japanese catalog.
 *
 * @remarks
 * Japanese has no plural forms; i18next uses the `_other` key for every count, so `_one` only exists to match the
 * shape of the English catalog.
 */
export const ja: Catalog = {
  ...common,
  ...account,
  ...admin,
  ...explorer,
  ...frame,
  ...start,
  ...notices,
  ...places,
  ...dialogs,
  ...shortcuts,
  ...organizations,
  ...security,
  ...providers,
  ...securityLog,
  ...onboarding,
  ...news,
  ...demo,
  ...folders,
  ...files,
  ...templates,
  ...importFiles,
  ...problems,
  ...permissions,
  ...agents,
  ...suggestions,
  ...attention,
  ...legal,
  editor: {
    ...explorer.editor,
    ...frame.editor,
    ...start.editor,
    ...dialogs.editor,
  },
};
