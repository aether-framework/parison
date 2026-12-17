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
 * The Radix primitives Parison supports for modules, from the shell's single copy of Radix.
 *
 * @remarks
 * Modules reach Radix only through this list, exported from the kit as `primitives`. Every primitive here comes from
 * the same Radix the shell's own components use, so their providers, contexts and portals work together. Adding a
 * primitive is a minor release; a module that needs one that is missing asks for it, or bundles its own Radix copy
 * for a self-contained use that relies on no shell provider.
 *
 * `Tooltip` needs a `Tooltip.Provider` above it; a `Tooltip.Root` without one throws. A view that uses tooltips
 * wraps its tree in `<primitives.Tooltip.Provider>`, which also sets the delay before they open; the kit's own
 * `Tooltip` brings its provider and is the simpler choice. A portal rendered from these primitives passes the kit's
 * `usePortalContainer()` as its `container`, so the overlay is styled by the module's utilities like the kit's.
 *
 * @example
 * ```tsx
 * <primitives.Tooltip.Provider delayDuration={400}>
 *   <primitives.Tooltip.Root>
 *     <primitives.Tooltip.Trigger asChild><IconButton label={t("filter")} icon={<Filter />} /></primitives.Tooltip.Trigger>
 *     <primitives.Tooltip.Portal container={usePortalContainer()}>
 *       <primitives.Tooltip.Content className={cn(GLASS_PANE_STRONG, "rounded-[8px] px-2 py-1 text-xs")}>
 *         {t("filterHint")}
 *       </primitives.Tooltip.Content>
 *     </primitives.Tooltip.Portal>
 *   </primitives.Tooltip.Root>
 * </primitives.Tooltip.Provider>
 * ```
 *
 * @packageDocumentation
 */

export {
  AlertDialog,
  ContextMenu,
  Dialog,
  Direction,
  DropdownMenu,
  Popover,
  ScrollArea,
  Slot,
  Tabs,
  Toggle,
  ToggleGroup,
  Tooltip,
  VisuallyHidden,
} from "radix-ui";
