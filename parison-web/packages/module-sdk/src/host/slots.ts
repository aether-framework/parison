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
 * The slot registry the shell and the test host keep: which contributions reach which slot in the project at hand,
 * which are refused and why, and which are switched off after failing again and again.
 *
 * @packageDocumentation
 */

import { createElement, type ReactElement } from "react";

import type {
  ContributionFailure,
  ContributionRefusalReason,
  RefusedContribution,
  RegistryModule,
  SlotRegistry,
  SlotRegistryOptions,
  SlotRegistrySnapshot,
  SlotsProviderProps,
} from "../contracts/host.ts";
import { CONTRIBUTION_CONTRACTS } from "../contracts/bundle.ts";
import { VIEW_ID_PATTERN } from "../contracts/module.ts";
import { type ResolvedService, type ServiceDefinition, serviceKey } from "../contracts/services.ts";
import {
  type Contribution,
  type ModulePresence,
  parseSlotId,
  type ResolvedContribution,
  SHELL_SLOT_OWNER,
  type SlotDefinition,
} from "../contracts/slots.ts";
import { SlotsContext } from "./bridge-helpers.ts";

/**
 * When a contribution is switched off: after `failures` failures within `windowMs` milliseconds, for the rest of the
 * session.
 */
export const CONTRIBUTION_CIRCUIT: { readonly failures: number; readonly windowMs: number } = Object.freeze({
  failures: 5,
  windowMs: 60_000,
});

/**
 * The shell's own slots in the majors this SDK describes (`CONTRIBUTION_CONTRACTS`): `shell/onboarding`,
 * `shell/places`, `shell/demo` and `shell/background`.
 *
 * @remarks
 * The shell offers them to its slot registry, so contributions written for these majors are accepted and others are
 * refused with a reason; the test host offers the same.
 */
export const SHELL_SLOTS: readonly SlotDefinition[] = Object.freeze([
  Object.freeze({ id: `${SHELL_SLOT_OWNER}/onboarding@${CONTRIBUTION_CONTRACTS.onboarding ?? 1}` }),
  Object.freeze({ id: `${SHELL_SLOT_OWNER}/places@${CONTRIBUTION_CONTRACTS.places ?? 1}` }),
  Object.freeze({ id: `${SHELL_SLOT_OWNER}/demo@${CONTRIBUTION_CONTRACTS.demo ?? 1}` }),
  Object.freeze({ id: `${SHELL_SLOT_OWNER}/background@${CONTRIBUTION_CONTRACTS.background ?? 1}` }),
]);

/** How many failures a snapshot keeps. */
const FAILURE_LOG_SIZE = 50;

/** The empty list every slot without contributions returns. */
const NO_CONTRIBUTIONS: readonly ResolvedContribution<unknown>[] = Object.freeze([]);

/**
 * One accepted contribution on its way into a slot, before the slot's order and cardinality are applied.
 */
interface Candidate {
  /** Where the contribution was listed among all modules' contributions, for the order of refusals. */
  readonly sequence: number;
  /** The contribution. */
  readonly contribution: Contribution;
  /** The contributing module. */
  readonly module: ModulePresence;
}

/**
 * A slot some present owner offers, with the definition that offers it.
 */
interface OfferedSlot {
  /** The definition. */
  readonly definition: SlotDefinition;
  /** The owner's presence, or `null` for the shell. */
  readonly owner: ModulePresence | null;
}

/**
 * The parts of a resolution that the next one may reuse, so that unchanged slots keep their arrays and unchanged
 * modules their presence objects.
 */
interface Reuse {
  /** The presence objects by module id. */
  readonly presences: Map<string, ModulePresence>;
  /** The resolved contributions by key and slot. */
  readonly resolved: Map<string, ResolvedContribution<unknown>>;
  /** The contribution arrays by slot. */
  readonly arrays: Map<string, readonly ResolvedContribution<unknown>[]>;
  /** The resolved services by id. */
  readonly services: Map<string, ResolvedService>;
  /** The enabled modules as `<id>@<version>`, sorted, as the last snapshot listed them. */
  readonly enabled: readonly string[];
}

