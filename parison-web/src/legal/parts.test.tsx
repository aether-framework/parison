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

import { afterEach, describe, expect, it, vi } from "vitest";

import { legalDate } from "@/legal/parts";

afterEach(() => vi.unstubAllEnvs());

describe("a day of a legal document", () => {
  it.each(["America/Los_Angeles", "Europe/Berlin", "Pacific/Auckland"])("is the same day for a reader in %s", (zone) => {
    vi.stubEnv("TZ", zone);
    expect(legalDate("2027-01-01", "en")).toBe("January 1, 2027");
  });

  it("is the reader's day for an instant", () => {
    vi.stubEnv("TZ", "America/Los_Angeles");
    expect(legalDate("2027-01-01T01:00:00Z", "en")).toBe("December 31, 2026");
  });
});
