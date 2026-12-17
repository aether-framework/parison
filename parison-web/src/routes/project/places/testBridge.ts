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
 * A small bridge for the tests of the places that modules feed: strings, preferences, the language focus, the
 * project's languages and permissions, in memory.
 *
 * @packageDocumentation
 */

import type { HostBridge } from "@parison/module-sdk/host";

/**
 * A preference write the test bridge recorded.
 */
export interface RecordedWrite {
  /** The project, or `null` for every project. */
  readonly projectId: string | null;
  /** The namespace. */
  readonly namespace: string;
  /** The key. */
  readonly key: string;
  /** The value. */
  readonly value: unknown;
  /** The module that wrote, `null` for the shell. */
  readonly module: string | null;
}

/**
 * The test bridge and what it recorded.
 */
export interface TestBridge {
  /** The bridge, typed as the host's. */
  readonly bridge: HostBridge;
  /** The preference writes, in order. */
  readonly writes: RecordedWrite[];
  /** The language focus per project. */
  readonly focus: Map<string, string | null>;
}

/**
 * Creates a test bridge.
 *
 * @param options - the strings by namespace, the project's languages and the person's role
 * @returns the bridge and its records
 */
export function createTestBridge(options: {
  readonly strings?: Readonly<Record<string, Readonly<Record<string, string>>>>;
  readonly languages?: readonly string[];
  readonly role?: "OWNER" | "ADMIN" | "EDITOR" | "COMMENTER" | "VIEWER";
}): TestBridge {
  const writes: RecordedWrite[] = [];
  const focus = new Map<string, string | null>();
  const stored = new Map<string, Readonly<Record<string, unknown>>>();
  const listeners = new Set<() => void>();
  const notify = (): void => listeners.forEach((listener) => listener());
  const subscribe = (listener: () => void): (() => void) => {
    listeners.add(listener);
    return () => listeners.delete(listener);
  };
  const languages = Object.freeze({ status: "ready" as const, languages: Object.freeze({ source: options.languages?.[0] ?? null, languages: options.languages ?? [] }) });
  const permissions = Object.freeze({ role: options.role ?? "OWNER", canEdit: options.role !== "VIEWER" && options.role !== "COMMENTER", canComment: options.role !== "VIEWER" });
  const empty = Object.freeze({});
  const bridge = {
    language: () => "en",
    subscribeLanguage: () => () => undefined,
    currentUser: () => ({ username: "lina", displayName: "Lina", administrator: false }),
    translate: (namespace: string, key: string) => options.strings?.[namespace]?.[key] ?? key,
    hasMessages: (namespace: string) => options.strings?.[namespace] !== undefined,
    preferences: (projectId: string | null, namespace: string) => stored.get(`${projectId ?? "*"} ${namespace}`) ?? empty,
    subscribePreferences: (_projectId: string | null, listener: () => void) => subscribe(listener),
    setPreference(projectId: string | null, namespace: string, key: string, value: unknown, module: string | null) {
      writes.push({ projectId, namespace, key, value, module });
      const slot = `${projectId ?? "*"} ${namespace}`;
      stored.set(slot, Object.freeze({ ...(stored.get(slot) ?? {}), [key]: value }));
      notify();
    },
    workingLanguage: (projectId: string) => focus.get(projectId) ?? null,
    subscribeWorkingLanguage: (_projectId: string, listener: () => void) => subscribe(listener),
    setWorkingLanguage(projectId: string, language: string | null) {
      focus.set(projectId, language);
      notify();
    },
    projectLanguages: () => languages,
    subscribeProjectLanguages: (_projectId: string, listener: () => void) => subscribe(listener),
    permissions: () => permissions,
    subscribePermissions: (_projectId: string, listener: () => void) => subscribe(listener),
  };
  return { bridge: bridge as unknown as HostBridge, writes, focus };
}
