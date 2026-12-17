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
 * The Parison module SDK: everything a module's editor needs to plug into the Parison shell.
 *
 * @remarks
 * A module UI is an ES module bundle inside the module's jar. Its entry's default export is a {@link defineModule}
 * result that lists the module's document views; each view is a React component that reads and changes its document
 * through {@link useDocument} and learns about its surroundings through the context hooks. The shell provides React,
 * this SDK and `@parison/ui` at run time, so a bundle carries only the module's own code.
 *
 * The exports come in the order a module author meets them, and the reference groups them the same way:
 *
 * - Define: {@link defineModule}, {@link documentType}, {@link stableId}, {@link isStableId}; places, demos and
 *   onboarding pages a module contributes to the shell.
 * - Context: {@link useEditorContext}, {@link useCurrentUser}, {@link usePermissions}, {@link usePermissionsNow},
 *   {@link useLanguage}, {@link useTheme}; {@link defineMessages} for the module's texts; {@link definePreferences},
 *   {@link preference}, {@link usePreference}; {@link useViewState}; {@link useHostClock}; {@link usePerson},
 *   {@link takeOverEntries}.
 * - Document: {@link useDocument}; a module's own documents from anywhere in it: {@link useModuleDocuments},
 *   {@link useModuleDocument}; a document stored in parts, loaded and saved part by part: {@link useDocumentParts},
 *   {@link useModuleParts}.
 * - Contributions: {@link defineSlot}, {@link contribute}, {@link useSlot}, {@link ContributionOutlet},
 *   {@link useContributionT}, {@link useModule}; {@link defineService} to provide a service, {@link useService} to
 *   use another module's, {@link ServiceTypes} for their types; {@link provideComponent} for a component other
 *   modules embed.
 * - Assets: {@link useAsset}, {@link useAssetActions}, {@link useAssetBitmap}, {@link useReferenceUses},
 *   {@link useLayerUses}.
 * - Collaboration: {@link usePresence} for who else is in the document and where, {@link useLiveStatus},
 *   {@link useLiveStream} for the ordered operations of the document, {@link useComments}.
 * - Work: {@link useWorkingLanguage}, {@link useProjectWork}, {@link languageProgress}, {@link facetOf},
 *   {@link useViewIntent}, {@link useResumePoint}, {@link openDocument}, {@link useProjectLanguages},
 *   {@link languageDifference}.
 * - Shell: {@link useToast}, {@link useConfirm}, {@link useShortcuts}, {@link usePortalContainer}.
 * - Grid: {@link useGrid}, {@link useObjectSet}, {@link useObjectSearch} for layered cell and object documents.
 * - History: {@link useDocumentHistory}, {@link useLastChanges}, {@link restoreRevision}.
 *
 * Tests use `@parison/module-sdk/testing`, builds use `@parison/module-sdk/vite`.
 *
 * Each entry of the package's `exports` names the `parison-source` condition first, pointing at the TypeScript
 * sources. Inside the repository `tsc`, Vite, Vitest and `node --test` set that condition, so the shell, the modules
 * and the tests read these sources directly, without building the package first; a module built outside the
 * repository does not set it and gets the built files and their declarations.
 *
 * @categoryDescription Define
 * The module itself: its definition, its document types and views, stable ids, and the places, demos and onboarding
 * pages it adds to the shell.
 *
 * @categoryDescription Context
 * What a view learns about its surroundings: the person, their permissions, language and theme, the module's texts,
 * preferences, view state and the host's clock.
 *
 * @categoryDescription Document
 * Reading and changing documents: the open document, a module's other documents, and documents stored in parts.
 *
 * @categoryDescription Contributions
 * How modules extend each other: slots and contributions, services, and components one module provides for others
 * to embed.
 *
 * @categoryDescription Assets
 * Files a document uses, such as images and sounds, and who refers to what.
 *
 * @categoryDescription Collaboration
 * Working together: presence, the live stream of a shared document, and comments.
 *
 * @categoryDescription Work
 * The work in a project: the language a person is focused on, the progress of every document, and where to go next.
 *
 * @categoryDescription Shell
 * What a view asks the shell for: toasts, confirmations, keyboard shortcuts and where overlays render.
 *
 * @categoryDescription Grid
 * Layered grid documents, such as maps: cells in chunks, objects, live strokes and the search over objects.
 *
 * @categoryDescription History
 * The history of a document: its revisions, the last changes, strokes, and restoring an earlier state.
 *
 * @categoryDescription Graph
 * A picture of connected things that a module derives from its documents: the model, its layouts, and the same in
 * words. Draw it with `GraphView` and `GraphList` of `@parison/ui`.
 *
 * @categoryDescription Fields
 * Fields a team defines without code: the schema, checking values against it without ever changing them, editing a
 * schema, and the registry of editors for custom field types. The form and the schema editor themselves are in
 * `@parison/ui`.
 *
 * @packageDocumentation
 */

