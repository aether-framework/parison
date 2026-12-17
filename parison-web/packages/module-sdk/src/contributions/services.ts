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
 * Providing a service to other modules and using another module's service: how one module reads another module's
 * data in the browser, through a typed object the other module's bundle provides.
 *
 * @packageDocumentation
 */

import { useCallback, useContext, useMemo, useSyncExternalStore } from "react";

import { createAssetReader } from "../assets/reader.ts";
import type { DocumentSummaryView } from "../contracts/protocol.ts";
import type { HostBridge, SlotRegistry } from "../contracts/host.ts";
import type { DocumentTypeRef } from "../contracts/module.ts";
import type { PartsRead, PartsReadRequest } from "../contracts/parts.ts";
import {
  HostProblemError,
  type ResolvedService,
  ServiceError,
  type ServiceContext,
  type ServiceDefinition,
  type ServiceDocument,
  type ServiceId,
  type ServiceTypes,
  serviceKey,
} from "../contracts/services.ts";
import { parseSlotId, SLOT_ID_PATTERN } from "../contracts/slots.ts";
import { HostContext, SlotsContext } from "../host/bridge-helpers.ts";
import { readAt } from "../document/moduleDocuments.ts";

/** How long a service's `documents` waits for the project's documents to be listed, in milliseconds. */
const LISTING_TIMEOUT_MS = 5_000;

/** The pattern of a service version: `MAJOR.MINOR` or `MAJOR.MINOR.PATCH`, without leading zeros. */
const VERSION_PATTERN = /^(0|[1-9][0-9]{0,5})\.(0|[1-9][0-9]{0,5})(?:\.(0|[1-9][0-9]{0,5}))?$/;

/**
 * Declares a service the module provides to other modules; list the result in the module's `services`.
 *
 * @remarks
 * The id must be declared in `ServiceTypes`, in the types-only file the module publishes for other modules, so both
 * sides agree on the service's type. `defineModule` checks that the id names the module as owner. `create` runs once
 * per project, the first time another module asks for the service there.
 *
 * A service reads the module's own documents through its context, as the person signed in may see them, and hands
 * other modules what they need, never the documents themselves, so the module can change how it stores its data.
 *
 * @example
 * ```ts
 * export const STRINGS = defineService("core.translation/strings@1", {
 *   version: "1.0",
 *   create: (context) => ({
 *     find: async (key) => lookUp(await context.documents(TABLE), key),
 *     subscribe: (listener) => context.subscribe(listener),
 *   }),
 * });
 * ```
 *
 * @typeParam K - the service id
 * @param id - the service id, `<owner>/<name>@<major>`
 * @param provision - the version, `MAJOR.MINOR` or `MAJOR.MINOR.PATCH` with the id's major, and the function that
 *   creates the service for one project
 * @returns the frozen definition
 * @throws Error if `id` is not a service id, the version is not a version of the id's major, or `create` is not a
 *   function
 *
 * @category Contributions
 */
export function defineService<K extends ServiceId>(
  id: K,
  provision: { readonly version: string; readonly create: (context: ServiceContext) => ServiceTypes[K] },
): ServiceDefinition<K> {
  const address = parseSlotId(id);
  if (address === null) {
    throw new Error(`defineService: ${JSON.stringify(id) ?? String(id)} does not match ${SLOT_ID_PATTERN.source}`);
  }
  const version: unknown = provision.version;
  const match = typeof version === "string" ? VERSION_PATTERN.exec(version) : null;
  if (match === null || Number(match[1]) !== address.major) {
    throw new Error(`defineService: the version ${JSON.stringify(version) ?? String(version)} of "${id}" is not ${address.major}.MINOR or ${address.major}.MINOR.PATCH`);
  }
  if (typeof provision.create !== "function") {
    throw new Error(`defineService: create of "${id}" is not a function`);
  }
  return Object.freeze({ id, version: version as string, create: provision.create as ServiceDefinition<K>["create"] });
}

