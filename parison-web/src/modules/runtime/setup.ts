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
 * The person's setup in a project, derived the same way for every module from what they chose.
 *
 * @remarks
 * The rules live in the SDK's shell entry, so the onboarding preview, the frame and the module test kit's
 * `renderOnboarding` derive the same setup; this file keeps the shell's import path.
 *
 * @packageDocumentation
 */

export { deriveSetup, hiddenQueues } from "@parison/module-sdk/host";
export type { Setup, SetupArea, SetupModule, SetupProfile, SetupQueue } from "@parison/module-sdk/host";
