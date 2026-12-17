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
 * Tests of the drawn graph and its list: every node is a button that opens it, the keyboard reaches all of them, a drag
 * opens nothing, and picture and list show the same.
 *
 * @packageDocumentation
 */

import { layoutFlow, layoutTimeline } from "@parison/module-sdk";
import type { GraphModel } from "@parison/module-sdk";
import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";

import { GraphList } from "./graph-list.tsx";
import { GraphView } from "./graph-view.tsx";

/** A small dialog: two answers lead to the same line, and one leads back to the question. */
const DIALOG: GraphModel = {
  nodes: [
    { id: "ask", label: "Where is the key?", detail: "Juno" },
    { id: "lie", label: "I never had it.", detail: "Keeper", note: "Nobody says this yet" },
    { id: "end", label: "Then we are stuck here.", group: "ending" },
  ],
  edges: [
    { id: "a1", from: "ask", to: "lie", kind: "answer", label: "Ask nicely" },
    { id: "a2", from: "ask", to: "lie", kind: "answer", label: "Threaten him" },
    { id: "again", from: "lie", to: "ask", kind: "answer", label: "Ask again" },
    { id: "over", from: "lie", to: "end", kind: "answer" },
  ],
  groups: [{ id: "ending", label: "The ending" }],
  kinds: [{ id: "answer", label: "An answer", forward: "leads to", backward: "comes from" }],
};

beforeEach(() => {
  vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockReturnValue(800);
  vi.spyOn(HTMLElement.prototype, "clientHeight", "get").mockReturnValue(500);
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  document.documentElement.lang = "";
});

/**
 * Draws the dialog.
 *
 * @param more - other properties
 * @returns the rendered view and what it opened
 */
function draw(more: Partial<Parameters<typeof GraphView>[0]> = {}) {
  const onOpen = vi.fn();
  const view = render(<GraphView label="Dialog" model={DIALOG} layout={layoutFlow(DIALOG)} onOpen={onOpen} {...more} />);
  return { ...view, onOpen, node: (name: RegExp) => screen.getByRole("button", { name }) };
}

/**
 * Waits for the next painted frame.
 *
 * @returns when it is painted
 */
const frame = (): Promise<void> => new Promise((resolve) => { requestAnimationFrame(() => resolve()); });

/**
 * Returns where the picture lies.
 *
 * @param container - the rendered element
 * @returns the CSS transform
 */
const transform = (container: HTMLElement): string => container.querySelector<HTMLElement>("[class*=origin-top-left]")?.style.transform ?? "";