/**
 * Returns another module's service in the project, or `null` when it is not there; the component re-renders when that
 * changes.
 *
 * @remarks
 * The service is there when its module is installed, loaded in this browser and enabled in the project, provides the
 * service under this id in a version the range accepts, and has not been switched off for failing again and again.
 * Absence is a normal state: show less, not an error.
 *
 * The result is a frozen facade over the providing module's object, the same object for as long as the service does
 * not change. Every function call and property read goes through it: when the host's function or getter throws or its
 * promise rejects, the facade reports the failure against the host, where five failures within a minute switch the
 * service off for the session, and throws or rejects with a {@link ServiceError} that names the host; a function the
 * host returns, such as an unsubscribe function, is guarded the same way. A creation that fails is tried again the next
 * time the service is asked for. A rejected promise is reported only when the host is at fault: a lost or aborted
 * request, every 4xx answer and 502, 503 and 504 are not, so a short outage never switches a service off, while
 * whatever the host throws itself, a broken answer and a 500 are. The rule reads a {@link HostProblemError}, also
 * behind `cause`; see there. The caller gets every rejection either way. Values the service returns are the host's; treat them as read only. The service does
 * not know which module calls it, see `ServiceContext`.
 *
 * Call the service's functions in effects or event handlers, not while rendering, and ask again when the service
 * tells you its data changed, if it offers a way to listen.
 *
 * @example
 * ```tsx
 * const strings = useService("core.translation/strings@1", "^1.0");
 * const [line, setLine] = useState<string | null>(null);
 * useEffect(() => {
 *   if (strings === null) return;
 *   let live = true;
 *   void strings.find(key).then((found) => live && setLine(found[0]?.source ?? null));
 *   return () => { live = false; };
 * }, [strings, key]);
 * ```
 *
 * @typeParam K - the service id
 * @param id - the service id, major included
 * @param range - the versions the caller works with, such as `^1.2`; comparators `^`, `~`, `>=`, `>`, `<=`, `<` and
 *   `=` or an exact version, several separated by spaces; by default any version of the id's major
 * @returns the guarded service, or `null`
 * @throws Error if `range` is not a version range
 * @category Contributions
 */
export function useService<K extends ServiceId>(id: K, range?: string): ServiceTypes[K] | null {
  const registry = useContext(SlotsContext);
  const bridge = useContext(HostContext);
  const accepts = useMemo(() => (range === undefined ? null : parseRange(range)), [range]);
  const subscribe = useCallback(
    (listener: () => void) => (registry === null ? () => undefined : registry.subscribe(listener)),
    [registry],
  );
  const readService = useCallback(() => (registry === null ? null : registry.snapshot().service(id)), [registry, id]);
  const readProject = useCallback(() => (registry === null ? null : registry.snapshot().projectId), [registry]);
  const resolved = useSyncExternalStore(subscribe, readService, readService);
  const project = useSyncExternalStore(subscribe, readProject, readProject);
  return useMemo(() => {
    if (resolved === null || registry === null || bridge === null || project === null) {
      return null;
    }
    if (accepts !== null && !accepts(resolved.definition.version)) {
      return null;
    }
    return openService(bridge, registry, project, resolved) as ServiceTypes[K] | null;
  }, [resolved, registry, bridge, project, accepts]);
}

/** The opened services, by bridge, definition and project. */
const opened = new WeakMap<HostBridge, WeakMap<ServiceDefinition, Map<string, object | null>>>();

/**
 * Returns the guarded service of a definition in a project, creating it the first time.
 *
 * @param bridge - the host's bridge
 * @param registry - the slot registry, which records failures
 * @param projectId - the project
 * @param resolved - the service and its provider
 * @returns the guard, or `null` when creating the service failed
 */
function openService(bridge: HostBridge, registry: SlotRegistry, projectId: string, resolved: ResolvedService): object | null {
  let byDefinition = opened.get(bridge);
  if (byDefinition === undefined) {
    byDefinition = new WeakMap();
    opened.set(bridge, byDefinition);
  }
  let byProject = byDefinition.get(resolved.definition);
  if (byProject === undefined) {
    byProject = new Map();
    byDefinition.set(resolved.definition, byProject);
  }
  if (byProject.has(projectId)) {
    return byProject.get(projectId) ?? null;
  }
  const report = (error: unknown): void => {
    registry.report({ key: serviceKey(resolved.module.id), slot: resolved.id, module: resolved.module }, error);
  };
  const context = serviceContext(bridge, projectId, resolved.module.id);
  let service: object | null = null;
  try {
    const created: unknown = resolved.definition.create(context);
    if (typeof created === "object" && created !== null) {
      service = guard(created, resolved, report);
    } else {
      report(new Error(`create returned ${created === null ? "null" : typeof created}, not an object`));
    }
  } catch (error) {
    report(error);
  }
  if (service !== null) {
    // A failed creation is not kept, so the next use tries again; the failures it reports switch it off after five.
    byProject.set(projectId, service);
  }
  return service;
}

