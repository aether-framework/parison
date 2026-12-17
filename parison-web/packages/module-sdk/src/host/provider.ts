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
 * The provider that connects the SDK's hooks to the shell's bridge.
 *
 * @packageDocumentation
 */

import { createElement, type ReactElement, useLayoutEffect } from "react";

import type { HostProviderProps } from "../contracts/host.ts";
import { attachBridge, HostContext } from "./bridge-helpers.ts";

/**
 * Makes the shell's bridge available to every SDK hook below it; the shell renders it once around its whole tree.
 *
 * @remarks
 * The bridge must stay the same object for the provider's lifetime; a new bridge remounts nothing but is a bug.
 *
 * While mounted, the provider's bridge is also the one that code outside React reaches: a module's
 * `messages.translate` in a document type's `validate` translates through it. With several providers mounted, the
 * one mounted last is used.
 *
 * @param props - the bridge and the shell
 * @returns the provider
 */
export function HostProvider(props: HostProviderProps): ReactElement {
  const { bridge, children } = props;
  useLayoutEffect(() => attachBridge(bridge), [bridge]);
  return createElement(HostContext.Provider, { value: bridge }, children);
}
