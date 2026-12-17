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
 * Tests of Translation's live demos with the shell's own player rules, against the demo host: every target is found
 * in each language, and each demo ends in the state its activity promises.
 *
 * @packageDocumentation
 */

import { renderDemo } from "@parison/module-sdk/testing";
import { describe, expect, test } from "vitest";

import { DEMOS } from "./demo.ts";
import definition from "./index.ts";
import { isApproved, type TranslationTable } from "./table.ts";

/**
 * Returns the texts of one string of a demo's table.
 *
 * @param content - the table
 * @param key - the string's key
 * @returns its texts
 */
function textsOf(content: unknown, key: string): TranslationTable["entries"][number]["texts"] {
  const found = (content as TranslationTable).entries.find((each) => each.key === key);
  if (found === undefined) {
    throw new Error(`no string ${key}`);
  }
  return found.texts;
}

describe("Translation's live demos", () => {
  for (const language of ["en", "de", "ja"]) {
    test(`translate fills the empty German cell of the gate in the real table (${language})`, async () => {
      const run = await renderDemo(definition, DEMOS.translate, { language });
      expect(textsOf(run.content(), "harbor.gate")["de"]).toBeUndefined();

      expect((await run.play()).status).toBe("done");

      expect(textsOf(run.content(), "harbor.gate")["de"]?.text).toBe("Öffne das Tor.");
      expect(run.getAllByText("Öffne das Tor.").length).toBeGreaterThan(0);
    });

    test(`review approves the waiting suggestion (${language})`, async () => {
      const run = await renderDemo(definition, DEMOS.review, { language });
      const before = textsOf(run.content(), "harbor.gate")["de"];
      expect(before === undefined ? true : isApproved(before)).toBe(false);

      expect((await run.play()).status).toBe("done");

      const after = textsOf(run.content(), "harbor.gate")["de"];
      expect(after !== undefined && isApproved(after)).toBe(true);
    });

    test(`write the source fills the bell's empty source cell (${language})`, async () => {
      const run = await renderDemo(definition, DEMOS.writeSource, { language });

      expect((await run.play()).status).toBe("done");

      expect(textsOf(run.content(), "harbor.bell")["en"]?.text).toBe("Ring the bell twice.");
    });
  }

  test("every demo leaves the demo host's server as it was seeded: one table, nothing else", async () => {
    for (const id of Object.values(DEMOS)) {
      const run = await renderDemo(definition, id);
      await run.play();
      expect(run.host.server.list().map((summary) => summary.name)).toEqual(["Harbor"]);
      run.unmount();
    }
  });
});
