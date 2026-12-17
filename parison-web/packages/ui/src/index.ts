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
 * The Parison UI kit: the shell's own components and materials, for module editors that look and behave like the
 * rest of Parison.
 *
 * @remarks
 * The kit is shared through the shell's import map, so a module renders the shell's instances: the same dialogs, the
 * same focus handling, the same Radix providers. Its styles come with the shell; a module's stylesheet imports
 * `@parison/ui/preset.css` to compile Tailwind utilities against the same theme.
 *
 * - Controls: {@link Button}, {@link IconButton}, {@link Input}, {@link Textarea}, {@link Label}, {@link Checkbox},
 *   {@link Select}, {@link Combobox}, {@link Kbd}.
 * - Overlays: {@link Dialog}, {@link ConfirmDialog}, {@link DropdownMenu}, {@link ContextMenu}, {@link Popover},
 *   {@link Tooltip}.
 * - Structure: {@link Tabs}, {@link SideChevron}.
 * - States: {@link StateLabel}, {@link StateMarker}, {@link StateIcon}, {@link StateEdge}, {@link ProgressStack},
 *   {@link ProgressMini}, {@link useStateWord} and {@link stateColor}, for the {@link StateName} of a piece of work.
 * - Graphs: {@link GraphView} draws a graph of the SDK and {@link GraphList} says the same in words.
 * - Feedback: {@link Loading}, {@link ErrorMessage}, {@link PaneError}, {@link describeError}, {@link useDescribeError}.
 * - Material: {@link PrismPane}, the menu and glass class sets, {@link cn}.
 * - Lists of a document: {@link KeptEntries}, which loses nothing typed in an entry someone else deletes, and {@link KeptEntryItem} for one of them.
 * - Formatting: {@link relativeTime}, {@link absoluteTime}, {@link languageName}.
 * - Portals: {@link PortalContainerProvider} and {@link usePortalContainer}. Every overlay of the kit is portalled
 *   into the container the shell provides around a module view, which carries the module's scope class, so the
 *   module's own utilities style what it puts into a menu, a dialog or a popover. A module never provides one itself;
 *   a component that portals with Radix directly passes `usePortalContainer()` as its portal's `container`.
 * - Radix: the curated `primitives`. `primitives.Tooltip` needs a `Tooltip.Provider` above it; the kit's
 *   {@link Tooltip} brings its own.
 *
 * Motion: the kit's own classes fade overlays in through the shell's animation utilities, which a module's stylesheet
 * does not compile; a module that animates its own elements uses Tailwind's `transition-*` utilities or its own
 * keyframes, and stills them under `motion-reduce:`.
 *
 * Toasts are shown with the SDK's `useToast`; the toast store and the toaster belong to the shell, in
 * `@parison/ui/shell`, which a module never imports.
 *
 * @packageDocumentation
 */

// Controls: buttons, fields, choices, tabs, progress and avatars.
export { AssetField } from "./controls/assets/asset-field.tsx";
export type { AssetFieldProps } from "./controls/assets/asset-field.tsx";
export { SoundPlayer, soundLength } from "./controls/assets/sound-player.tsx";
export type { SoundPlayerProps } from "./controls/assets/sound-player.tsx";
export { Avatar, initials } from "./controls/avatar.tsx";
export type { AvatarPerson, AvatarProps } from "./controls/avatar.tsx";
export { Button, buttonVariants } from "./controls/button.tsx";
export type { ButtonProps, ButtonSize, ButtonVariant, ButtonVariantOptions } from "./controls/button.tsx";
export { Checkbox } from "./controls/checkbox.tsx";
export type { CheckboxProps } from "./controls/checkbox.tsx";
export { Combobox } from "./controls/combobox.tsx";
export type { ComboboxOption, ComboboxProps } from "./controls/combobox.tsx";
export { IconButton, Kbd } from "./controls/icon-button.tsx";
export type { IconButtonProps, KbdProps } from "./controls/icon-button.tsx";
export { Input, Label, Textarea } from "./controls/input.tsx";
export type { InputProps, LabelProps, TextareaProps } from "./controls/input.tsx";
export { ProgressMini, ProgressStack } from "./controls/progress.tsx";
export type { ProgressMiniProps, ProgressSegment, ProgressStackProps } from "./controls/progress.tsx";
export { Select } from "./controls/select.tsx";
export type { SelectOption, SelectProps } from "./controls/select.tsx";
export { SideChevron } from "./controls/side-chevron.tsx";
export type { Side, SideChevronProps, SideRequest } from "./controls/side-chevron.tsx";
export { FieldForm } from "./controls/fields/field-form.tsx";
export type { FieldFormProps } from "./controls/fields/field-form.tsx";
export { FieldSchemaEditor, NO_FIELD_DRAFTS } from "./controls/fields/field-schema-editor.tsx";
export type { FieldAddDraft, FieldSchemaDrafts, FieldSchemaEditorProps } from "./controls/fields/field-schema-editor.tsx";
export { Tabs } from "./controls/tabs.tsx";
export type { TabsParts } from "./controls/tabs.tsx";

