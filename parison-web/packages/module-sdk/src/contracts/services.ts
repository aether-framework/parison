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
 * The shapes of module services in the browser: objects a host module's bundle provides so that other modules' views
 * can read the host's data, and the context a host's service is created with.
 *
 * @packageDocumentation
 */

import type { AssetReader } from "./assets.ts";
import type { DocumentTypeRef } from "./module.ts";
import type { ProblemKind } from "./protocol.ts";
import type { PartsRead, PartsReadRequest } from "./parts.ts";
import type { ModulePresence } from "./slots.ts";

/**
 * Every service's type, by service id.
 *
 * @remarks
 * The interface is empty in the SDK itself. A module that provides a service declares its id and its type by
 * declaration merging, in the types-only file it publishes for other modules, exactly as it declares its slots in
 * `SlotTypes`. Once a service is declared, {@link ServiceId} includes it, and `defineService` and `useService` check the
 * value against its type.
 *
 * A service id has the form of a slot id, `<owner>/<name>@<major>`: the owner is the providing module, the major is
 * part of the id. An additive change, such as a new function, keeps the major and raises the minor of the version the
 * host provides; anything else is a new major.
 *
 * @example
 * ```ts
 * // core.tilemap: src/api.ts
 * export interface Locations { readonly ofKind: (kind: string) => Promise<readonly Location[]> }
 * declare module "@parison/module-sdk" {
 *   interface ServiceTypes {
 *     "core.tilemap/locations@1": Locations;
 *   }
 * }
 * ```
 *
 * @category Contributions
 */
// An empty interface is the point: providers add their services to it by declaration merging.
// eslint-disable-next-line @typescript-eslint/no-empty-object-type
export interface ServiceTypes {}

/**
 * The id of a service that has been declared in {@link ServiceTypes}.
 *
 * @category Contributions
 */
export type ServiceId = keyof ServiceTypes & string;

/**
 * What a service gives: the service's type when the service is declared in {@link ServiceTypes}, otherwise
 * `unknown`.
 *
 * @typeParam K - the service id
 * @category Contributions
 */
export type ServiceValue<K extends string> = K extends ServiceId ? ServiceTypes[K] : unknown;

/**
 * One of the host's own documents, as a service reads it.
 *
 * @typeParam T - the content type
 * @category Contributions
 */
export interface ServiceDocument<T> {
  /** The document id. */
  readonly id: string;
  /** The name people see. */
  readonly name: string;
  /** The content, parsed with the type's `parse`. */
  readonly content: T;
}

/**
 * What a host's service is created with: the project, and the host's own documents as the person signed in may see
 * them.
 *
 * @remarks
 * The documents come from the project's listing of documents, which holds only the documents the person may see, so
 * a document in a folder hidden from them does not exist for the service. A service reads only its own module's
 * types; another type gives an empty list.
 *
 * The context does not say which module calls: one service object is created per project and shared by every caller
 * in the page. A browser service therefore answers the same to every module and cannot hand a module only its own
 * data, such as the payloads it keeps in the host's documents; such answers belong to the server's services, whose
 * calls carry the calling module. Within the page the boundary is a convention of the SDK, not a security boundary:
 * every bundle runs in the same page.
 *
 * @category Contributions
 */
