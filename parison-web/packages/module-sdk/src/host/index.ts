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
 * The shell's side of the SDK: the bridge contract, the document store registry, the provider, the view scope and the
 * document protocol.
 *
 * @remarks
 * Internal to Parison. Only the shell imports this entry point; a module bundle that imports it fails to build, and
 * the import map does not resolve it.
 *
 * @packageDocumentation
 */

export type {
  BackupOffer,
  DocumentCloseOptions,
  DocumentOwnership,
  DocumentReview,
  DocumentStore,
  DocumentStoreRegistry,
  DocumentStoreSnapshot,
  PartsSaveSource,
  HostActivity,
  HostBridge,
  HostChannel,
  HostClock,
  HostLockOptions,
  HostLocks,
  HostProviderProps,
  ContributionFailure,
  ContributionRefusalReason,
  RefusedContribution,
  RegistryModule,
  RegistryModuleState,
  SlotRegistry,
  SlotRegistryOptions,
  SlotRegistrySnapshot,
  SlotsProviderProps,
  ViewScopeProps,
} from "../contracts/host.ts";
export type { ModulePresence, ResolvedContribution, SlotDefinition } from "../contracts/slots.ts";
export { clearPartBackups, clearSavedWrites, PART_BACKUP_KEY_PREFIX } from "../document/parts/parts.ts";
export { unsentLiveWork } from "../grid/unsent.ts";
export {
  BACKUP_KEY_PREFIX,
  DOCUMENT_CHANNEL,
  DOCUMENT_TIMING,
  PROBLEM_TYPE_PREFIX,
  PROBLEM_TYPES,
  WRITE_REFUSED_TYPE,
} from "../contracts/protocol.ts";
export type {
  BackupReason,
  DocumentBackup,
  DocumentChannelMessage,
  DocumentRead,
  DocumentSummaryView,
  DocumentTiming,
  MigrationRequest,
  MigrationResponse,
  MigrationResult,
  ProblemDocument,
  ProblemKind,
  ProblemResult,
  ProgressFacetView,
  ReadResult,
  RefusedChangeView,
  SaveContentRequest,
  SaveResult,
  ServerProblemKind,
  UsedLayerView,
  UserReferenceView,
} from "../contracts/protocol.ts";
export { HEAD_CONFLICT, isPartKey, OBJECT_DISPLAY_PROPERTIES, OBJECT_SEARCH_LIMITS, PART_LIMITS, partKind } from "../contracts/parts.ts";
export type {
  ObjectSearchAnswer,
  ObjectSearchLimits,
  ObjectSearchOutcome,
  ObjectSearchRequest,
  ObjectSearchResult,
  PartChange,
  PartChanges,
  PartIndex,
  PartIndexEntry,
  PartIndexPage,
  PartIndexResult,
  PartLimits,
  PartRead,
  PartsRead,
  PartsReadRequest,
  PartsReadResult,
  PartsRestoreRequest,
  PartsSaved,
  PartsSaveResult,
  SavedPart,
} from "../contracts/parts.ts";
export {
  CONTRIBUTION_CONTRACTS,
  DEV_DESCRIPTOR_PATH,
  DEV_MODULES_FORMAT_VERSION,
  DEV_MODULES_PATH,
  moduleScopeClass,
  PROBE_EXPORT,
} from "../contracts/bundle.ts";
export type {
  ContributionContracts,
  DevModuleDescriptor,
  DevModuleOverride,
  DevModuleOverrides,
  ModuleUiInfo,
  ParisonProbe,
} from "../contracts/bundle.ts";

export { createDocumentStoreRegistry } from "./documents.ts";
export { activeHistorySource, historyToUse } from "../document/store/historySource.ts";
export { createLiveChannel, LIVE_PROTOCOL, LIVE_SESSION_ENDED, LIVE_TIMING, liveUrl } from "./live.ts";
export type { LiveChannel, LiveChannelOptions, LiveSocket, LiveSocketEvents } from "./live.ts";
export type { LiveHost } from "../contracts/live.ts";
export { AssetError } from "../contracts/assets.ts";
export { clearAssetBitmaps } from "../assets/assetCache.ts";
export type {
  AssetBatchAnswer,
  AssetBatchItem,
  AssetErrorReason,
  AssetInfo,
  AssetList,
  AssetPreviewSize,
  AssetRef,
  AssetReplacement,
  AssetSizeChange,
  AssetSkipReason,
  AssetUser,
  AssetUsesAnswer,
  HostAssets,
  PickAssetOptions,
  ReplaceAssetOptions,
  UploadAssetOptions,
} from "../contracts/assets.ts";
export type { DescribedContribution } from "../contracts/extensions.ts";
export type { ReferenceUser, ReferenceUsesAnswer } from "../contracts/references.ts";
export type { AttachedImage, CommentTextRequest, CommentThreadData, CommentThreadsData, HostComments, NewCommentRequest } from "../contracts/comments.ts";
export type { LiveCommentChange } from "../contracts/live.ts";
export {
  isLegalAgreementRequired,
  LEGAL_AGREEMENT_REQUIRED_TYPE,
  LEGAL_DRAFT_STALE_TYPE,
  LEGAL_PUBLISH_INVALID_TYPE,
  LEGAL_STALE_TYPE,
  problemFromResponse,
  problemKindOf,
  retryAfterMs,
} from "./problems.ts";
export { createPersonGate, OTHER_PERSON_TYPE } from "./personGate.ts";
export type { PersonGate, PersonGateOptions } from "./personGate.ts";
export { forgetPersonalEntries, openPersonalStorage, waitingPersonalKeys } from "./personalStorage.ts";
export type { HostPerson, PersonalStorageOptions, PersonPresence } from "../contracts/person.ts";
export { HostProvider } from "./provider.ts";
export { PlaceScope } from "../define/places.ts";
export type { PlaceContextValue, PlaceScopeProps } from "../define/places.ts";
export { ViewScope } from "./scope.ts";
export { CONTRIBUTION_CIRCUIT, createSlotRegistry, SHELL_SLOTS, SlotsProvider } from "./slots.ts";
export { deriveSetup, hiddenQueues } from "./setup.ts";
export { checkDemo, DemoError, demoMillis, demoName, demoRole, findDemoTarget, guardDemoScrolling, playDemo } from "./demo.ts";
export type { DemoOutcome, DemoPlayOptions, DemoPointer } from "./demo.ts";
export { createDemoHost } from "./demoStage.ts";
export type { DemoHost, DemoHostOptions } from "./demoStage.ts";
export type { Setup, SetupArea, SetupModule, SetupProfile, SetupQueue } from "./setup.ts";
export {
  activityStep,
  checkOnboardingContribution,
  combinedActivities,
  languageStep,
  moduleSteps,
  onboardingKnown,
  onboardingSteps,
  pinnedPreferences,
  playingScene,
} from "./onboarding.ts";
export type {
  OnboardingActivityFacts,
  OnboardingActivityStep,
  OnboardingEntry,
  OnboardingLanguageDecision,
  OnboardingLanguageInput,
  OnboardingModuleFacts,
  OnboardingModuleInput,
  OnboardingModulePlan,
  OnboardingPreselectionSource,
  OnboardingStart,
  OnboardingStepKind,
  PlannedModuleStep,
  PlannedQuestion,
  SkippedContribution,
} from "./onboarding.ts";