/** How many levels of `cause` {@link blamesModule} follows. */
const MAX_CAUSE_DEPTH = 8;

/**
 * Tells whether a rejected promise of a service call is the providing module's fault and counts for the circuit
 * breaker; see {@link HostProblemError} for the rule.
 *
 * @param error - what the promise rejected with
 * @returns `false` for a lost answer, an abort, a 4xx, 502, 503 or 504; `true` otherwise
 */
function blamesModule(error: unknown): boolean {
  let current: unknown = error;
  for (let depth = 0; depth <= MAX_CAUSE_DEPTH; depth++) {
    if (current instanceof HostProblemError) {
      const status = current.status;
      return !(status === 0 || (status >= 400 && status < 500) || status === 502 || status === 503 || status === 504);
    }
    if (typeof current === "object" && current !== null && (current as { readonly name?: unknown }).name === "AbortError") {
      return false;
    }
    current = current instanceof Error ? current.cause : undefined;
  }
  return true;
}

/**
 * Builds the facade the callers of a host's service get: a fresh, frozen object with one property per property of the
 * host's object and its prototypes, so that nothing of the host's object, frozen or not, reaches a caller directly.
 *
 * @remarks
 * A function becomes a wrapper that calls it on the host's object: a throw or a rejected promise is reported against
 * the host and turned into a {@link ServiceError}; a function the host returns, such as an unsubscribe function, is
 * wrapped the same way. Any other property becomes a getter that reads the host's property each time, so a throwing
 * getter of the host is contained too. The facade itself cannot be changed.
 *
 * @param target - the host's object
 * @param resolved - the service and its provider
 * @param report - records a failure against the host
 * @returns the facade
 */
function guard(target: object, resolved: ResolvedService, report: (error: unknown) => void): object {
  const fail = (call: string, error: unknown, rejected: boolean): ServiceError => {
    if (!rejected || blamesModule(error)) {
      report(error);
    }
    return new ServiceError(resolved.module.id, resolved.id, call, error);
  };
  const wrap = (call: string, fn: (...parameters: unknown[]) => unknown, self: object): ((...args: unknown[]) => unknown) =>
    (...args: unknown[]): unknown => {
      let result: unknown;
      try {
        result = fn.apply(self, args);
      } catch (error) {
        throw fail(call, error, false);
      }
      if (result instanceof Promise) {
        return result.catch((error: unknown) => {
          throw fail(call, error, true);
        });
      }
      if (typeof result === "function") {
        return wrap(`${call}()`, result as (...parameters: unknown[]) => unknown, self);
      }
      return result;
    };
  const facade: Record<PropertyKey, unknown> = {};
  for (let owner: object | null = target; owner !== null && owner !== Object.prototype; owner = Object.getPrototypeOf(owner) as object | null) {
    for (const key of Reflect.ownKeys(owner)) {
      if (key === "constructor" || Object.hasOwn(facade, key)) {
        continue;
      }
      const call = String(key);
      const descriptor = Object.getOwnPropertyDescriptor(owner, key);
      if (descriptor !== undefined && "value" in descriptor && typeof descriptor.value === "function") {
        Object.defineProperty(facade, key, {
          value: wrap(call, descriptor.value as (...parameters: unknown[]) => unknown, target),
          enumerable: descriptor.enumerable ?? false,
        });
        continue;
      }
      Object.defineProperty(facade, key, {
        get: (): unknown => {
          let value: unknown;
          try {
            value = Reflect.get(target, key);
          } catch (error) {
            throw fail(call, error, false);
          }
          return typeof value === "function" ? wrap(call, value as (...parameters: unknown[]) => unknown, target) : value;
        },
        enumerable: descriptor?.enumerable ?? false,
      });
    }
  }
  return Object.freeze(facade);
}

/**
 * Makes the context a host's service is created with in one project.
 *
 * @param bridge - the host's bridge
 * @param projectId - the project
 * @param moduleId - the providing module
 * @returns the frozen context
 */
function serviceContext(bridge: HostBridge, projectId: string, moduleId: string): ServiceContext {
  return Object.freeze({
    projectId,
    moduleId,
    assets: createAssetReader(bridge.assets?.() ?? null, projectId),
    documents: <T>(type: DocumentTypeRef<T>): Promise<readonly ServiceDocument<T>[]> =>
      type.module !== moduleId ? Promise.resolve(Object.freeze([])) : readDocuments(bridge, projectId, type),
    subscribe: (listener: () => void): (() => void) => bridge.subscribeProjectWork(projectId, listener),
    parts: (type: DocumentTypeRef<unknown>, documentId: string, request: PartsReadRequest): Promise<PartsRead | null> =>
      type.module !== moduleId ? Promise.resolve(null) : readOwnParts(bridge, projectId, type, documentId, request),
  });
}

