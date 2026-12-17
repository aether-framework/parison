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
 * Running an action of the module's own server code from its browser code: one typed call, checked by the server like
 * every change a person makes.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useRef, useState } from "react";

import type { ActionRef } from "../contracts/actions.ts";
import { useActingModule, useViewScope } from "../host/bridge-helpers.ts";

/**
 * The state of the actions a component runs through {@link useAction}.
 *
 * @typeParam I - the input the action takes
 * @typeParam O - the output the action answers with
 * @category Actions
 */
export interface ActionState<I, O> {
  /**
   * Runs the action once and resolves with its output; it rejects with the server's sentence when the server refuses
   * the run or the action fails, in which case nothing was changed.
   */
  readonly run: (input: I) => Promise<O>;
  /** Whether a run of this component is still on its way. */
  readonly pending: boolean;
  /** Why the latest run failed, or `null` when it succeeded, runs, or none ran yet. */
  readonly error: Error | null;
}

/**
 * Runs one action of the module's own server code.
 *
 * @remarks
 * The server runs the action as the signed-in person: with the person's rights, never more, and all or nothing - when
 * the action fails or any of its changes is not allowed, nothing is changed. The changes are recorded in the history
 * under the person. A view may run only actions of its own module; to use another module's data, run an action of
 * the own module that runs one of the modules it depends on on the server. A component a module provides or
 * contributes into another module's view acts as that providing module, never as the host view's module, so it runs
 * the actions of the module that ships it. An action cannot change map objects or
 * cells: the server refuses such a run and changes nothing; change them through the document's parts in the view.
 *
 * `pending` and `error` describe this component's runs; the latest run decides `error`. A run that ends after the
 * component unmounted still settles its promise but changes no state.
 *
 * @example
 * ```tsx
 * const KEY_RENAME = actionRef<RenameKey, RenamedKey>("acme.dialogue.key_rename", 1);
 *
 * function RenameButton({ from, to }: { readonly from: string; readonly to: string }) {
 *   const rename = useAction(KEY_RENAME);
 *   return (
 *     <>
 *       <button disabled={rename.pending} onClick={() => void rename.run({ from, to }).catch(() => undefined)}>
 *         Rename
 *       </button>
 *       {rename.error !== null && <p role="alert">{rename.error.message}</p>}
 *     </>
 *   );
 * }
 * ```
 *
 * @typeParam I - the input the action takes
 * @typeParam O - the output the action answers with
 * @param action - the action, declared with `actionRef`
 * @returns the runner with its state
 * @throws Error if called outside a module view
 * @category Actions
 */
export function useAction<I, O>(action: ActionRef<I, O>): ActionState<I, O> {
  const { scope, bridge } = useViewScope("useAction");
  const projectId = scope.context.project.id;
  const moduleId = useActingModule() ?? scope.moduleId;
  const [running, setRunning] = useState(0);
  const [error, setError] = useState<Error | null>(null);
  const mounted = useRef(true);
  const latest = useRef(0);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);
  const run = useCallback(
    async (input: I): Promise<O> => {
      const ticket = ++latest.current;
      const settle = (failure: Error | null) => {
        if (mounted.current) {
          setRunning((count) => count - 1);
          if (ticket === latest.current) {
            setError(failure);
          }
        }
      };
      if (mounted.current) {
        setRunning((count) => count + 1);
        setError(null);
      }
      try {
        const output = await start(bridge.runAction?.bind(bridge), projectId, moduleId, action, input);
        settle(null);
        return output;
      } catch (thrown: unknown) {
        const failure = thrown instanceof Error ? thrown : new Error(String(thrown));
        settle(failure);
        throw failure;
      }
    },
    [bridge, projectId, moduleId, action],
  );
  return { run, pending: running > 0, error };
}

/**
 * Checks that the view may run the action and hands it to the host.
 *
 * @param runAction - the host's runner, or `undefined` for a host that runs no actions
 * @param projectId - the project
 * @param moduleId - the module that acts: the contributing module inside a contribution, else the view's
 * @param action - the action
 * @param input - the input
 * @returns the output
 * @throws Error, as a rejected promise, for an action of another module, a host without actions, or a refused or
 *   failed run
 */
async function start<I, O>(
  runAction: ((projectId: string, actionId: string, version: number, input: unknown) => Promise<unknown>) | undefined,
  projectId: string,
  moduleId: string,
  action: ActionRef<I, O>,
  input: I,
): Promise<O> {
  const name = action.id.startsWith(`${moduleId}.`) ? action.id.slice(moduleId.length + 1) : null;
  if (name === null || name.includes(".")) {
    throw new Error(`The module ${moduleId} may run only its own actions, and ${action.id} is not one of them; run an `
      + `action of ${moduleId} that runs it on the server.`);
  }
  if (runAction === undefined) {
    throw new Error("This Parison does not run module actions; nothing was changed.");
  }
  return (await runAction(projectId, action.id, action.version, input)) as O;
}
