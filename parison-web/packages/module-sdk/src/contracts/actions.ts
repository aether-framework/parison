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
 * The shapes of module actions: typed operations a module's server code offers its own browser code.
 *
 * @packageDocumentation
 */

/**
 * The form of an action id: the module id, a dot and the action's name.
 *
 * @example
 * ```ts
 * ACTION_ID_PATTERN.test("acme.dialogue.key_rename"); // true
 * ACTION_ID_PATTERN.test("key_rename");               // false: no module
 * ```
 *
 * @category Actions
 */
export const ACTION_ID_PATTERN: RegExp =
  /^(?=.{1,64}$)[a-z][a-z0-9]*(-[a-z0-9]+)*(\.[a-z][a-z0-9]*(-[a-z0-9]+)*)+\.[a-z][a-z0-9_]{0,47}$/;

/**
 * Names one action of a module together with the version of its input and output.
 *
 * @remarks
 * The browser code declares the reference once, next to the records it exchanges, and passes it to every call; the
 * types `I` and `O` then follow from the reference. The version is raised by the module with every change to the
 * records that browser code of an older version would misread; the server refuses a call of another version.
 *
 * @typeParam I - the input the action takes
 * @typeParam O - the output the action answers with
 * @category Actions
 */
export interface ActionRef<I, O> {
  /** The action's id, `<module>.<name>`. */
  readonly id: string;
  /** The version of input and output, at least 1. */
  readonly version: number;
  /**
   * Never set; carries the input and output types so that a call is typed by its reference alone.
   */
  readonly types?: { readonly input: I; readonly output: O };
}

/**
 * Declares a reference to an action.
 *
 * @example
 * ```ts
 * interface RenameKey { readonly from: string; readonly to: string }
 * interface RenamedKey { readonly changed: number }
 * const KEY_RENAME = actionRef<RenameKey, RenamedKey>("acme.dialogue.key_rename", 1);
 * ```
 *
 * @typeParam I - the input the action takes
 * @typeParam O - the output the action answers with
 * @param id - the action's id, matching {@link ACTION_ID_PATTERN}
 * @param version - the version of input and output, a whole number of at least 1
 * @returns the reference
 * @throws TypeError if the id or the version has the wrong form
 * @category Actions
 */
export function actionRef<I, O>(id: string, version: number): ActionRef<I, O> {
  if (!ACTION_ID_PATTERN.test(id)) {
    throw new TypeError(`The action id ${JSON.stringify(id)} is not of the form <module>.<name>, such as `
      + `"acme.dialogue.key_rename"`);
  }
  if (!Number.isInteger(version) || version < 1) {
    throw new TypeError(`The version of the action ${id} must be a whole number of at least 1, not ${version}`);
  }
  return Object.freeze({ id, version });
}

/**
 * Runs an action on the server and resolves with its output.
 *
 * @remarks
 * The promise rejects when the server refuses the call, for a version it does not know, input that does not fit or a
 * failure the action reports; the rejection carries the server's message.
 *
 * @typeParam I - the input the action takes
 * @typeParam O - the output the action answers with
 * @category Actions
 */
export type ActionRunner = <I, O>(action: ActionRef<I, O>, input: I) => Promise<O>;