// Overlays: dialogs, menus, popovers, tooltips, and the container they portal into.
export { ConfirmDialog, Dialog } from "./overlays/dialog.tsx";
export type { ConfirmDialogProps, ConfirmDialogRequest, DialogProps, DialogSize } from "./overlays/dialog.tsx";
export { ContextMenu, DropdownMenu } from "./overlays/menus.tsx";
export type { ContextMenuParts, DropdownMenuParts, MenuPart, MenuPortalProps } from "./overlays/menus.tsx";
export { Popover } from "./overlays/popover.tsx";
export type { PopoverContentProps, PopoverParts } from "./overlays/popover.tsx";
export { Tooltip } from "./overlays/tooltip.tsx";
export type { TooltipProps, TooltipSide } from "./overlays/tooltip.tsx";
export { PortalContainerProvider, usePortalContainer } from "./overlays/portal.tsx";
export type { PortalContainerProviderProps } from "./overlays/portal.tsx";

// Surfaces: the prism material, loading and error states, work states, and history.
export { PrismPane } from "./surfaces/prism-pane.tsx";
export type { PrismPaneProps } from "./surfaces/prism-pane.tsx";
export { KeptEntries } from "./surfaces/kept-entries.tsx";
export type { KeptEntriesProps } from "./surfaces/kept-entries.tsx";
export { KeptEntryItem } from "./surfaces/kept-entry.tsx";
export type { KeptEntryItemProps } from "./surfaces/kept-entry.tsx";
export { describeError, ErrorMessage, Loading, PaneError, useDescribeError } from "./surfaces/feedback.tsx";
export type { ErrorMessageProps, ErrorSentences, LoadingProps } from "./surfaces/feedback.tsx";
export { canonicalState, StateEdge, StateIcon, StateLabel, StateMarker, STATE_ORDER, stateColor, useStateWord, WORK_STATES } from "./surfaces/state.tsx";
export type { StateEdgeProps, StateIconProps, StateLabelProps, StateMarkerProps, StateName, WorkState } from "./surfaces/state.tsx";
export { GraphList } from "./surfaces/graph/graph-list.tsx";
export type { GraphListProps } from "./surfaces/graph/graph-list.tsx";
export { GraphView } from "./surfaces/graph/graph-view.tsx";
export type { GraphCamera } from "./surfaces/graph/camera.ts";
export type { GraphViewProps } from "./surfaces/graph/graph-view.tsx";
export { HistoryAgentFilter, HistoryDrawer, HistoryList, TextDiff, TooLargeValue } from "./surfaces/history.tsx";
export type { HistoryAgentFilterProps, HistoryDrawerProps, HistoryItem, HistoryListProps, TextDiffProps } from "./surfaces/history.tsx";

// Helpers: class sets, class merging, formatting, text diffs, document labels, and the curated Radix primitives.
export {
  GLASS_PANE,
  GLASS_PANE_STRONG,
  MENU_CONTENT,
  MENU_ITEM,
  MENU_ITEM_TICKED,
  MENU_TICK,
  PRISM_PANE,
  PRISM_TILE,
} from "./lib/classes.ts";
export { cn } from "./lib/cn.ts";
export { absoluteTime, languageName, relativeTime } from "./lib/format.ts";
export { DIFF_PIECE_LIMIT, diffPieces, diffsByGrapheme, diffText, isDenseDiff } from "./lib/text-diff.ts";
export type { TextDiffKind, TextDiffPart } from "./lib/text-diff.ts";
export { useDocumentLabel } from "./lib/document-label.ts";
export type { FocusTarget } from "./lib/focus.ts";
export type { Part } from "./lib/parts.ts";
export * as primitives from "./lib/primitives.ts";