/**
 * Creates a slot registry.
 *
 * @remarks
 * The registry resolves from scratch on every `update`, so it does not matter in which order the modules' UIs load:
 * a contribution whose owner is not present yet is inert and appears as soon as the owner is. Resolution follows
 * these rules, in this order:
 *
 * 1. A module is present when its state is `loaded` or `none`; a module listed twice counts once, the first time.
 * 2. A contribution to a slot of an owner that is not present is inert: neither shown nor refused.
 * 3. A contribution is refused, with a reason, when the present owner does not declare the slot (`unknownSlot`), or
 *    declares its name only in other majors (`unsupportedMajor`), when the slot is `internal` and the contributor is
 *    not the owner (`internal`), when the module lists the same id for the same slot twice (`duplicate`), and when it
 *    is malformed (`invalid`).
 * 4. The accepted contributions of a slot are ordered by `order` (default 0), then by the module's display name, then
 *    by module id, then by contribution id; a slot with cardinality `one` keeps the first and refuses the rest
 *    (`cardinality`).
 * 5. A contribution switched off by the circuit breaker is left out, without a refusal.
 * 6. A service is offered when a present module provides it under an id the module owns, the first definition of
 *    an id winning; one switched off by the circuit breaker, under its provider's key `<module>:service` and the
 *    service id, is left out.
 *
 * @example
 * ```ts
 * const registry = createSlotRegistry({ now: () => clock.now(), onSwitchedOff: (failure) => toast(failure.module) });
 * registry.update("p1", [
 *   { id: "core.tilemap", version: "1.0.0", displayName: "Maps", state: "loaded", definition: tilemap },
 *   { id: "acme.npc", version: "0.3.0", displayName: "NPC", state: "loading" },
 * ]);
 * registry.snapshot().contributions("core.tilemap/object-types@1"); // [] until acme.npc has loaded
 * ```
 *
 * @param options - the shell's slots, the clock and the failure callbacks
 * @returns the registry, with no project open
 * @throws Error if a shell slot's id is not a slot id owned by `shell`
 */
export function createSlotRegistry(options: SlotRegistryOptions = {}): SlotRegistry {
  const now = options.now ?? ((): number => Date.now());
  const shellSlots = (options.shellSlots ?? []).map((definition) => {
    const address = parseSlotId(definition.id);
    if (address === null || address.owner !== SHELL_SLOT_OWNER) {
      throw new Error(`createSlotRegistry: "${String(definition.id)}" is not a slot id owned by ${SHELL_SLOT_OWNER}.`);
    }
    return Object.freeze({ ...definition });
  });
  const listeners = new Set<() => void>();
  const failureTimes = new Map<string, number[]>();
  const switchedOff = new Set<string>();
  let failures: readonly ContributionFailure[] = Object.freeze([]);
  let projectId: string | null = null;
  let modules: readonly RegistryModule[] = Object.freeze([]);
  let reuse: Reuse = { presences: new Map(), resolved: new Map(), arrays: new Map(), services: new Map(), enabled: Object.freeze([]) };

  const rebuild = (): SlotRegistrySnapshot => {
    const result = resolve(projectId, modules, shellSlots, switchedOff, failures, reuse);
    reuse = result.reuse;
    return result.snapshot;
  };
  let current = rebuild();

  const changed = (): void => {
    current = rebuild();
    for (const listener of [...listeners]) {
      listener();
    }
  };

  return {
    update(nextProject, nextModules) {
      projectId = nextProject;
      modules = Object.freeze([...nextModules]);
      changed();
    },
    snapshot: () => current,
    subscribe(listener) {
      const entry = (): void => listener();
      listeners.add(entry);
      return () => {
        listeners.delete(entry);
      };
    },
    report(contribution, error) {
      const at = now();
      const failure: ContributionFailure = Object.freeze({
        key: contribution.key,
        slot: contribution.slot,
        module: contribution.module.id,
        error,
        at,
      });
      failures = Object.freeze([...failures, failure].slice(-FAILURE_LOG_SIZE));
      const circuit = circuitKey(contribution.key, contribution.slot);
      const recent = (failureTimes.get(circuit) ?? []).filter((time) => time > at - CONTRIBUTION_CIRCUIT.windowMs);
      recent.push(at);
      failureTimes.set(circuit, recent);
      const trips = recent.length >= CONTRIBUTION_CIRCUIT.failures && !switchedOff.has(circuit);
      if (trips) {
        switchedOff.add(circuit);
      }
      changed();
      options.onFailure?.(failure);
      if (trips) {
        options.onSwitchedOff?.(failure);
      }
    },
  };
}

