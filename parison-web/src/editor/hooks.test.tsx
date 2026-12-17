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
 * Tests of the moment the document header measures "changed … ago" from.
 *
 * @packageDocumentation
 */

import { relativeTime } from "@parison/ui";
import { describe, expect, test } from "vitest";

import { sinceReference } from "@/editor/hooks";

describe("the header's change time", () => {
  test("a change newer than the minute's clock reads as now, never as in the future", () => {
    const clock = Date.parse("2026-12-02T20:00:38Z");
    const change = "2026-12-02T20:01:05Z";
    expect(relativeTime(change, "en", sinceReference(clock, change))).toBe("now");
    expect(relativeTime(change, "de", sinceReference(clock, change))).toBe("jetzt");
  });

  test("an older change is measured from the clock", () => {
    const clock = Date.parse("2026-12-02T20:01:05Z");
    expect(sinceReference(clock, "2026-12-02T20:00:35Z")).toBe(clock);
    expect(sinceReference(clock, "not a time")).toBe(clock);
  });
});