describe("the picture", () => {
  test("names every node with all that stands on it, and a click opens it", async () => {
    const { node, onOpen } = draw();
    await userEvent.click(node(/^I never had it\.\. Keeper\. Nobody says this yet$/));
    expect(onOpen).toHaveBeenCalledExactlyOnceWith("lie");
  });

  test("writes the words on the edges, and where an edge jumps back to", () => {
    const { container } = draw();
    for (const words of ["Ask nicely", "Threaten him", "Ask again · Where is the key?"]) expect(container.querySelector(`[title="${words}"]`)).not.toBeNull();
    expect(container.querySelectorAll("svg path[stroke-linecap]").length).toBeGreaterThanOrEqual(4);
  });

  test("the Tab key reaches one node, the arrow keys the others, Enter opens", async () => {
    const { node, onOpen, container } = draw();
    await userEvent.tab();
    expect(document.activeElement).toBe(node(/^Where is the key/));
    await userEvent.keyboard("{ArrowDown}");
    expect(document.activeElement).toBe(node(/^I never/));
    expect(container.querySelectorAll('[data-node][tabindex="0"]')).toHaveLength(1);
    await userEvent.keyboard("{End}{Enter}");
    expect(onOpen).toHaveBeenCalledExactlyOnceWith("end");
    await userEvent.tab();
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Zoom out" }));
  });

  test("the right button moves the picture, opens no menu and no node", async () => {
    const { container, node, onOpen } = draw();
    await frame();
    const before = transform(container);
    expect(before).toMatch(/^translate/);
    const target = node(/^I never/);
    fireEvent.pointerDown(target, { button: 2, buttons: 2, pointerId: 1, clientX: 100, clientY: 100 });
    fireEvent.pointerMove(target, { buttons: 2, pointerId: 1, clientX: 60, clientY: 130 });
    expect(fireEvent.contextMenu(target)).toBe(false);
    fireEvent.pointerUp(target, { button: 2, pointerId: 1, clientX: 60, clientY: 130 });
    await frame();
    expect(transform(container)).not.toBe(before);
    expect(onOpen).not.toHaveBeenCalled();
  });

  test("a drag that begins on a node does not open it, a press that trembles does", () => {
    const { node, onOpen } = draw();
    const target = node(/^I never/);
    for (const [distance, times] of [[40, 0], [2, 1]] as const) {
      fireEvent.pointerDown(target, { button: 0, buttons: 1, pointerId: 1, clientX: 100, clientY: 100 });
      fireEvent.pointerMove(target, { buttons: 1, pointerId: 1, clientX: 100 + distance, clientY: 100 });
      fireEvent.pointerUp(target, { button: 0, pointerId: 1, clientX: 100 + distance, clientY: 100 });
      fireEvent.click(target, { detail: 1 });
      expect(onOpen).toHaveBeenCalledTimes(times);
    }
  });

  test("a press let go outside the view moves nothing afterwards", async () => {
    const { container, node } = draw();
    await frame();
    const before = transform(container);
    fireEvent.pointerDown(node(/^I never/), { button: 0, buttons: 1, pointerId: 1, pointerType: "mouse", clientX: 100, clientY: 100 });
    fireEvent.pointerMove(node(/^I never/), { buttons: 0, pointerId: 1, pointerType: "mouse", clientX: 300, clientY: 100 });
    await frame();
    expect(transform(container)).toBe(before);
  });

  test("the keys and buttons zoom and show everything", async () => {
    const { container, node } = draw();
    await frame();
    node(/^Where is the key/).focus();
    await userEvent.keyboard("+");
    await frame();
    expect(transform(container)).toContain("scale(1.25)");
    await userEvent.click(screen.getByRole("button", { name: "Zoom out" }));
    await frame();
    expect(transform(container)).toContain("scale(1)");
    await userEvent.keyboard("0");
  });

  test("a filter leaves outlines that nobody can press, and the lines between the others", () => {
    const { container } = draw({ shown: new Set(["ask", "lie"]) });
    expect([...container.querySelectorAll("[data-node]")].map((node) => node.getAttribute("data-node"))).toEqual(["ask", "lie"]);
    expect(container.querySelectorAll("svg path[stroke-linecap]")).toHaveLength(4);
  });

  test("a frame folds, and a folded one unfolds", async () => {
    const onFold = vi.fn();
    const { rerender } = draw({ onFold });
    await userEvent.click(screen.getByRole("button", { name: "Fold “The ending”" }));
    expect(onFold).toHaveBeenCalledExactlyOnceWith("ending");
    rerender(<GraphView label="Dialog" model={DIALOG} layout={layoutFlow(DIALOG, { collapsed: new Set(["ending"]) })} onOpen={vi.fn()} onFold={onFold} />);
    expect(screen.queryByRole("button", { name: /^Then we are stuck/ })).toBeNull();
    expect(screen.getByRole("button", { name: "Unfold “The ending”" })).toBeTruthy();
  });

  test("a timeline names its rows and stretches once, and says what its lines mean", () => {
    const model: GraphModel = {
      ...DIALOG,
      nodes: DIALOG.nodes.map((node, index) => ({ ...node, lane: index === 1 ? "key" : "way", section: "start" })),
      groups: [{ id: "key", label: "The key", color: "red" }, { id: "way", label: "The way home" }, { id: "start", label: "It begins" }],
    };
    const { container } = draw({ model, layout: layoutTimeline(model) });
    for (const name of ["The key", "The way home", "It begins"]) expect(screen.getAllByText(name)).toHaveLength(1);
    expect(within(container).getByRole("list").textContent).toBe("An answer");
  });
});