// Define: the module, its ids, and the places, background work, demos and onboarding pages it adds to the shell.
export { defineModule, documentType } from "./define/define.ts";
export { isStableId, stableId } from "./define/ids.ts";
export { DOCUMENT_TYPE_NAME_PATTERN, ModuleDefinitionError, MODULE_ID_PATTERN, VIEW_ID_PATTERN } from "./contracts/module.ts";
export type { DocumentTypeRef, DocumentViewDefinition, ModuleUiDefinition, ViewComponent } from "./contracts/module.ts";
export { SDK_VERSION } from "./contracts/version.ts";
export { usePlaceContext } from "./define/places.ts";
export type { IconRef, PlaceContextValue, PlaceContribution } from "./define/places.ts";
export type { BackgroundContribution } from "./define/background.ts";
export { demo, DEMO_LIMITS, DEMO_STEP_MILLIS, demoDocument } from "./define/demo.ts";
export type {
  DemoAsset,
  DemoContribution,
  DemoDocument,
  DemoKey,
  DemoMarkerTarget,
  DemoRoleTarget,
  DemoStep,
  DemoTarget,
  DemoText,
  DemoViewDocument,
} from "./define/demo.ts";
export type {
  OnboardingBooleanInput,
  OnboardingChoiceInput,
  OnboardingCondition,
  OnboardingContribution,
  OnboardingDocumentsInput,
  OnboardingInput,
  OnboardingKnown,
  OnboardingMultipleChoiceInput,
  OnboardingOption,
  OnboardingOptions,
  OnboardingPage,
  OnboardingPageProps,
  OnboardingQuestion,
  OnboardingSetup,
  OnboardingSetupContext,
} from "./define/onboarding.ts";

// Context: the person, permissions, language and theme, the module's texts, preferences, view state and the clock.
export { useCurrentUser, useEditorContext, useLanguage, useTheme } from "./context/context.ts";
export { NO_HOST_CODE } from "./contracts/context.ts";
export type {
  CurrentUser,
  EditorContext,
  HostFormattedValue,
  MessageRef,
  MessageRefValue,
  Permissions,
  PreferenceControl,
  PreferenceDefinition,
  PreferenceRef,
  PreferenceScope,
  PreferenceValues,
  ProjectRole,
  ThemeState,
  UiLanguage,
} from "./contracts/context.ts";
export { usePermissions, usePermissionsNow } from "./context/permissions.ts";
export { defineMessages } from "./context/i18n.ts";
export type {
  Catalog,
  CatalogsByLanguage,
  DefineMessagesOptions,
  MessageCatalogs,
  MessageKey,
  MessageSource,
  Messages,
  MessageValues,
  PluralMessageKey,
  PluralMessageValues,
  PluralSuffix,
  TextMessageKey,
  Translate,
  Translated,
  TranslateIn,
} from "./contracts/messages.ts";
export {
  definePreferences,
  documentPreferenceScope,
  preference,
  PREFERENCE_KEY_PATTERN,
  readDocumentPreferenceScope,
  readPreference,
  SHELL_NAMESPACE,
  SHELL_PREFERENCES,
  usePreference,
} from "./context/preferences.ts";
export type { PreferenceOptions, PreferenceRefs } from "./context/preferences.ts";
export { useViewState } from "./context/viewState.ts";
export type { ViewStateSetter } from "./contracts/feedback.ts";
export { useHostClock } from "./context/clock.ts";
export type { HostClock } from "./contracts/host.ts";
export { takeOverEntries } from "./context/earlierEntries.ts";
export { usePerson } from "./context/person.ts";
export type { PersonalStorageOptions, PersonAtWork, PersonPresence } from "./contracts/person.ts";