/**
 * Reads the head and some parts of one of the host's documents, answering `null` for one the person cannot read or
 * one of another type.
 *
 * @param bridge - the host's bridge
 * @param projectId - the project
 * @param type - the host's document type
 * @param documentId - the document
 * @param request - the keys and whether to read the head
 * @returns the read, or `null`
 * @throws Error, as a rejected promise, when the server refuses otherwise or cannot be reached
 */
export async function readOwnParts(
  bridge: HostBridge,
  projectId: string,
  type: DocumentTypeRef<unknown>,
  documentId: string,
  request: PartsReadRequest,
): Promise<PartsRead | null> {
  const result = await bridge.readParts(projectId, documentId, { keys: [...request.keys], head: request.head });
  if (result.kind === "problem") {
    if (result.problem === "gone" || result.problem === "forbidden") {
      return null;
    }
    throw new HostProblemError(result.problem, result.status, `The parts of document ${documentId} could not be read: ${result.problem} (${result.status}) ${result.message}`, documentId);
  }
  const summary = result.read.summary;
  return summary.module === type.module && summary.type === type.name ? result.read : null;
}

/** The parsed content of what was read, by the type's options; a read that nobody holds any more takes it along. */
const parsed = new WeakMap<object, WeakMap<object, unknown>>();

/**
 * Parses the content of a document, once for all calls that share the read. A caller that asks for hundreds of entries
 * of one document at once would otherwise parse the whole document for each of them.
 *
 * @param type - the document type
 * @param content - the content as it was read
 * @returns the parsed content
 * @throws whatever the type's `parse` throws
 */
function parsedOnce<T>(type: DocumentTypeRef<T>, content: unknown): T {
  const { options } = type;
  if (options.parse === undefined) return content as T;
  if (typeof content !== "object" || content === null) return options.parse(content);
  let byType = parsed.get(content);
  if (byType === undefined) {
    byType = new WeakMap();
    parsed.set(content, byType);
  }
  if (!byType.has(options)) byType.set(options, options.parse(content));
  return byType.get(options) as T;
}

/**
 * Reads every document of a type that the project's listing holds.
 *
 * @remarks
 * A document that is gone or that the person may not read is left out, and so is one whose content does not parse.
 * Any other failed read (no answer, a 5xx, a 401, a refusal such as a 400) rejects the whole read with a
 * {@link HostProblemError}, so that nobody takes "not read" for "empty"; the breaker does not count it against the
 * module when the server did not answer or refused.
 *
 * @param bridge - the host's bridge
 * @param projectId - the project
 * @param type - the document type
 * @returns the documents that could be read and parsed, ordered by name and then id
 */
async function readDocuments<T>(bridge: HostBridge, projectId: string, type: DocumentTypeRef<T>): Promise<readonly ServiceDocument<T>[]> {
  const listed = (await listing(bridge, projectId))
    .filter((summary) => summary.module === type.module && summary.type === type.name);
  const reads = await Promise.all(listed.map((summary) => readAt(bridge, projectId, summary)));
  const documents: ServiceDocument<T>[] = [];
  let failed: HostProblemError | undefined;
  listed.forEach((summary, index) => {
    const read = reads[index];
    if (read === undefined) {
      return;
    }
    if (!read.ok) {
      if (read.problem !== undefined && read.problem !== "gone" && read.problem !== "forbidden") {
        failed ??= new HostProblemError(read.problem, read.status ?? 0, `The document ${summary.id} could not be read: ${read.problem} (${read.status ?? 0})`, summary.id);
      }
      return;
    }
    try {
      const content = parsedOnce(type, read.content);
      documents.push(Object.freeze({ id: summary.id, name: summary.name, content }));
    } catch {
      // A document that does not parse is left out, as the context promises.
    }
  });
  if (failed !== undefined) {
    throw failed;
  }
  documents.sort((left, right) => compare(left.name, right.name) || compare(left.id, right.id));
  return Object.freeze(documents);
}

/**
 * Waits until the project's documents are listed, at most {@link LISTING_TIMEOUT_MS}.
 *
 * @param bridge - the host's bridge
 * @param projectId - the project
 * @returns the listed documents
 * @throws Error, as a rejected promise, when the listing failed or did not come in time, so the service's call fails
 *   and the failure is reported instead of answering as if the project had no documents
 */