/**
 * Makes the slot registry available to the SDK's slot hooks below it; the shell renders it once around its tree,
 * inside `HostProvider`.
 *
 * @remarks
 * Below no provider every slot is empty and no module is present, which is what a module view in an older shell sees.
 *
 * @param props - the registry and the shell
 * @returns the provider
 */
export function SlotsProvider(props: SlotsProviderProps): ReactElement {
  return createElement(SlotsContext.Provider, { value: props.registry }, props.children);
}

/**
 * Returns the circuit breaker's key of a contribution in a slot.
 *
 * @param key - the contribution's key
 * @param slot - the slot id
 * @returns the key and the slot, separated by a space
 */
function circuitKey(key: string, slot: string): string {
  return `${key} ${slot}`;
}

/**
 * Resolves one snapshot from the registry's inputs.
 *
 * @param projectId - the open project
 * @param modules - the enabled modules
 * @param shellSlots - the shell's slots
 * @param switchedOff - the circuit keys switched off
 * @param failures - the failure log
 * @param previous - what the previous resolution made, for reuse
 * @returns the snapshot and what the next resolution may reuse
 */
function resolve(
  projectId: string | null,
  modules: readonly RegistryModule[],
  shellSlots: readonly SlotDefinition[],
  switchedOff: ReadonlySet<string>,
  failures: readonly ContributionFailure[],
  previous: Reuse,
): { readonly snapshot: SlotRegistrySnapshot; readonly reuse: Reuse } {
  const listed = [...new Set(modules.map((module) => `${module.id}@${module.version}`))].sort();
  const enabled = listed.length === previous.enabled.length && listed.every((entry, index) => entry === previous.enabled[index])
    ? previous.enabled
    : Object.freeze(listed);
  const next: Reuse = { presences: new Map(), resolved: new Map(), arrays: new Map(), services: new Map(), enabled };

  const present: RegistryModule[] = [];
  const seen = new Set<string>();
  for (const module of modules) {
    if (seen.has(module.id)) {
      continue;
    }
    seen.add(module.id);
    if (module.state === "loaded" || module.state === "none") {
      present.push(module);
    }
  }

  for (const module of present) {
    const slots = module.state === "loaded" ? declaredSlots(module) : [];
    const ids = [...new Set(slots.map((slot) => slot.id))].sort();
    const old = previous.presences.get(module.id);
    const presence =
      old !== undefined && old.version === module.version && old.displayName === module.displayName
        && old.slots.length === ids.length && old.slots.every((id, index) => id === ids[index])
        ? old
        : Object.freeze({ id: module.id, version: module.version, displayName: module.displayName, slots: Object.freeze(ids) });
    next.presences.set(module.id, presence);
  }

  for (const module of present) {
    const presence = next.presences.get(module.id);
    const listed: unknown = module.state === "loaded" ? module.definition?.services : undefined;
    if (presence === undefined || !Array.isArray(listed)) {
      continue;
    }
    for (const item of listed as readonly unknown[]) {
      if (!isService(item) || parseSlotId(item.id)?.owner !== module.id || next.services.has(item.id)
        || switchedOff.has(circuitKey(serviceKey(module.id), item.id))) {
        continue;
      }
      const old = previous.services.get(item.id);
      next.services.set(item.id, old !== undefined && old.module === presence && old.definition === item
        ? old
        : Object.freeze({ id: item.id, module: presence, definition: item }));
    }
  }

  const offered = new Map<string, OfferedSlot>();
  const majors = new Map<string, number[]>();
  const offer = (definition: SlotDefinition, owner: ModulePresence | null): void => {
    const address = parseSlotId(definition.id);
    if (address === null || offered.has(definition.id)) {
      return;
    }
    offered.set(definition.id, { definition, owner });
    const name = `${address.owner}/${address.name}`;
    majors.set(name, [...(majors.get(name) ?? []), address.major].sort((a, b) => a - b));
  };
  for (const definition of shellSlots) {
    offer(definition, null);
  }
  for (const module of present) {
    if (module.state === "loaded") {
      for (const definition of declaredSlots(module)) {
        offer(definition, next.presences.get(module.id) ?? null);
      }
    }
  }

  const refused: { readonly sequence: number; readonly refusal: RefusedContribution }[] = [];
  const candidates = new Map<string, Candidate[]>();
  let sequence = 0;
  for (const module of present) {
    const presence = next.presences.get(module.id);
    const listed = module.state === "loaded" ? module.definition?.contributions : undefined;
    if (presence === undefined || !Array.isArray(listed)) {
      continue;
    }
    const used = new Set<string>();
    for (const item of listed as readonly unknown[]) {
      const at = sequence++;
      const refuse = (
        contribution: { readonly id: string; readonly slot: string },
        reason: ContributionRefusalReason,
        owner: ModulePresence | null,
        offeredMajors: readonly number[],
        detail: string,
      ): void => {
        refused.push({
          sequence: at,
          refusal: Object.freeze({
            key: `${module.id}:${contribution.id}`,
            slot: contribution.slot,
            module: presence,
            reason,
            owner,
            offered: Object.freeze([...offeredMajors]),
            detail,
          }),
        });
      };
      const shape = contributionShape(item);
      if (typeof shape === "string") {
        const raw = typeof item === "object" && item !== null ? (item as Record<string, unknown>) : {};
        refuse({ id: String(raw["id"]), slot: String(raw["slot"]) }, "invalid", null, [], `${name(presence)} lists a contribution that is not valid: ${shape}.`);
        continue;
      }
      const contribution = shape;
      const address = parseSlotId(contribution.slot);
      if (address === null) {
        continue;
      }
      const usedKey = `${contribution.slot}\n${contribution.id}`;
      if (used.has(usedKey)) {
        refuse(contribution, "duplicate", null, [], `${name(presence)} contributes "${contribution.id}" to ${contribution.slot} twice.`);
        continue;
      }
      used.add(usedKey);
      const ownerPresence = address.owner === SHELL_SLOT_OWNER ? null : (next.presences.get(address.owner) ?? null);
      if (address.owner !== SHELL_SLOT_OWNER && ownerPresence === null) {
        continue;
      }
      const ownerName = ownerPresence === null ? "this Parison" : `${name(ownerPresence)} ${ownerPresence.version}`;
      const slot = offered.get(contribution.slot);
      if (slot === undefined) {
        const others = majors.get(`${address.owner}/${address.name}`) ?? [];
        if (others.length > 0) {
          refuse(
            contribution,
            "unsupportedMajor",
            ownerPresence,
            others,
            `${name(presence)} contributes "${contribution.id}" to ${contribution.slot}, but ${ownerName} offers ${others.map((major) => `${address.name}@${major}`).join(", ")}.`,
          );
        } else {
          refuse(contribution, "unknownSlot", ownerPresence, [], `${name(presence)} contributes "${contribution.id}" to ${contribution.slot}, which ${ownerName} does not offer.`);
        }
        continue;
      }
      if (slot.definition.internal === true && address.owner !== module.id) {
        refuse(contribution, "internal", ownerPresence, [], `${name(presence)} contributes "${contribution.id}" to ${contribution.slot}, which takes contributions only from ${ownerName}.`);
        continue;
      }
      if (switchedOff.has(circuitKey(`${module.id}:${contribution.id}`, contribution.slot))) {
        continue;
      }
      const list = candidates.get(contribution.slot) ?? [];
      list.push({ sequence: at, contribution, module: presence });
      candidates.set(contribution.slot, list);
    }
  }

  const slots = new Map<string, readonly ResolvedContribution<unknown>[]>();
  for (const [slotId, list] of candidates) {
    list.sort(compareCandidates);
    const slot = offered.get(slotId);
    let accepted = list;
    if (slot?.definition.cardinality === "one" && list.length > 1) {
      const [first, ...rest] = list;
      accepted = first === undefined ? [] : [first];
      for (const loser of rest) {
        refused.push({
          sequence: loser.sequence,
          refusal: Object.freeze({
            key: `${loser.module.id}:${loser.contribution.id}`,
            slot: slotId,
            module: loser.module,
            reason: "cardinality",
            owner: slot.owner,
            offered: Object.freeze([]),
            detail: `${name(loser.module)} contributes "${loser.contribution.id}" to ${slotId}, which takes one contribution; ${first?.module.id ?? ""}:${first?.contribution.id ?? ""} comes first.`,
          }),
        });
      }
    }
    const resolved = accepted.map((candidate) => {
      const key = `${candidate.module.id}:${candidate.contribution.id}`;
      const reuseKey = circuitKey(key, slotId);
      const old = previous.resolved.get(reuseKey);
      const value = old !== undefined && old.module === candidate.module && old.value === candidate.contribution.value
        ? old
        : Object.freeze({ key, slot: slotId, id: candidate.contribution.id, module: candidate.module, value: candidate.contribution.value });
      next.resolved.set(reuseKey, value);
      return value;
    });
    const oldArray = previous.arrays.get(slotId);
    const array = oldArray !== undefined && oldArray.length === resolved.length && oldArray.every((entry, index) => entry === resolved[index])
      ? oldArray
      : Object.freeze(resolved);
    next.arrays.set(slotId, array);
    slots.set(slotId, array);
  }

  refused.sort((left, right) => left.sequence - right.sequence);
  const failedModules = Object.freeze(
    modules
      .filter((module, index) => module.state === "failed" && modules.findIndex((other) => other.id === module.id) === index)
      .map((module) => Object.freeze({ id: module.id, error: module.error })),
  );
  const snapshot: SlotRegistrySnapshot = Object.freeze({
    projectId,
    settled: modules.every((module) => module.state !== "loading"),
    enabledModules: enabled,
    presence: (moduleId: string) => next.presences.get(moduleId) ?? null,
    contributions: (slot: string) => slots.get(slot) ?? NO_CONTRIBUTIONS,
    service: (id: string) => next.services.get(id) ?? null,
    refused: Object.freeze(refused.map((entry) => entry.refusal)),
    switchedOff: Object.freeze([...switchedOff].sort()),
    failures,
    failedModules,
  });
  return { snapshot, reuse: next };
}