// Document: the open document, a module's other documents, and documents stored in parts.
export { useDocument } from "./document/useDocument.ts";
export { useDraft, useDraftPlaces, useLeftDraft, useLeftPlaces } from "./document/useDraft.ts";
export type { FieldDraft } from "./document/useDraft.ts";
export { useKeptEntries } from "./document/keptEntries.ts";
export type { EntryList, KeptEntry, RemovedEntry } from "./contracts/keptEntries.ts";
export { useKeptItems } from "./document/keptItems.ts";
export type { KeptItem, KeptItemOptions } from "./contracts/keptItems.ts";
export type {
  ArrayMatch,
  ChangeOptions,
  ChangeOutcome,
  ContentContext,
  ContentProblem,
  DocumentConflict,
  DocumentHandle,
  DocumentHistory,
  DocumentOptions,
  JsonPath,
  JsonPathSegment,
  ReadOnlyReason,
  RecordingHistory,
  SaveState,
} from "./contracts/document.ts";
export type { UndoStep } from "./document/store/undo.ts";
export type { DocumentSummaryView, ProgressFacetView, ProgressState, UserReferenceView } from "./contracts/protocol.ts";
export { conflictsAt } from "./document/store/conflicts.ts";
export { useModuleDocument, useModuleDocuments } from "./document/moduleDocuments.ts";
export type { ModuleDocumentState, ModuleDocumentsView, ModuleDocumentView } from "./document/moduleDocuments.ts";
export { useDocumentParts } from "./document/useDocumentParts.ts";
export type { DocumentParts, DocumentPartsOptions, PartConflict, PartReplaced, PartsLayerKept, PartsSnapshot, PartsStatus } from "./document/useDocumentParts.ts";
export { useModuleParts } from "./document/moduleParts.ts";
export type { ModuleParts, ModulePartsRead } from "./document/moduleParts.ts";
export { HEAD_CONFLICT, isPartKey, OBJECT_DISPLAY_PROPERTIES, OBJECT_SEARCH_LIMITS, PART_LIMITS, partKind } from "./contracts/parts.ts";
export type { ObjectSearchLimits, PartLimits, PartRead, PartsRead, PartsReadRequest, PartsRestoreRequest } from "./contracts/parts.ts";

// Contributions: slots and contributions, services, and components provided for other modules to embed.
export { contribute, ContributionOutlet, defineSlot, useModule, useReportContributionFailure, useSlot } from "./contributions/slots.ts";
export { parseSlotId, SHELL_SLOT_OWNER, SLOT_ID_PATTERN, SLOT_NAME_PATTERN } from "./contracts/slots.ts";
export type {
  Contribution,
  ContributionOutletProps,
  ModulePresence,
  ResolvedContribution,
  SlotAddress,
  SlotComponent,
  SlotDefinition,
  SlotId,
  SlotTypes,
  SlotValue,
} from "./contracts/slots.ts";
export { useContributionT } from "./context/i18n.ts";
export type { ContributionTranslate } from "./context/i18n.ts";
export { useDescribedContributions } from "./contributions/extensions.ts";
export type { DescribedContribution, DescribedContributions } from "./contracts/extensions.ts";
export { defineService, useService } from "./contributions/services.ts";
export { HostProblemError, ServiceError } from "./contracts/services.ts";
export type { ServiceContext, ServiceDefinition, ServiceDocument, ServiceId, ServiceTypes, ServiceValue } from "./contracts/services.ts";
export { defineProvidedComponent, PROVIDED_CONTRIBUTION_ID, provideComponent, ProvidedOutlet } from "./contributions/provided.ts";
export type { ProvidedComponent, ProvidedOutletProps, ProvidedProps } from "./contributions/provided.ts";

// Assets: files a document uses, and who refers to what.
export { useAsset, useAssetActions, useAssetBitmap, useAssetBitmaps, useAssetsAvailable, useAssetSound, useAssetUses } from "./assets/assets.ts";
export type { AssetActions, AssetBitmapOptions } from "./assets/assets.ts";
export { AssetError } from "./contracts/assets.ts";
export type { Loadable } from "./contracts/loadable.ts";
export type {
  AssetBitmap,
  AssetBitmapFailure,
  AssetBitmaps,
  AssetBitmapState,
  AssetErrorReason,
  AssetInfo,
  AssetPreviewSize,
  AssetReader,
  AssetRef,
  AssetReplacement,
  AssetSizeChange,
  AssetSound,
  AssetState,
  AssetUser,
  AssetUses,
  PickAssetOptions,
  ReplaceAssetOptions,
  UploadAssetOptions,
} from "./contracts/assets.ts";
export { useLayerUses, useReferenceUses } from "./assets/references.ts";
export { LAYER_USES_MAX, REFERENCE_MAX_LENGTH } from "./contracts/references.ts";
export type { ReferenceUser, ReferenceUses, ReferenceUsesAnswer } from "./contracts/references.ts";