export interface ServiceContext {
  /** The project the service answers for. */
  readonly projectId: string;
  /** The id of the providing module. */
  readonly moduleId: string;
  /** The project's images and sounds, as the person signed in sees them. */
  readonly assets: AssetReader;
  /**
   * Reads every document of one of the host's own types.
   *
   * @remarks
   * Waits until the project's documents are listed, at most five seconds, then reads each document of the type once,
   * sharing the reads with every other reader in the page. A document that is gone, that the person may not read, or
   * whose content does not parse is left out. When the listing fails or does not come in time, or any other read
   * fails (no answer, a 5xx, a 401, another refusal), the promise rejects with a {@link HostProblemError}, so the service's call fails, the failure is
   * reported against the host when it is the host's fault, and no caller takes the project for empty.
   *
   * @typeParam T - the content type
   * @param type - one of the providing module's document types
   * @returns the documents, ordered by name and then by id
   */
  documents<T>(type: DocumentTypeRef<T>): Promise<readonly ServiceDocument<T>[]>;
  /**
   * Reads the head and some parts of one of the host's own documents stored in parts, without reading it whole.
   *
   * @remarks
   * This is how a service answers a question about a small piece of a large document, such as one cell of a map. The
   * read goes to the server as the person signed in, so a document they may not see answers `null`, exactly like one
   * that does not exist; so does a document of another module's type or another of the host's types than `type`.
   * The read answers at most `PART_LIMITS.maxKeysPerRead` keys at once and lists those beyond its size budget in
   * `omitted`; ask again for them.
   *
   * @example
   * ```ts
   * const read = await context.parts(MAP, mapId, { keys: ["tiles/ground/0,0"], head: true });
   * if (read === null) return null;
   * ```
   *
   * @param type - one of the providing module's document types, stored in parts
   * @param documentId - the document
   * @param request - the keys, and whether to read the head
   * @returns the head and the parts in the current data version, or `null` when the document does not exist, the
   *   person may not see it, or it is not of `type`; it rejects when the read fails otherwise
   */
  parts(type: DocumentTypeRef<unknown>, documentId: string, request: PartsReadRequest): Promise<PartsRead | null>;
  /**
   * Listens for changes of the project's documents, so a service can tell its callers to ask again.
   *
   * @param listener - called after a document was added, changed or removed
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void;
}

/**
 * A service a module provides to other modules' code in the browser, created with `defineService` and listed in the
 * module's `services`.
 *
 * @typeParam K - the service id
 * @category Contributions
 */
export interface ServiceDefinition<K extends string = string> {
  /** The service id, `<owner>/<name>@<major>`; the owner is the providing module. */
  readonly id: K;
  /** The version the module provides, `MAJOR.MINOR` or `MAJOR.MINOR.PATCH`, whose major is the id's. */
  readonly version: string;
  /**
   * Creates the service for one project.
   *
   * @remarks
   * Called once per project the first time a module asks for the service there; the result is kept for the session.
   * Its functions may return values or promises.
   *
   * @param context - the project and the host's documents
   * @returns the service
   */
  readonly create: (context: ServiceContext) => ServiceValue<K>;
}

/**
 * A service as the slot registry offers it: provided by a present module.
 */
export interface ResolvedService {
  /** The service id. */
  readonly id: string;
  /** The providing module. */
  readonly module: ModulePresence;
  /** The definition the module provides. */
  readonly definition: ServiceDefinition;
}

/**
 * Returns the key a service's failures are reported under, as if it were a contribution of its provider.
 *
 * @remarks
 * The slot registry records a failure of a service with this key and the service id as slot, so the failure log and
 * the circuit breaker treat it like a contribution's: five failures within a minute switch the service off for the
 * session. A rejected promise counts only when the module is at fault, see {@link HostProblemError}.
 *
 * @param provider - the providing module
 * @returns `<provider>:service`
 */
export function serviceKey(provider: string): string {
  return `${provider}:service`;
}

/**
 * Thrown, or a promise rejected with it, when a function of another module's service fails: the failure is the
 * providing module's, and it has been reported against it.
 *
 * @category Contributions
 */
export class ServiceError extends Error {
  /** The id of the providing module. */
  readonly provider: string;
  /** The service id. */
  readonly service: string;

  /**
   * Creates the error of a failed call.
   *
   * @param provider - the providing module
   * @param service - the service id
   * @param call - the name of the function that failed
   * @param cause - what the host threw or rejected with
   */
  constructor(provider: string, service: string, call: string, cause: unknown) {
    super(`The service ${service} of ${provider} failed in ${call}: ${cause instanceof Error ? cause.message : String(cause)}`, { cause });
    this.name = "ServiceError";
    this.provider = provider;
    this.service = service;
  }
}

/**
 * What a service's call rejects with when the server did not take a read the host's context made for it: the
 * context's `documents` listing and `parts` reads, and `useModuleParts`.
 *
 * @remarks
 * The error says whether the module is at fault, and the circuit breaker listens: a rejected promise of a service
 * call counts as a failure of the providing module, with five failures within a minute switching the service off for
 * the session, unless it is not the module's doing. Not counted are a lost or timed out request (`status` 0), every
 * 4xx answer (a refusal, also a 401 after a sign-out, a 409 or a 429), and 502, 503 and 504, which a proxy or an
 * overloaded server sends. Counted are everything the module throws itself, an answer that cannot be read, and every
 * other 5xx such as 500. The caller still gets every rejection unchanged.
 *
 * A module that wraps this error in its own keeps the rule: the breaker follows `cause` for up to eight levels and
 * decides by the first {@link HostProblemError} it meets, or by an `AbortError`. Never decide by the message.
 *
 * @category Contributions
 */
export class HostProblemError extends Error {
  /** The kind of problem the host reported. */
  readonly problem: ProblemKind;
  /** The HTTP status, `0` when no answer came. */
  readonly status: number;
  /** The id of the document whose read failed, when the failure belongs to one document; `undefined` otherwise. */
  readonly documentId?: string;

  /**
   * Creates the error.
   *
   * @param problem - the kind of problem
   * @param status - the HTTP status, `0` when no answer came
   * @param message - what went wrong, for logs
   * @param documentId - the document whose read failed, when the failure belongs to one document
   */
  constructor(problem: ProblemKind, status: number, message: string, documentId?: string) {
    super(message);
    this.name = "HostProblemError";
    this.problem = problem;
    this.status = status;
    if (documentId !== undefined) this.documentId = documentId;
  }
}