describe("the list", () => {
  test("says every node and every edge at both ends, and what jumps back", async () => {
    const onOpen = vi.fn();
    const { container } = render(<GraphList label="Dialog" model={DIALOG} onOpen={onOpen} />);
    const entry = container.querySelector('[data-entry="lie"]');
    expect([...(entry?.querySelectorAll("li") ?? [])].map((item) => item.textContent)).toEqual([
      "comes from Where is the key? (Ask nicely)",
      "comes from Where is the key? (Threaten him)",
      "leads to Where is the key? (Ask again · goes back)",
      "leads to Then we are stuck here.",
    ]);
    await userEvent.click(within(entry as HTMLElement).getAllByRole("button", { name: "Go to “Where is the key?”" })[0] as HTMLElement);
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Where is the key?" }));
    await userEvent.keyboard("{Enter}");
    expect(onOpen).toHaveBeenCalledExactlyOnceWith("ask");
  });

  test("names the nodes the picture names, in the same order, with and without a filter", () => {
    for (const shown of [undefined, new Set(["lie", "end"])]) {
      const props = { label: "Dialog", model: DIALOG, onOpen: vi.fn(), ...(shown === undefined ? {} : { shown }) };
      const picture = render(<GraphView {...props} layout={layoutFlow(DIALOG)} />);
      const drawn = [...picture.container.querySelectorAll("[data-node]")].map((node) => node.getAttribute("data-node"));
      picture.unmount();
      const list = render(<GraphList {...props} />);
      expect([...list.container.querySelectorAll("[data-entry]")].map((node) => node.getAttribute("data-entry"))).toEqual(drawn);
      list.unmount();
    }
  });

  test("speaks the language of the page", () => {
    document.documentElement.lang = "de";
    render(<GraphList label="Dialog" model={DIALOG} onOpen={vi.fn()} />);
    expect(screen.getAllByText(/geht zurück/)).toHaveLength(2);
  });
});

describe("a current node and a large graph", () => {
  test("marks the current node in the picture and in the list, and the Tab key enters at it", () => {
    const picture = render(<GraphView label="Dialog" model={DIALOG} layout={layoutFlow(DIALOG)} onOpen={vi.fn()} current="lie" />);
    expect(picture.container.querySelector("[data-node=lie]")?.getAttribute("aria-current")).toBe("true");
    expect(picture.container.querySelector("[data-node=lie]")?.getAttribute("tabindex")).toBe("0");
    expect(picture.container.querySelector("[data-node=ask]")?.getAttribute("aria-current")).toBeNull();
    picture.unmount();
    const list = render(<GraphList label="Dialog" model={DIALOG} onOpen={vi.fn()} current="lie" />);
    expect(list.container.querySelector("[data-entry=lie] button")?.getAttribute("aria-current")).toBe("true");
  });

  test("a current node that changes later wins over the node focused last for the Tab key", () => {
    const layout = layoutFlow(DIALOG);
    const view = render(<GraphView label="Dialog" model={DIALOG} layout={layout} onOpen={vi.fn()} current="ask" />);
    act(() => view.container.querySelector<HTMLElement>("[data-node=lie]")?.focus());
    expect(view.container.querySelector("[data-node=lie]")?.getAttribute("tabindex")).toBe("0");
    view.rerender(<GraphView label="Dialog" model={DIALOG} layout={layout} onOpen={vi.fn()} current="end" />);
    expect(view.container.querySelector("[data-node=end]")?.getAttribute("tabindex")).toBe("0");
    expect(view.container.querySelector("[data-node=lie]")?.getAttribute("tabindex")).toBe("-1");
  });

  test("draws 2,000 moments in 200 rows", () => {
    const groups = Array.from({ length: 200 }, (_unused, index) => ({ id: `t${index}`, label: `Thread ${index}` }));
    const nodes = Array.from({ length: 2000 }, (_unused, index) => ({ id: `n${index}`, label: `Moment ${index}`, lane: `t${index % 200}` }));
    const model: GraphModel = { nodes, edges: [], groups, kinds: [] };
    expect(() => render(<GraphView label="Story" model={model} layout={layoutTimeline(model)} onOpen={vi.fn()} />)).not.toThrow();
  });

  test("says how much of a picture larger than the view is in sight", async () => {
    const nodes = Array.from({ length: 30 }, (_unused, index) => ({ id: `n${index}`, label: `Moment ${index}` }));
    const edges = nodes.slice(1).map((node, index) => ({ id: `e${index}`, from: `n${index}`, to: node.id, kind: "next" }));
    const model: GraphModel = { nodes, edges, groups: [], kinds: [{ id: "next", label: "Next", forward: "then", backward: "after" }] };
    render(<GraphView label="Story" model={model} layout={layoutFlow(model, { direction: "right" })} onOpen={vi.fn()} />);
    await frame();
    expect(screen.getByText(/^\d+ of 30 in view$/)).toBeTruthy();
  });
});