/**
 * Returns the slots a loaded module declares, keeping only well-formed definitions it owns.
 *
 * @param module - the module
 * @returns the definitions
 */
function declaredSlots(module: RegistryModule): readonly SlotDefinition[] {
  const listed: unknown = module.definition?.slots;
  if (!Array.isArray(listed)) {
    return [];
  }
  return (listed as readonly unknown[]).filter((slot): slot is SlotDefinition => {
    if (typeof slot !== "object" || slot === null) {
      return false;
    }
    const id: unknown = (slot as Record<string, unknown>)["id"];
    return typeof id === "string" && parseSlotId(id)?.owner === module.id;
  });
}

/**
 * Tells whether a listed service has the shape `defineService` gives it.
 *
 * @param item - what the module listed
 * @returns `true` for an object with a string id, a string version and a create function
 */
function isService(item: unknown): item is ServiceDefinition {
  if (typeof item !== "object" || item === null) {
    return false;
  }
  const record = item as Record<string, unknown>;
  return typeof record["id"] === "string" && typeof record["version"] === "string" && typeof record["create"] === "function";
}

/**
 * Checks the shape of a listed contribution.
 *
 * @param item - what the module listed
 * @returns the contribution, or why it is malformed
 */
function contributionShape(item: unknown): Contribution | string {
  if (typeof item !== "object" || item === null) {
    return "it is not an object";
  }
  const record = item as Record<string, unknown>;
  const slot = record["slot"];
  const id = record["id"];
  const order = record["order"];
  if (typeof slot !== "string" || parseSlotId(slot) === null) {
    return `the slot ${JSON.stringify(slot) ?? String(slot)} is not a slot id`;
  }
  if (typeof id !== "string" || !VIEW_ID_PATTERN.test(id)) {
    return `the id ${JSON.stringify(id) ?? String(id)} of the contribution to ${slot} does not match ${VIEW_ID_PATTERN.source}`;
  }
  if (order !== undefined && (typeof order !== "number" || !Number.isFinite(order))) {
    return `the order of "${id}" in ${slot} is not a finite number`;
  }
  return item as Contribution;
}

/**
 * Orders two candidates of a slot: by order, then by the module's display name, the module id and the contribution id.
 *
 * @param left - one candidate
 * @param right - the other candidate
 * @returns a negative number when `left` goes first, a positive one when `right` does
 */
function compareCandidates(left: Candidate, right: Candidate): number {
  return (left.contribution.order ?? 0) - (right.contribution.order ?? 0)
    || left.module.displayName.localeCompare(right.module.displayName, "en")
    || compareText(left.module.id, right.module.id)
    || compareText(left.contribution.id, right.contribution.id);
}

/**
 * Compares two texts by their code units.
 *
 * @param left - one text
 * @param right - the other text
 * @returns -1, 0 or 1
 */
function compareText(left: string, right: string): number {
  return left < right ? -1 : left > right ? 1 : 0;
}

/**
 * Names a module in a refusal's sentence.
 *
 * @param module - the module
 * @returns its display name and id
 */
function name(module: ModulePresence): string {
  return `${module.displayName} (${module.id})`;
}
