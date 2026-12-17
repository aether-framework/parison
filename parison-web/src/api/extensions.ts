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
 * Typed functions for what module views read about the project beyond documents: the contributions to described
 * extension points, and "used in" for the reference kinds modules declare.
 *
 * @packageDocumentation
 */

import { parseSlotId } from "@parison/module-sdk";

import { request } from "./client.ts";

/** One contribution to a described extension point, as the server describes it. */
export interface DescribedItem {
  /** The id of the contributing module. */
  readonly contributor: string;
  /** What the owning module tells the browser about the contribution. */
  readonly data: unknown;
}

/** The answer of `GET /api/v1/projects/{projectId}/extensions/{owner}/{name}@{major}`. */
export interface Described {
  /** The point's id, `<owner>/<name>@<major>`. */
  readonly point: string;
  /** The contributions of the modules enabled in the project, ordered by contributor id. */
  readonly items: readonly DescribedItem[];
}

/** A document that holds a reference, as "used in" names it. */
export interface ReferenceUser {
  /** The document id. */
  readonly id: string;
  /** The id of the module that owns its type. */
  readonly module: string;
  /** Its document type. */
  readonly type: string;
  /** Its name. */
  readonly name: string;
  /** The folder it sits in; `null` at the top of the project. */
  readonly folder: string | null;
  /** The folder names from the top down, joined by " › "; empty at the top. */
  readonly location: string;
}

/** The answer of `GET /api/v1/projects/{projectId}/references/uses`. */
export interface ReferenceUses {
  /** Whether a document uses the target; for a module's own kind, only a document the person sees counts. */
  readonly inUse: boolean;
  /** The documents the person sees that use it, each once, ordered by name. */
  readonly documents: readonly ReferenceUser[];
  /** Whether a deleted document that an undo may still bring back uses it. */
  readonly inTrash: boolean;
}

/**
 * Returns the address of a described extension point's contributions.
 *
 * @example
 * ```ts
 * extensionPath("p1", "acme.tilemap/object-kinds@1"); // "/api/v1/projects/p1/extensions/acme.tilemap/object-kinds@1"
 * ```
 *
 * @param projectId - the project
 * @param pointId - the point, `<owner>/<name>@<major>`
 * @returns the address
 * @throws Error if the point id is not one
 */
export function extensionPath(projectId: string, pointId: string): string {
  const address = parseSlotId(pointId);
  if (address === null) {
    throw new Error(`"${pointId}" is not an extension point id such as acme.tilemap/object-kinds@1`);
  }
  return `/api/v1/projects/${encodeURIComponent(projectId)}/extensions/${address.owner}/${address.name}@${address.major}`;
}

/**
 * Returns the address of the uses of a target of a reference kind.
 *
 * @example
 * ```ts
 * referenceUsesPath("p1", "acme.tilemap/location", "m1#door"); // "/api/v1/projects/p1/references/uses?kind=acme.tilemap%2Flocation&target=m1%23door"
 * ```
 *
 * @param projectId - the project
 * @param kind - the reference kind
 * @param target - the target
 * @returns the address, kind and target encoded
 */
export function referenceUsesPath(projectId: string, kind: string, target: string): string {
  const parameters = new URLSearchParams({ kind, target });
  return `/api/v1/projects/${encodeURIComponent(projectId)}/references/uses?${parameters.toString()}`;
}

/**
 * Reads what the modules enabled in a project contribute to a described extension point.
 *
 * @param projectId - the project
 * @param pointId - the point
 * @param signal - aborts the request
 * @returns the contributions
 * @throws `ApiError` with 404 if the project does not exist for the person or no installed, active module declares
 *   a described point of this id
 */
export function getExtensions(projectId: string, pointId: string, signal?: AbortSignal): Promise<Described> {
  return request("GET", extensionPath(projectId, pointId), undefined, signal);
}

/**
 * Reads which documents the person sees use a target of a declared reference kind.
 *
 * @param projectId - the project
 * @param kind - the reference kind
 * @param target - the target
 * @param signal - aborts the request
 * @returns the uses
 * @throws `ApiError` with 404 if no installed module declares the kind, 422 if the kind or the target is blank or
 *   longer than 255 characters
 */
export function getReferenceUses(projectId: string, kind: string, target: string, signal?: AbortSignal): Promise<ReferenceUses> {
  return request("GET", referenceUsesPath(projectId, kind, target), undefined, signal);
}

/**
 * Reads which documents the person sees use the objects of some layers of a document, as the server judges it when the
 * layers are deleted.
 *
 * @param projectId - the project
 * @param documentId - the document
 * @param kind - the object kind's name, such as `objects`
 * @param layers - the layer ids, 1 to 100
 * @returns the uses
 * @throws `ApiError` with 404 if the document does not exist for the person, 422 if its type stores no such kind or no
 *   layer or too many are named
 */
export function getLayerUses(projectId: string, documentId: string, kind: string, layers: readonly string[]): Promise<ReferenceUses> {
  const parameters = new URLSearchParams([["kind", kind], ...layers.map((layer) => ["layer", layer])]);
  return request(
    "GET",
    `/api/v1/projects/${encodeURIComponent(projectId)}/documents/${encodeURIComponent(documentId)}/parts/layer-uses?${parameters.toString()}`,
  );
}
