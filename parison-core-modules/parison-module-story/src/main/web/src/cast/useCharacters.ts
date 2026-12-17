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
 * The characters of the project, as the Characters module keeps them.
 *
 * @packageDocumentation
 */

import { useModule, useProjectWork } from "@parison/module-sdk";
import { useMemo } from "react";

/** The characters, and how far they are known. */
export interface Characters {
  /** `off` without the Characters module, `error` while they could not be read and the ones shown are from before. */
  readonly status: "off" | "loading" | "ready" | "error";
  /** Their names by document id. */
  readonly names: ReadonlyMap<string, string>;
  /** The document id of the list all characters are in and made in; `null` if the person sees none. */
  readonly list: string | null;
  /** Reads them again. */
  readonly retry: () => void;
}

/**
 * Reads the characters and follows their changes.
 *
 * @returns the characters
 * @throws Error if called outside a view of the module
 */
export function useCharacters(): Characters {
  const present = useModule("core.npc") !== null;
  const { documents, status, refresh } = useProjectWork();
  return useMemo(() => {
    const own = documents.filter((document) => document.module === "core.npc");
    return {
      status: present ? status : "off",
      names: new Map(own.filter((document) => document.type === "character").map((document) => [document.id, document.name] as const)),
      list: own.find((document) => document.type === "cast")?.id ?? null,
      retry: refresh,
    };
  }, [present, documents, status, refresh]);
}
