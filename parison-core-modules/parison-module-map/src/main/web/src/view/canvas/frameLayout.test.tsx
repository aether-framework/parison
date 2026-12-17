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
 * Tests that the map editor stays put in its frame like any editor's: no box in it grows past the editor, so the
 * page and the document view never scroll, and only the panels with long lists scroll inside themselves.
 *
 * @remarks
 * The test environment lays nothing out, so the rule is read from the classes the layout is made of. A box that is
 * positioned absolutely (the hidden label of a list's row, a drop line, a badge) is placed against its nearest
 * positioned ancestor; when that ancestor lies outside the scroll box the box sits in, the box escapes the scroll box's
 * clip and lends its height to the scroll box further out, the one that holds the whole document view. That made the
 * document view scroll under the wheel with a map of many layers. So every absolutely positioned box must find a
 * positioned ancestor at or inside its nearest scroll box.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { cleanup } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../../documents.ts";
import definition from "../../index.ts";
import { StageEnvironmentContext } from "../context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../fixture.test-support.ts";
import { MapView } from "../MapView.tsx";

/** A class that makes a box a scroll box, which clips what it holds. */
const SCROLLS = /^(?:[a-z-]+:)*overflow(?:-[xy])?-(?:auto|scroll|hidden|clip)$/;

/** A class that positions a box, making it the containing block of its absolutely positioned descendants. */
const POSITIONED = /^(?:relative|absolute|fixed|sticky)$/;

/** A class that positions a box absolutely; `sr-only` does so too. */
const ABSOLUTE = /^(?:absolute|sr-only)$/;

/**
 * The map view with fake canvases.
 *
 * @returns the view
 */
function TestedMap(): ReactElement {
  return (
    <StageEnvironmentContext value={fakeStage()}>
      <MapView />
    </StageEnvironmentContext>
  );
}

/**
 * Returns whether one of an element's own classes (not its variants such as `md:`) matches.
 *
 * @param element - the element
 * @param pattern - the pattern for one class
 * @returns whether a class matches
 */
function hasClass(element: Element, pattern: RegExp): boolean {
  return [...element.classList].some((name) => pattern.test(name));
}

/**
 * Names the absolutely positioned boxes below a root that escape their nearest scroll box.
 *
 * @param root - where to look
 * @returns a line per escaping box: the box and the scroll box it escapes
 */
function escapes(root: Element): string[] {
  const found: string[] = [];
  for (const element of root.querySelectorAll("*")) {
    if (!hasClass(element, ABSOLUTE)) {
      continue;
    }
    for (let ancestor = element.parentElement; ancestor !== null && ancestor !== root; ancestor = ancestor.parentElement) {
      if (hasClass(ancestor, POSITIONED)) {
        break;
      }
      if ([...ancestor.classList].some((name) => SCROLLS.test(name))) {
        const label = (target: Element): string => `<${target.tagName.toLowerCase()} class="${target.getAttribute("class") ?? ""}">${(target.textContent ?? "").slice(0, 40)}`;
        found.push(`${label(element)} escapes ${label(ancestor)}`);
        break;
      }
    }
  }
  return found;
}

afterEach(() => {
  cleanup();
});

describe("the map editor's frame", () => {
  test("no hidden label, drop line or badge escapes the list it scrolls with, in any tab of the side panel", async () => {
    const view = await renderView(TestedMap, {
      documentType: MAP,
      content: MAP_CONTENT,
      parted: true,
      module: definition,
      host: createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }),
    });
    await view.host.clock.advance(0);
    await view.findByRole("application");
    const count = view.getAllByRole("tab").length;
    expect(count).toBeGreaterThan(3);
    for (let index = 0; index < count; index++) {
      const tab = view.getAllByRole("tab")[index];
      if (tab === undefined) {
        throw new Error(`no tab ${index}`);
      }
      const name = tab.textContent ?? "";
      await view.user.click(tab);
      expect(tab.getAttribute("aria-selected"), `tab ${name}`).toBe("true");
      expect(escapes(view.container), `tab ${name}`).toEqual([]);
    }
  });

  test("each tab's panel of the side panel scrolls by itself and holds what is positioned in it", async () => {
    const view = await renderView(TestedMap, {
      documentType: MAP,
      content: MAP_CONTENT,
      parted: true,
      module: definition,
      host: createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] }),
    });
    await view.host.clock.advance(0);
    await view.findByRole("application");
    const panel = view.getAllByRole("tabpanel").find((candidate) => !candidate.hidden);
    if (panel === undefined) {
      throw new Error("the side panel shows no tab");
    }
    // Its height is the side panel's, so a short window scrolls the panel, never the editor around it.
    expect(panel.classList).toContain("min-h-0");
    expect(panel.classList).toContain("overflow-y-auto");
    expect(panel.classList).toContain("relative");
  });
});
