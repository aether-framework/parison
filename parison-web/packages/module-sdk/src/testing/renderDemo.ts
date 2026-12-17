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
 * Renders a module's live demo against the demo host and plays its script as the shell does, so a module's test can
 * show that every target exists and the demo ends in the state it promises.
 *
 * @packageDocumentation
 */

import type { RenderResult } from "@testing-library/react";
import { createElement, type ComponentType } from "react";

import type { ThemeState, UiLanguage } from "../contracts/context.ts";
import type { ModuleUiDefinition } from "../contracts/module.ts";
import type { FakeHost } from "../contracts/testing.ts";
import type { DemoContribution, DemoStep } from "../define/demo.ts";
import { checkDemo, playDemo, type DemoOutcome, type DemoPointer } from "../host/demo.ts";
import { createDemoHost } from "../host/demoStage.ts";

/**
 * The options of {@link renderDemo}.
 */
export interface RenderDemoOptions {
  /**
   * The interface language, in which the script's names and texts are read.
   *
   * @defaultValue `en`
   */
  readonly language?: UiLanguage;
  /**
   * The theme.
   *
   * @defaultValue light
   */
  readonly theme?: Partial<ThemeState>;
}

/**
 * A rendered demo, before or after its script played.
 */
export interface DemoRun extends RenderResult {
  /** The demo's in-memory host: its server shows what the demo changed, and nothing else was reached. */
  readonly host: FakeHost;
  /** The demo as the module contributes it. */
  readonly demo: DemoContribution;
  /** Every place the pointer was drawn, in order. */
  readonly pointer: readonly DemoPointer[];
  /**
   * Plays the script, every step against the real elements, as the shell plays it; time passes on the host's clock,
   * not the wall clock, so the test does not wait.
   *
   * @param mode - `play` for the whole script, `still` for the steps up to the still frame
   * @returns a promise of the outcome
   * @throws DemoError if a target cannot be found or a step cannot be carried out, naming the step
   * @defaultValue `play`
   */
  play(mode?: "play" | "still"): Promise<DemoOutcome>;
  /**
   * Returns the content of the demo's document now, or `undefined` for a demo without one.
   *
   * @returns the content
   */
  content(): unknown;
}

/**
 * Renders one of a module's live demos with Testing Library, against the demo host the shell gives it.
 *
 * @remarks
 * Needs a DOM test runner and the optional Testing Library peer dependencies, like `renderView`. The demo is found
 * among the module's contributions to `shell/demo@1` by its id and checked with the shell's rules first. Its component
 * renders in the host's providers exactly as in the shell, but neither scaled nor inert, so Testing Library's queries
 * see it; `play` then dispatches the script's events to the real elements. A target named by role and name is
 * looked up in `language`, so running the test in each of the module's languages shows the names follow its
 * translations.
 *
 * @example
 * ```ts
 * const run = await renderDemo(npc, "link-speaker", { language: "de" });
 * await run.play();
 * expect(run.queryByText("Kein Sprecher")).toBeNull();
 * expect(run.content()).toMatchObject({ characters: [{ speaker: "BRAM" }] });
 * ```
 *
 * @param module - the module's UI definition
 * @param id - the demo's id
 * @param options - the language and the theme
 * @returns a promise of the rendered demo, once its component is on screen
 * @throws Error if the module contributes no such demo or the demo breaks a rule; the rule is in the message
 */
export async function renderDemo(module: ModuleUiDefinition, id: string, options: RenderDemoOptions = {}): Promise<DemoRun> {
  const contribution = (module.contributions ?? []).find((candidate) => candidate.slot === "shell/demo@1" && candidate.id === id);
  if (contribution === undefined) {
    throw new Error(`renderDemo: ${module.id} contributes no demo "${id}" to shell/demo@1.`);
  }
  const problems = checkDemo(contribution.value);
  if (problems.length > 0) {
    throw new Error(`renderDemo: the demo ${module.id}:${id} breaks the shell's rules: ${problems.join("; ")}`);
  }
  const value = contribution.value as DemoContribution;
  const testingLibrary = await import("@testing-library/react");
  const language = options.language ?? "en";
  const run = createDemoHost({ module, id, demo: value, language, ...(options.theme === undefined ? {} : { theme: options.theme }) });
  const component: ComponentType = await value.load();
  const size = value.size ?? { width: 720, height: 450 };
  const frame = createElement("div", { "data-demo-frame": "", style: { width: size.width, height: size.height } }, run.stage(createElement(component)));
  const result = testingLibrary.render(frame);
  await testingLibrary.act(async () => {
    await run.advance(0);
  });
  const pointer: DemoPointer[] = [];
  const root = result.container.firstElementChild as HTMLElement;
  const steps: readonly DemoStep[] = value.steps;
  return Object.assign(result, {
    host: run.host,
    demo: value,
    pointer,
    play: async (mode: "play" | "still" = "play"): Promise<DemoOutcome> => {
      let outcome: DemoOutcome = { status: "stopped" };
      await testingLibrary.act(async () => {
        outcome = await playDemo({
          root,
          steps,
          read: run.read,
          mode,
          onPointer: (at) => pointer.push(at),
          signal: new AbortController().signal,
          wait: async (millis) => {
            await run.advance(millis);
            await new Promise<void>((resolve) => setTimeout(resolve, 0));
          },
        });
      });
      return outcome;
    },
    content: (): unknown => run.content(),
  });
}

