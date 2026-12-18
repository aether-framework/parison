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
 * Test support for module UIs: an in-memory host, rendering a view or a contribution against it, the seeds of
 * seeded tests, time limits that only a hanging test reaches, and seeded chaos for a document whose texts live in another one.
 *
 * @remarks
 * {@link createFakeHost}, {@link seedShare}, {@link patience} and {@link createProjectChaos} need nothing but Node. {@link renderView}, {@link renderContribution} and {@link renderDemo} need a DOM test runner and the optional peer
 * dependencies `@testing-library/react`, `@testing-library/dom` and `@testing-library/user-event`.
 *
 * @packageDocumentation
 */

export type {
  FakeAssets,
  FakeAssetSeed,
  FakeAssetUpload,
  FakeClock,
  FakeCommenter,
  FakeComments,
  FakeSuggestions,
  FakeDocumentSeed,
  FakeExtensionAnswer,
  FakeHistorySeed,
  FakeHost,
  FakeHostOptions,
  FakeLive,
  FakeLiveOp,
  FakeLivePeer,
  FakeLivePersonSeed,
  FakePeerOptions,
  FakePerson,
  FakeModule,
  FakeModuleSeed,
  FakeModuleState,
  FakeObjectSearch,
  FakeOperation,
  FakePartSave,
  FakeActionAnswer,
  FakeReferenceAnswer,
  FakeSave,
  FakeServer,
  RenderComponentOptions,
  RenderContributionOptions,
  RenderContributionResult,
  RenderProject,
  RenderViewOptions,
  RenderViewResult,
  ScriptedProblem,
  ViewTestDocument,
} from "../contracts/testing.ts";
export type { ContributionFailure, DocumentReview, HostActivity, RefusedContribution } from "../contracts/host.ts";
export { DOCUMENT_TIMING } from "../contracts/protocol.ts";
export type {
  DocumentRead,
  DocumentSummaryView,
  DocumentTiming,
  ProblemKind,
  ProgressFacetView,
  UserReferenceView,
} from "../contracts/protocol.ts";

export { continueTab, createFakeHost, fakeHostBridge } from "./fakeHost.ts";
export { createFakeBrowser } from "./fakeBrowser.ts";
export type { FakeBrowser, FakeTab } from "./fakeBrowser.ts";
export { playPersonChanges } from "./personChanges.ts";
export type { PersonChangesOptions, PersonSender } from "./personChanges.ts";
export { fakeService } from "./fakeService.ts";
export { renderContribution } from "./renderContribution.ts";
export { renderOnboarding } from "./renderOnboarding.ts";
export type {
  OnboardingResult,
  OnboardingRun,
  OnboardingTestActivity,
  OnboardingTestModule,
  RenderOnboardingOptions,
  SetupOutcome,
  ShownQuestion,
} from "./renderOnboarding.ts";
export { renderView } from "./renderView.ts";
export { renderDemo } from "./renderDemo.ts";
export type { DemoRun, RenderDemoOptions } from "./renderDemo.ts";
export { createProjectChaos } from "./projectChaos/projectChaos.ts";
export { createTextOutbox } from "./projectChaos/texts.ts";
export type {
  ChaosRandom,
  ProjectChaos,
  ProjectChaosFailure,
  ProjectChaosOptions,
  ProjectChaosResult,
  ProjectChaosRule,
  ProjectChaosStats,
  ProjectChaosStep,
} from "./projectChaos/contract.ts";
export type { ChaosTextAnswer, ChaosTextLink, ChaosTextOutbox, ChaosTextRow, ChaosWaitingText } from "./projectChaos/texts.ts";
export { patience } from "./patience.ts";
export { seedRange, seedRun, seedShare, seedsTitle } from "./seeds.ts";
export {
  cellsSuggestionFixture,
  documentSuggestionFixture,
  objectSuggestionFixture,
  pathSuggestionFixture,
  SUGGESTION_FIXTURE_AGENT,
  staleFixture,
} from "./suggestionFixtures.ts";
export type { CellsFixtureOptions, ObjectFixtureOptions, SuggestionFixtureOverrides } from "./suggestionFixtures.ts";
export type { SeedRun } from "./seeds.ts";
