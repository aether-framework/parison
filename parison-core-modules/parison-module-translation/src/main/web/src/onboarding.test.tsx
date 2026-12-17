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
 * Tests of the Translation module's part of onboarding with the shell's real rules, against the SDK's fake host.
 *
 * @remarks
 * Translation asks no question of its own: what it needs follows from the activities a person chooses and the
 * shell's language step. The activities and queues come from `work.json`, which the server's declaration writes, so
 * the test runs on what the server really says; both files are read as text through Vite.
 *
 * @packageDocumentation
 */

import { renderOnboarding, type OnboardingTestActivity, type OnboardingTestModule } from "@parison/module-sdk/testing";
import { describe, expect, test } from "vitest";

import { defaultList } from "./editor/work/queues.ts";
import definition from "./index.ts";
import { parseTable } from "./table.ts";
import TABLE_JSON from "../../../test/resources/contract/table.json?raw";
import WORK_JSON from "../../../test/resources/contract/work.json?raw";

/** The parts of `work.json` this test reads. */
interface Declaration {
  /** The work queues of the table type, in display order. */
  readonly queues: readonly { readonly id: string; readonly activities: readonly string[]; readonly exclusive?: boolean }[];
  /** The module's activities as the server describes them. */
  readonly activities: readonly OnboardingTestActivity[];
  /** The names of the module's illustrations. */
  readonly illustrations: readonly string[];
}

/** The server's declaration of the module's activities, queues and illustrations, from `work.json`. */
const DECLARED = JSON.parse(WORK_JSON) as Declaration;

/**
 * Reads the golden table the server's codec writes, `table.json`.
 *
 * @returns a fresh copy of the table
 */
function goldenTable(): ReturnType<typeof parseTable> {
  return parseTable(JSON.parse(TABLE_JSON));
}

/** Translation as the server declares it to the shell. */
const TRANSLATION: OnboardingTestModule = {
  definition,
  activities: DECLARED.activities,
  illustrations: DECLARED.illustrations,
  documents: [{ name: "table", queues: DECLARED.queues }],
};

/** A project written in English and translated into German, Japanese and Brazilian Portuguese. */
const LANGUAGES = { source: "en", languages: ["en", "de", "ja", "pt-BR"] };

describe("Translation in onboarding", () => {
  test("offers its three activities, each with its picture, and contributes nothing else", async () => {
    const run = await renderOnboarding({ modules: [TRANSLATION], projectLanguages: LANGUAGES });

    expect(run.activityStep.modules).toEqual([{ module: "core.translation", activities: DECLARED.activities }]);
    expect(DECLARED.activities.map((activity) => [activity.id, activity.illustration])).toEqual([
      ["translate", "translate"],
      ["review", "review"],
      ["write-source", "write-source"],
    ]);
    run.choose(["core.translation:translate", "core.translation:review", "core.translation:write-source"]);
    expect(await run.questions()).toEqual([]);
    expect(run.skipped).toEqual([]);
  });

  test("a translator is asked which language, and the table opens on what is left to translate", async () => {
    const run = await renderOnboarding({ modules: [TRANSLATION], projectLanguages: LANGUAGES });

    run.choose(["core.translation:translate"]);

    expect(run.language).toEqual({ kind: "ask", options: ["de", "ja", "pt-BR"], proposed: null });
    expect(run.steps.map((step) => step.kind)).toContain("language");
    run.chooseLanguage("ja");
    const result = await run.finish();

    expect(result.language).toBe("ja");
    expect(result.setup.openAreas).toEqual([{ module: "core.translation", type: "table" }]);
    expect(result.setup.queues.filter((queue) => queue.chosen).map((queue) => queue.queue)).toEqual(["to-translate", "outdated", "problems"]);
    expect(result.setup.hidden.map((queue) => queue.queue)).toEqual(["without-note"]);
    expect(defaultList(goldenTable(), "ja", ["translate"])).toBe("to-translate");
  });

  test("a writer is not asked for a language: the source is theirs", async () => {
    const run = await renderOnboarding({ modules: [TRANSLATION], projectLanguages: LANGUAGES });

    run.choose(["core.translation:write-source"]);

    expect(run.language).toEqual({ kind: "answered", language: "en", by: "source" });
    expect(run.steps.map((step) => step.kind)).not.toContain("language");
    const result = await run.finish();

    expect(result.language).toBe("en");
    expect(result.setup.needsLanguage).toBe(false);
    expect(result.setup.queues.filter((queue) => queue.chosen).map((queue) => queue.queue)).toEqual([
      "to-write",
      "made-outdated",
      "without-note",
      "source-problems",
    ]);
  });

  test("a reviewer lands on the review queue, not on what is left to translate", async () => {
    const run = await renderOnboarding({ modules: [TRANSLATION], projectLanguages: LANGUAGES, suggestion: { activities: ["core.translation:review"], language: "ja" } });

    expect(run.chosen).toEqual(["core.translation:review"]);
    expect(run.language).toEqual({ kind: "answered", language: "ja", by: "suggestion" });
    const result = await run.finish();

    expect(result.setup.queues[0]).toEqual({ module: "core.translation", type: "table", queue: "needs-review", chosen: true });
    const table = goldenTable();
    expect(defaultList(table, "ja", ["review"])).toBe("needs-review");
    expect(defaultList(table, "ja", null)).toBe("to-translate");
  });

  test("a viewer of a project in several languages is asked only for the language to read", async () => {
    const run = await renderOnboarding({ modules: [TRANSLATION], projectLanguages: LANGUAGES, role: "VIEWER" });

    expect(run.activityStep.modules).toEqual([]);
    expect(run.language.kind).toBe("ask");
    expect(await run.questions()).toEqual([]);
  });
});
