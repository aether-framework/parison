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
 * Rendering one of a module's contributions in a test, as the slot's owner would, against the fake host.
 *
 * @packageDocumentation
 */

import { createElement, Fragment, StrictMode, type ReactElement } from "react";

import type { ModuleUiDefinition } from "../contracts/module.ts";
import { parseSlotId, type ResolvedContribution, SHELL_SLOT_OWNER, type SlotId, type SlotTypes } from "../contracts/slots.ts";
import type { RenderContributionOptions, RenderContributionResult } from "../contracts/testing.ts";
import { HostProvider } from "../host/provider.ts";
import { SlotsProvider } from "../host/slots.ts";
import { useSlot } from "../contributions/slots.ts";
import { advanceUnwrapped, createFakeHost, fakeHostBridge, fakeHostHasModule, fakeHostSlots, setClockWrapper } from "./fakeHost.ts";

/**
 * Renders one of a module's contributions with Testing Library, the way the slot's owner would render it, inside the
 * host's provider and slot registry.
 *
 * @remarks
 * Needs a DOM test runner and the optional Testing Library peer dependencies, like `renderView`.
 *
 * The module and `modules` are added to the host. When the slot's owner is not among them, the host stands in for it
 * and offers exactly the slot named, so a contributor is tested without the owner's bundle; to test against the
 * owner's real slots, pass its definition in `modules`. `render` receives the contribution as `useSlot` returns it
 * and renders what the owner would, usually a `ContributionOutlet`; it re-renders when the registry changes, and
 * renders nothing once the contribution is switched off or its module is turned off with `host.setModuleEnabled`.
 *
 * The contribution renders in the host's project, as in the shell, where every contribution belongs to the project
 * that is open: `project` puts documents and languages into it, so the contribution's `useModuleDocuments` and
 * `useModuleDocument` read and change its module's documents there, and `host.server` shows what it saved.
 *
 * @example
 * ```tsx
 * const view = await renderContribution(npc, "core.tilemap/object-types@1", "spawn-point", {
 *   project: { documents: [{ id: CAST_ID, module: "acme.npc", type: "cast", content: { characters: [] } }] },
 *   render: (type) => <ContributionOutlet contribution={type} load={type.value.load} props={{ tile }} fallback="—" />,
 * });
 * expect(await view.findByText("Spawn point")).toBeTruthy();
 * ```
 *
 * @typeParam K - the slot id
 * @param module - the contributing module's definition
 * @param slot - the slot id
 * @param id - the contribution's id within the module
 * @param options - how the owner renders it, the project, further modules, the host, the role and the language
 * @returns a promise of the rendered contribution
 * @throws Error if `slot` is not a slot id, or if the module does not contribute `id` to the slot or it was refused;
 *   a refusal's reason is in the message
 */
export async function renderContribution<K extends SlotId>(
  module: ModuleUiDefinition,
  slot: K,
  id: string,
  options: RenderContributionOptions<K>,
): Promise<RenderContributionResult<K>> {
  const address = parseSlotId(slot);
  if (address === null) {
    throw new Error(`renderContribution: "${String(slot)}" is not a slot id.`);
  }
  const [testingLibrary, userEventModule] = await Promise.all([
    import("@testing-library/react"),
    import("@testing-library/user-event"),
  ]);
  const host = options.host ?? createFakeHost({ role: options.role, language: options.language });
  if (options.host !== undefined && options.role !== undefined) {
    host.setRole(options.role);
  }
  if (options.host !== undefined && options.language !== undefined) {
    host.setLanguage(options.language);
  }
  for (const other of options.modules ?? []) {
    host.addModule(other);
  }
  host.addModule(module);
  const project = options.project;
  for (const seed of project?.documents ?? []) {
    host.server.add(seed);
  }
  if (project?.languages !== undefined) {
    host.setProjectLanguages(project.languages);
  }
  if (project?.workingLanguage !== undefined) {
    host.setWorkingLanguage(project.workingLanguage);
  }
  if (address.owner !== SHELL_SLOT_OWNER && !fakeHostHasModule(host, address.owner)) {
    host.addModule({
      definition: Object.freeze({ id: address.owner, views: Object.freeze([]), slots: Object.freeze([Object.freeze({ id: slot })]) }),
      displayName: address.owner,
    });
  }

  const registry = fakeHostSlots(host);
  const key = `${module.id}:${id}`;
  const snapshot = registry.snapshot();
  const contribution = snapshot.contributions(slot).find((candidate) => candidate.key === key) as
    | ResolvedContribution<SlotTypes[K]>
    | undefined;
  if (contribution === undefined) {
    const refusal = snapshot.refused.find((candidate) => candidate.key === key && candidate.slot === slot);
    throw new Error(
      refusal === undefined
        ? `renderContribution: ${module.id} contributes nothing with the id "${id}" to ${slot}.`
        : `renderContribution: the contribution ${key} to ${slot} was refused (${refusal.reason}): ${refusal.detail}`,
    );
  }

  /**
   * Renders the contribution while the registry still has it.
   *
   * @returns what the owner renders, or nothing
   */
  function Owner(): ReactElement {
    const current = useSlot(slot).find((candidate) => candidate.key === key);
    return createElement(Fragment, null, current === undefined ? null : options.render(current));
  }

  setClockWrapper(host, async (step) => {
    await testingLibrary.act(step);
  });
  const tree: ReactElement = createElement(
    HostProvider,
    { bridge: fakeHostBridge(host) },
    createElement(SlotsProvider, { registry }, createElement(Owner)),
  );
  const result = testingLibrary.render(options.strictMode === true ? createElement(StrictMode, null, tree) : tree);
  await host.clock.advance(0);
  const user = userEventModule.userEvent.setup({ advanceTimers: (ms: number) => advanceUnwrapped(host, ms) });
  return Object.assign(result, { host, contribution, user });
}
