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
 * The browser UI of the Translation module: the entry of its bundle, which the Parison shell loads.
 *
 * @remarks
 * The module offers one document view, the editor of translation tables. Its code is loaded when a table is first
 * opened, so the entry stays small.
 *
 * It opens three slots to other modules: `core.translation/context@1`, blocks shown in the context of the string a
 * person translates, `core.translation/columns@1`, columns shown in the grid after the languages, and
 * `core.translation/speaker-field@1`, documents offered as the speaker of a line. Their types are
 * published from `api.ts` as `@parison-api/core.translation`. It provides two components to modules whose documents own
 * texts: `core.translation/owned-field@1`, the field a person types a line in, and `core.translation/owned-texts@1`,
 * which sends what was typed and asks about lines someone else deleted meanwhile. It contributes a live demo of each activity to the
 * shell's `shell/demo@1`: translating a cell, approving a suggestion and writing a source text, in the real editor. It
 * provides one service to other modules, `core.translation/strings@1`, whose type is published with the slots.
 *
 * @packageDocumentation
 */

import { defineModule, defineProvidedComponent, defineService, defineSlot, provideComponent } from "@parison/module-sdk";
import type { DocumentViewDefinition, ServiceDefinition, ViewComponent } from "@parison/module-sdk";

import { reviewDemo, translateDemo, writeSourceDemo } from "./demo.ts";
import { MODULE_ID, TABLE } from "./editor/document.ts";
import { messages } from "./messages.ts";
import type { TranslationTable } from "./table.ts";

/**
 * The editor of translation tables, as a view definition; tests render it with `renderView`.
 */
export const tableEditor: DocumentViewDefinition<TranslationTable> = {
  id: "table-editor",
  documentType: TABLE,
  load: async (): Promise<ViewComponent> => (await import("./editor/TableEditor.tsx")).TableEditor,
};

/**
 * The service `core.translation/strings@1`: the strings of the tables the person may see, for other modules' views.
 *
 * @remarks
 * Its answers are computed by `strings.ts`, loaded when another module first asks, so the entry stays small.
 */
export const stringsService: ServiceDefinition<"core.translation/strings@1"> = defineService("core.translation/strings@1", {
  version: "1.1",
  create: (context) => ({
    ofDocument: async (document) => (await import("./strings.ts")).stringsOfDocument(await context.documents(TABLE), document),
    find: async (key) => (await import("./strings.ts")).findStrings(await context.documents(TABLE), key),
    string: async (table, entry) => (await import("./strings.ts")).stringOf(await context.documents(TABLE), table, entry),
    subscribe: (listener) => context.subscribe(listener),
  }),
});

/**
 * The definition of the module's UI.
 */
export default defineModule({
  id: MODULE_ID,
  messages,
  views: [tableEditor as DocumentViewDefinition<unknown>],
  slots: [
    defineSlot("core.translation/context@1"),
    defineSlot("core.translation/columns@1"),
    defineSlot("core.translation/speaker-field@1"),
    defineProvidedComponent("core.translation/owned-texts@1"),
    defineProvidedComponent("core.translation/owned-field@1"),
  ],
  contributions: [
    translateDemo,
    reviewDemo,
    writeSourceDemo,
    provideComponent("core.translation/owned-texts@1", async () => (await import("./owned/OwnedTexts.tsx")).OwnedTexts),
    provideComponent("core.translation/owned-field@1", async () => (await import("./owned/OwnedField.tsx")).OwnedField),
  ],
  services: [stringsService],
});