// Collaboration: presence, the live stream of a shared document, and comments.
export { useLiveStatus, useLiveStream, usePresence } from "./collaboration/live.ts";
export type { LiveStreamView, PresenceView } from "./collaboration/live.ts";
export type {
  LiveAck,
  LiveCommentChange,
  LiveJson,
  LiveOp,
  LivePerson,
  LiveSendOptions,
  LiveStatus,
  LiveStream,
  LiveStreamEvent,
  PresencePeer,
  PresenceState,
} from "./contracts/live.ts";
export type { AgentReference } from "./contracts/agents.ts";
export { useComments } from "./collaboration/comments.ts";
export type { CommentAnchorType, CommentsStatus, CommentsView, CommentThread, NewComment } from "./collaboration/comments.ts";
export { COMMENT_MAX_IMAGES, COMMENT_MAX_LENGTH } from "./contracts/comments.ts";
export type {
  AttachedImage,
  CommentEntry,
  CommentImage,
  CommentImageRef,
  CommentPerson,
  CommentTextRequest,
  CommentThreadData,
  CommentThreadsData,
  HostComments,
  NewCommentRequest,
  StoredAnchor,
} from "./contracts/comments.ts";

// Agents: how they are named, effective access per module and scope, and the suggestions agents leave for people to decide.
export { actorName } from "./collaboration/actors.ts";
export type { ActorNameOptions, NamedActor } from "./collaboration/actors.ts";
export { mayChange, useEffectiveAccess, useMayChange } from "./context/permissions.ts";
export { useSuggestions } from "./collaboration/suggestions.ts";
export type {
  AgentAction,
  EffectiveAccessView,
  MayChangeTarget,
  ModuleAccess,
  ModuleAccessView,
  UseEffectiveAccess,
  UseMayChange,
} from "./contracts/permissions.ts";
export type {
  CellsSuggestion,
  DocumentSuggestion,
  DocumentSuggestionAction,
  ObjectOpKind,
  ObjectSuggestion,
  PathSuggestion,
  Suggestion,
  SuggestionAcceptance,
  SuggestionCommon,
  SuggestionKind,
  SuggestionStatus,
  SuggestionsView,
  SuggestionsState,
  HostSuggestions,
  UseSuggestions,
} from "./contracts/suggestions.ts";

// Work: the language a person is focused on, the progress of every document, and where to go next.
export {
  facetOf,
  languageDifference,
  languageProgress,
  openDocument,
  openPlace,
  usePersonActivities,
  useProjectLanguages,
  useDocumentPlaces,
  useProjectWork,
  useResumePoint,
  useViewIntent,
  useWorkingLanguage,
} from "./work/work.ts";
export type { PersonActivitiesView, ProjectWorkView } from "./work/work.ts";
export type {
  LanguageDifference,
  PersonActivitiesState,
  ProjectLanguages,
  ProjectLanguagesState,
  ProjectWork,
  ProjectWorkStatus,
  ResumePoint,
  ShellPlace,
  ViewIntent,
  WorkingLanguage,
} from "./contracts/context.ts";

// Shell: toasts, confirmations, keyboard shortcuts and where overlays render.
export { useConfirm, useToast } from "./shell/feedback.ts";
export type { ConfirmRequest, Toast, ToastAction, ToastKind } from "./contracts/feedback.ts";
export { useShortcuts } from "./shell/shortcuts.ts";
export type { ViewShortcut, ViewShortcutGroup } from "./contracts/context.ts";
export { PortalContainerProvider, usePortalContainer } from "./shell/portal.ts";
export type { PortalContainerProviderProps } from "./shell/portal.ts";

// Grid: layered grid documents, their chunks and objects, live strokes and the search over objects.
export {
  useGrid,
  useLiveChanges,
  useLiveHistory,
  useLiveRefusals,
  useLiveResync,
  useLiveSteps,
  useCoveredPaintings,
  useObjectConflicts,
  useObjectEdits,
  useObjectReplaced,
  useObjectSet,
} from "./grid/hooks.ts";
export type {
  CoveredPainting,
  CoveredPaintings,
  GridCell,
  GridOptions,
  GridRegion,
  GridStroke,
  GridView,
  LiveLayerStatus,
  LiveObject,
  LiveRefusal,
  LiveStep,
  ObjectConflict,
  ObjectConflicts,
  ObjectEditRequest,
  ObjectReplaced,
  ObjectSetOptions,
  ObjectSetView,
  PaintedOverNotice,
} from "./grid/hooks.ts";
export { DECISION_TAG, strokeTagOf } from "./grid/model.ts";
export {
  decodeGridChunk,
  encodeGridChunk,
  GRID_CHUNK_CELLS,
  GRID_CHUNK_SIZE,
  gridChunkKey,
  isLayerId,
  OBJECT_BUCKET_SIZE,
  objectBucketKey,
} from "./grid/chunks.ts";
export { OBJECT_SEARCH_DEBOUNCE_MS, useObjectSearch } from "./grid/useObjectSearch.ts";
export type { ObjectSearchHit, ObjectSearchOptions, ObjectSearchView } from "./grid/useObjectSearch.ts";