function listing(bridge: HostBridge, projectId: string): Promise<readonly DocumentSummaryView[]> {
  const now = bridge.projectWork(projectId);
  if (now.status === "ready") {
    return Promise.resolve(now.documents);
  }
  if (now.status === "error") {
    return Promise.reject(new HostProblemError("network", 0, `The documents of project ${projectId} could not be listed`));
  }
  return new Promise((resolve, reject) => {
    let done = false;
    let stop: () => void = () => undefined;
    let cancel: () => void = () => undefined;
    const finish = (settle: () => void): void => {
      if (!done) {
        done = true;
        stop();
        cancel();
        settle();
      }
    };
    stop = bridge.subscribeProjectWork(projectId, () => {
      const work = bridge.projectWork(projectId);
      if (work.status === "ready") {
        finish(() => resolve(work.documents));
      } else if (work.status === "error") {
        finish(() => reject(new HostProblemError("network", 0, `The documents of project ${projectId} could not be listed`)));
      }
    });
    cancel = bridge.clock.schedule(
      () => finish(() => reject(new HostProblemError("network", 0, `The documents of project ${projectId} were not listed in ${LISTING_TIMEOUT_MS} ms`))),
      LISTING_TIMEOUT_MS,
    );
    if (done) {
      stop();
      cancel();
    }
  });
}

/**
 * Compares two texts by their code units.
 *
 * @param left - one text
 * @param right - the other text
 * @returns -1, 0 or 1
 */
function compare(left: string, right: string): number {
  return left < right ? -1 : left > right ? 1 : 0;
}

/**
 * Reads a version range into a test of versions.
 *
 * @param range - the range, comparators separated by single spaces
 * @returns whether a version is in the range
 * @throws Error if the text is not a range
 */
export function parseRange(range: string): (version: string) => boolean {
  const comparators = range.split(" ").map((part) => comparator(part, range));
  return (version: string) => {
    const parsed = parseVersion(version);
    return parsed !== null && comparators.every((test) => test(parsed));
  };
}

/**
 * Reads one comparator of a range.
 *
 * @param text - the comparator
 * @param range - the whole range, for the message
 * @returns the test
 * @throws Error if the comparator is not one
 */
function comparator(text: string, range: string): (version: readonly number[]) => boolean {
  const match = /^(\^|~|>=|<=|>|<|=)?(.*)$/.exec(text);
  const operator = match?.[1] ?? "=";
  const target = parseVersion(match?.[2] ?? "", operator === "^" || operator === "~");
  if (target === null) {
    throw new Error(`useService: "${range}" is not a version range such as ^1.2`);
  }
  const [major = 0, minor = 0, patch = 0] = target;
  switch (operator) {
    case "^":
      return (version) => order(version, target) >= 0
        && (major > 0 ? version[0] === major : minor > 0 ? version[0] === 0 && version[1] === minor
          : order(version, [0, 0, patch]) === 0);
    case "~":
      return (version) => order(version, target) >= 0 && version[0] === major && version[1] === minor;
    case ">=":
      return (version) => order(version, target) >= 0;
    case "<=":
      return (version) => order(version, target) <= 0;
    case ">":
      return (version) => order(version, target) > 0;
    case "<":
      return (version) => order(version, target) < 0;
    default:
      return (version) => order(version, target) === 0;
  }
}

/**
 * Reads a version, `MAJOR.MINOR.PATCH`, or `MAJOR.MINOR` and `MAJOR` where allowed.
 *
 * @param text - the text
 * @param partial - whether the minor and the patch may be left out
 * @returns the three numbers, or `null` when the text is not a version
 */
function parseVersion(text: string, partial = true): readonly number[] | null {
  const match = /^(0|[1-9][0-9]{0,5})(?:\.(0|[1-9][0-9]{0,5}))?(?:\.(0|[1-9][0-9]{0,5}))?$/.exec(text);
  if (match === null || (!partial && match[3] === undefined)) {
    return null;
  }
  return [Number(match[1]), Number(match[2] ?? 0), Number(match[3] ?? 0)];
}

/**
 * Orders two versions.
 *
 * @param left - one version
 * @param right - the other version
 * @returns a negative number, zero or a positive number
 */
function order(left: readonly number[], right: readonly number[]): number {
  return (left[0] ?? 0) - (right[0] ?? 0) || (left[1] ?? 0) - (right[1] ?? 0) || (left[2] ?? 0) - (right[2] ?? 0);
}
