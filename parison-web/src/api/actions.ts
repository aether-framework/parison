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
 * Typed function for running an action of a module's server code as the signed-in person.
 *
 * @packageDocumentation
 */

import { request } from "./client.ts";

/** The body of `POST /api/v1/projects/{projectId}/modules/{module}/actions/{name}`. */
export interface ActionRunBody {
  /** The version of input and output the caller was built against. */
  readonly version: number;
  /** The input, a JSON object that fits the action's input record. */
  readonly input: unknown;
}

/** The answer of `POST /api/v1/projects/{projectId}/modules/{module}/actions/{name}`. */
export interface ActionAnswer {
  /** The output, a JSON object that fits the action's output record. */
  readonly output: unknown;
  /** How many changes were stored, all under the signed-in person. */
  readonly stored: number;
}

/** The requests the bridge sends to run actions; a seam for tests. */
export interface ActionRequests {
  /**
   * Runs one action.
   *
   * @param projectId - the project
   * @param module - the id of the module that offers the action
   * @param name - the action's name within the module
   * @param body - version and input
   * @returns the answer
   * @throws {@link ApiError} if the server refuses the run, the action fails or the server is unreachable
   */
  readonly run: (projectId: string, module: string, name: string, body: ActionRunBody) => Promise<ActionAnswer>;
}

/** The requests to the server's action endpoint. */
export const SERVER_ACTIONS: ActionRequests = {
  run: (projectId, module, name, body) =>
    request<ActionAnswer>(
      "POST",
      `/api/v1/projects/${encodeURIComponent(projectId)}/modules/${encodeURIComponent(module)}/actions/`
        + encodeURIComponent(name),
      body,
    ),
};

/**
 * Splits an action id into the module that offers it and its name: the module is everything before the last dot.
 *
 * @example
 * ```ts
 * splitActionId("acme.dialogue.key_rename"); // { module: "acme.dialogue", name: "key_rename" }
 * ```
 *
 * @param actionId - the action's id, `<module>.<name>`
 * @returns module and name
 * @throws Error if the id has no dot, or nothing before or after the last one
 */
export function splitActionId(actionId: string): { readonly module: string; readonly name: string } {
  const dot = actionId.lastIndexOf(".");
  if (dot <= 0 || dot === actionId.length - 1) {
    throw new Error(`${actionId} is not an action id of the form <module>.<name>; nothing was changed.`);
  }
  return { module: actionId.slice(0, dot), name: actionId.slice(dot + 1) };
}

/**
 * Runs an action of a module and resolves with its output; the server's refusal reaches the caller as the
 * {@link ApiError} carrying its sentence.
 *
 * @param requests - the requests to send
 * @param projectId - the project
 * @param actionId - the action's id, `<module>.<name>`
 * @param version - the version of input and output the caller was built against
 * @param input - the input
 * @returns the output
 * @throws {@link ApiError} if the server refuses the run, the action fails or the server is unreachable; Error for an
 *   id that is not an action id
 */
export async function runAction(
  requests: ActionRequests,
  projectId: string,
  actionId: string,
  version: number,
  input: unknown,
): Promise<unknown> {
  const { module, name } = splitActionId(actionId);
  const answer = await requests.run(projectId, module, name, { version, input });
  return answer.output;
}
