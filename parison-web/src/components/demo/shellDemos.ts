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
 * Parison's own live demos, which its release notes name: written to the same contract as a module's contribution to
 * `shell/demo@1`, and played by the same player.
 *
 * @packageDocumentation
 */

import { demo, type DemoContribution } from "@parison/module-sdk";

/**
 * Parison's live demos by name, the names its release notes give with `demo(name)`.
 *
 * @remarks
 * Each renders one of Parison's real screens against demo data: a screen that reads the server does so inside a
 * resource sandbox seeded with that data, so nothing is fetched and nothing is written. Texts named by key are keys
 * of Parison's own catalog, read in the person's language as the screen reads them.
 */
export const SHELL_DEMOS: Readonly<Record<string, DemoContribution>> = Object.freeze({
  // Your account: the pointer presses the real "Add a passkey", and the real naming step opens.
  "add-passkey": Object.freeze({
    load: async () => (await import("./AddPasskeyDemo.tsx")).AddPasskeyDemo,
    size: { width: 640, height: 400 },
    steps: [
      demo.pointTo(demo.role("button", "accountSecurity.passkeyAdd")),
      demo.click(),
      demo.hold(400),
      demo.pointTo(demo.role("button", "accountSecurity.passkeyCreate")),
      demo.still(),
      demo.hold(1800),
    ],
  }),
  // Onboarding: the real activity cards, two of them chosen.
  "choose-activities": Object.freeze({
    load: async () => (await import("./ChooseActivitiesDemo.tsx")).ChooseActivitiesDemo,
    size: { width: 520, height: 325 },
    steps: [
      demo.pointTo(demo.role("checkbox", "demo.translate")),
      demo.click(),
      demo.hold(300),
      demo.pointTo(demo.role("checkbox", "demo.review")),
      demo.click(),
      demo.still(),
      demo.hold(1600),
    ],
  }),
  // Creating a project: the real cards of what the game holds, two of them chosen.
  "first-project": Object.freeze({
    load: async () => (await import("./FirstProjectDemo.tsx")).FirstProjectDemo,
    size: { width: 520, height: 325 },
    steps: [
      demo.pointTo(demo.role("checkbox", "demo.dialogue")),
      demo.click(),
      demo.hold(300),
      demo.pointTo(demo.role("checkbox", "demo.texts")),
      demo.click(),
      demo.still(),
      demo.hold(1600),
    ],
  }),
});
