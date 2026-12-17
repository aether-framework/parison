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
 * The contributions to described extension points and "used in" for declared reference kinds, as the shell hands
 * them to module views: the server's endpoints, turned into the SDK's shapes.
 *
 * @remarks
 * Nothing here knows a module or a point: the owner of a point decides what its description holds, and the SDK's
 * hooks share the answers in the page.
 *
 * @packageDocumentation
 */

import type { DescribedContribution, ReferenceUsesAnswer } from "@parison/module-sdk/host";

import { ApiError } from "../../api/client.ts";
import { getExtensions, getLayerUses, getReferenceUses, type Described, type ReferenceUses } from "../../api/extensions.ts";

/**
 * The requests the bridge makes for described points and reference uses; tests pass their own.
 */
export interface ExtensionRequests {
  /**
   * Reads the contributions to a described point.
   *
   * @param projectId - the project
   * @param pointId - the point
   * @param signal - aborts the request
   * @returns the server's answer
   */
  readonly extensions: (projectId: string, pointId: string, signal?: AbortSignal) => Promise<Described>;
  /**
   * Reads the uses of a target of a reference kind.
   *
   * @param projectId - the project
   * @param kind - the reference kind
   * @param target - the target
   * @param signal - aborts the request
   * @returns the server's answer
   */
  readonly referenceUses: (projectId: string, kind: string, target: string, signal?: AbortSignal) => Promise<ReferenceUses>;
  /**
   * Reads the uses of the objects of some layers.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param kind - the object kind's name
   * @param layers - the layer ids
   * @returns the server's answer
   */
  readonly layerUses: (projectId: string, documentId: string, kind: string, layers: readonly string[]) => Promise<ReferenceUses>;
}

/** The requests against the real server. */
export const SERVER_EXTENSIONS: ExtensionRequests = {
  extensions: getExtensions,
  referenceUses: getReferenceUses,
  layerUses: getLayerUses,
};

/**
 * Tells whether a request failed because the server does not know what it asked about.
 *
 * @param error - what the request rejected with
 * @returns `true` for a 404
 */
function notFound(error: unknown): boolean {
  return error instanceof ApiError && error.status === 404;
}

/**
 * Reads the contributions to a described point in the SDK's shape.
 *
 * @param requests - the requests
 * @param projectId - the project
 * @param pointId - the point
 * @param signal - aborts the request
 * @returns the contributions in the server's order, or `null` when no installed, active module declares the point
 * @throws ApiError if the server refuses otherwise or cannot be reached
 */
export async function readExtensions(
  requests: ExtensionRequests,
  projectId: string,
  pointId: string,
  signal?: AbortSignal,
): Promise<readonly DescribedContribution[] | null> {
  try {
    const described = await requests.extensions(projectId, pointId, signal);
    return described.items.map((item) => ({ contributor: item.contributor, data: item.data }));
  } catch (error) {
    if (notFound(error)) {
      return null;
    }
    throw error;
  }
}

/**
 * Puts uses into the SDK's shape.
 *
 * @param uses - the server's answer
 * @returns the answer without what modules do not need
 */
function answerOf(uses: ReferenceUses): ReferenceUsesAnswer {
  return {
    inUse: uses.inUse,
    inTrash: uses.inTrash,
    documents: uses.documents.map((document) => ({
      id: document.id,
      module: document.module,
      type: document.type,
      name: document.name,
      location: document.location,
    })),
  };
}

/**
 * Reads the uses of a target in the SDK's shape.
 *
 * @param requests - the requests
 * @param projectId - the project
 * @param kind - the reference kind
 * @param target - the target
 * @param signal - aborts the request
 * @returns the uses, or `null` when no installed module declares the kind
 * @throws ApiError if the server refuses otherwise or cannot be reached
 */
export async function readReferenceUses(
  requests: ExtensionRequests,
  projectId: string,
  kind: string,
  target: string,
  signal?: AbortSignal,
): Promise<ReferenceUsesAnswer | null> {
  try {
    const uses = await requests.referenceUses(projectId, kind, target, signal);
    return answerOf(uses);
  } catch (error) {
    if (notFound(error)) {
      return null;
    }
    throw error;
  }
}

/**
 * Reads the uses of the objects of some layers in the SDK's shape.
 *
 * @param requests - the requests
 * @param projectId - the project
 * @param documentId - the document
 * @param kind - the object kind's name
 * @param layers - the layer ids
 * @returns the uses
 * @throws ApiError if the server refuses or cannot be reached
 */
export async function readLayerUses(
  requests: ExtensionRequests,
  projectId: string,
  documentId: string,
  kind: string,
  layers: readonly string[],
): Promise<ReferenceUsesAnswer> {
  return answerOf(await requests.layerUses(projectId, documentId, kind, layers));
}
