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
 * Tests which refusals of the server make a problem list read as gone.
 *
 * @packageDocumentation
 */

import { LEGAL_AGREEMENT_REQUIRED_TYPE } from "@parison/module-sdk/host";
import { afterEach, describe, expect, it, vi } from "vitest";

import { SERVER_PROBLEMS } from "./shell.ts";
import { GoneError } from "./store.ts";

/**
 * Reads a list the server refuses.
 *
 * @param status - the HTTP status of the refusal
 * @param type - its problem type
 * @returns what the read rejected with
 */
async function refusal(status: number, type: string): Promise<unknown> {
  vi.stubGlobal("fetch", async () =>
    new Response(JSON.stringify({ status, type, title: "Refused" }), { status, headers: { "Content-Type": "application/problem+json" } }));
  return SERVER_PROBLEMS.read("p1", "d1", new AbortController().signal).then(
    () => null,
    (error: unknown) => error,
  );
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("a problem list the server refuses", () => {
  it("is gone when the document or the project is out of reach", async () => {
    for (const status of [403, 404, 410]) {
      expect(await refusal(status, "about:blank"), String(status)).toBeInstanceOf(GoneError);
    }
  });

  it("is not gone while the person only has to agree to the legal documents first", async () => {
    const error = await refusal(403, LEGAL_AGREEMENT_REQUIRED_TYPE);
    expect(error).not.toBeNull();
    expect(error).not.toBeInstanceOf(GoneError);
  });
});
