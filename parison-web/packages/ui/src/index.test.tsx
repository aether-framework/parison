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
 * Tests of the kit's entry point: it loads, and its Radix primitives are exactly the supported list.
 *
 * @packageDocumentation
 */

import { describe, expect, test } from "vitest";

import * as kit from "@parison/ui";

describe("@parison/ui", () => {
  test("exports the supported Radix primitives and nothing else", () => {
    expect(Object.keys(kit.primitives).sort()).toEqual([
      "AlertDialog",
      "ContextMenu",
      "Dialog",
      "Direction",
      "DropdownMenu",
      "Popover",
      "ScrollArea",
      "Slot",
      "Tabs",
      "Toggle",
      "ToggleGroup",
      "Tooltip",
      "VisuallyHidden",
    ]);
  });

  test("exports the menu and glass class sets", () => {
    expect(kit.GLASS_PANE).toBe("glass-pane");
    expect(kit.GLASS_PANE_STRONG).toBe("glass-pane-strong");
    expect(kit.PRISM_PANE).toBe("prism-pane");
    expect(kit.MENU_CONTENT).toContain("glass-pane-strong");
  });
});