// Graph: connected things derived from documents, their layouts, and the same in words.
export { layoutFlow } from "./graph/flow.ts";
export type { FlowOptions } from "./graph/flow.ts";
export { backEdges, describeGraph } from "./graph/links.ts";
export type { GraphConnection, GraphDescription } from "./graph/links.ts";
export type {
  GraphBox,
  GraphEdge,
  GraphFrame,
  GraphGroup,
  GraphKind,
  GraphLabel,
  GraphLayout,
  GraphMark,
  GraphMarks,
  GraphModel,
  GraphNode,
  GraphPoint,
  GraphRoute,
} from "./graph/model.ts";
export { layoutTimeline } from "./graph/timeline.ts";
export type { TimelineOptions } from "./graph/timeline.ts";

// History: revisions, the last changes, strokes, and restoring an earlier state.
export { HISTORY_BY_KEY, HISTORY_SINCE_KEY, historyIntent, historyIntentOf } from "./history/intent.ts";
export { historyPath, isWithinPath, leafChanges, parseHistoryPath } from "./history/paths.ts";
export { restoreRevision } from "./history/restore.ts";
export { useHistoryRetention } from "./history/retention.ts";
export { historyAgents, useDocumentHistory, useLastChanges } from "./history/useDocumentHistory.ts";
export { useStrokeHistory } from "./history/useStrokeHistory.ts";
export type { HistoryIntent } from "./history/intent.ts";
export type { LeafChange } from "./history/paths.ts";
export type {
  ContentChangeKind,
  ContentRevision,
  HistoryPerson,
  HistoryQuery,
  HistoryRetention,
  HistoryValue,
  LastChange,
  LiveStroke,
  StrokeCells,
  StrokeCellsRefusal,
  StrokeQuery,
} from "./history/types.ts";
export type { DocumentHistoryOptions, DocumentHistoryView, HistoryStatus, LastChangesView } from "./history/useDocumentHistory.ts";
export type { StrokeHistoryView } from "./history/useStrokeHistory.ts";
export { useHistorySource } from "./document/store/historySource.ts";
export type { HistorySource } from "./document/store/historySource.ts";
export { ACTION_ID_PATTERN, actionRef } from "./contracts/actions.ts";
export type { ActionRef, ActionRunner } from "./contracts/actions.ts";
export { useAction } from "./contributions/actions.ts";
export type { ActionState } from "./contributions/actions.ts";
export { MAX_PROBLEM_FIXES, MAX_PROBLEM_MESSAGE_LENGTH, PROBLEM_CODE_PATTERN } from "./contracts/problems.ts";
export { useProblems } from "./context/problems.ts";
export type { HostProblems, ListedProblem, ListedProblemFix, ProblemListing } from "./context/problems.ts";
export type { Problem, ProblemFix, ProblemPlace, ProblemSeverity } from "./contracts/problems.ts";
export type { Field, FieldKind, FieldSchema, FieldText, FieldType, FieldViolation } from "./contracts/fields.ts";
export { checkFieldValues, FIELD_TYPE_MAX_DEPTH, FIELD_VIOLATION_CODES, fieldPresetProblems, readFieldSchema, resolveField, writeFieldSchema } from "./fields/model/index.ts";
export type { CustomFieldCheck, FieldSchemaReading } from "./fields/model/index.ts";
export {
  applyFieldChange,
  checkFieldForm,
  fieldEditorKey,
  FieldEditorsProvider,
  fieldPathText,
  fieldTextIn,
  fieldValueAt,
  parseFieldNumber,
  useFieldEditors,
  useFieldSchema,
} from "./fields/form/index.ts";
export type {
  FieldChange,
  FieldEditor,
  FieldEditorProps,
  FieldEditors,
  FieldEditorsProviderProps,
  FieldFormReport,
  FieldPath,
  FieldSchemaView,
  ParsedFieldNumber,
} from "./fields/form/index.ts";
export {
  addField,
  addFieldFromPreset,
  changeFieldKind,
  emptyFieldSchema,
  fieldIdFor,
  fieldSchemaProblem,
  fieldTypeOf,
  moveField,
  newField,
  removeField,
  removePreset,
  replaceField,
  savePreset,
} from "./fields/schema-editor/index.ts";
