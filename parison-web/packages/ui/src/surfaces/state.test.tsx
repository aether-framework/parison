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
 * Tests of the state vocabulary and the progress bars: every state shows an icon and a word (or an accessible name),
 * in its own colors, in every language; the bars keep a fixed order, hatch drafts and say in words what they show.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import { ProgressMini, ProgressStack } from "../controls/progress.tsx";
import { canonicalState, StateEdge, StateIcon, StateLabel, StateMarker, STATE_ORDER, stateColor, WORK_STATES, type StateName, type WorkState } from "./state.tsx";

afterEach(() => {
  cleanup();
  document.documentElement.lang = "";
});

/** The words of every state in the three interface languages. */
const WORDS: Record<string, Record<WorkState, string>> = {
  en: { missing: "Missing", draft: "Draft", review: "Needs review", outdated: "Outdated", problem: "Problem", done: "Done", approved: "Approved" },
  de: { missing: "Fehlt", draft: "Entwurf", review: "Zu prüfen", outdated: "Veraltet", problem: "Problem", done: "Fertig", approved: "Freigegeben" },
  ja: { missing: "未入力", draft: "下書き", review: "要レビュー", outdated: "要更新", problem: "問題あり", done: "完了", approved: "承認済み" },
};

/** The icon each state shows, by its Lucide class. */
const ICONS: Record<WorkState, string> = {
  missing: "lucide-circle-dashed",
  draft: "lucide-pencil-line",
  review: "lucide-eye",
  outdated: "lucide-history",
  problem: "lucide-octagon-x",
  done: "lucide-circle-check",
  approved: "lucide-badge-check",
};

/** The text color class of each state. */
const TEXT: Record<WorkState, string> = {
  missing: "text-state-missing-text",
  draft: "text-state-progress-text",
  review: "text-state-progress-text",
  outdated: "text-state-outdated-text",
  problem: "text-state-problem-text",
  done: "text-state-done-text",
  approved: "text-state-done-text",
};

describe("StateLabel", () => {
  for (const language of ["en", "de", "ja"]) {
    test(`shows every state's icon and word in ${language}`, () => {
      document.documentElement.lang = language;
      for (const state of WORK_STATES) {
        const { container, unmount } = render(<StateLabel state={state} />);
        const label = container.firstElementChild as HTMLElement;
        expect(label.textContent).toBe(WORDS[language]?.[state]);
        expect(label.querySelector("svg")?.getAttribute("class")).toContain(ICONS[state]);
        expect(label.querySelector("svg")?.getAttribute("aria-hidden")).toBe("true");
        expect(label.className).toContain(TEXT[state]);
        expect(label.className).toContain("text-caption");
        unmount();
      }
    });
  }

  test("gives approved its own badge mark, apart from done", () => {
    const { container } = render(
      <>
        <StateLabel state="done" />
        <StateLabel state="approved" />
      </>,
    );
    const [done, approved] = [...container.querySelectorAll("svg")].map((icon) => icon.getAttribute("class") ?? "");
    expect(done).toContain("lucide-circle-check");
    expect(approved).toContain("lucide-badge-check");
  });

  test("takes the module's own word and a count in the page's figures", () => {
    document.documentElement.lang = "de";
    render(<StateLabel state="missing" label="Zu übersetzen" count={1234} />);
    expect(screen.getByText("Zu übersetzen")).toBeTruthy();
    expect(screen.getByText("1.234").className).toContain("figures");
  });

  test("never fills a chip with a wash", () => {
    for (const state of WORK_STATES) {
      const { container, unmount } = render(<StateLabel state={state} count={3} />);
      expect(container.innerHTML).not.toMatch(/-wash|bg-state/);
      unmount();
    }
  });
});

describe("StateMarker", () => {
  test("shows the icon and the count, and names the state in words", () => {
    render(<StateMarker state="missing" count={12} />);
    const marker = screen.getByRole("img", { name: "Missing: 12" });
    expect(marker.getAttribute("title")).toBe("Missing: 12");
    expect(marker.textContent).toBe("12");
    expect(marker.querySelector("svg")?.getAttribute("class")).toContain("lucide-circle-dashed");
  });

  test("names the state in Japanese with the module's word", () => {
    document.documentElement.lang = "ja";
    render(<StateMarker state="outdated" count={3} label="古い翻訳" />);
    expect(screen.getByRole("img", { name: "古い翻訳：3" })).toBeTruthy();
  });

  test("leaves out the browser's tooltip when asked, for a place that brings its own", () => {
    render(<StateMarker state="missing" count={2} nativeTitle={false} />);
    expect(screen.getByRole("img", { name: "Missing: 2" }).hasAttribute("title")).toBe(false);
  });
});

describe("StateIcon", () => {
  test("is decorative without a label and named with one", () => {
    const { container } = render(<StateIcon state="problem" />);
    expect(container.querySelector("svg")?.getAttribute("aria-hidden")).toBe("true");
    cleanup();
    render(<StateIcon state="problem" label="Placeholder missing" />);
    expect(screen.getByRole("img", { name: "Placeholder missing" }).getAttribute("class")).toContain("text-state-problem-text");
  });
});

describe("StateEdge", () => {
  test("draws a 3 px edge in the mark color at the start, and nothing for finished work", () => {
    const { container } = render(<StateEdge state="outdated" />);
    const edge = container.firstElementChild as HTMLElement;
    expect(edge.className).toContain("w-[3px]");
    expect(edge.className).toContain("start-0");
    expect(edge.className).toContain("bg-state-outdated");
    expect(edge.getAttribute("aria-hidden")).toBe("true");
    cleanup();
    expect(render(<StateEdge state="done" />).container.innerHTML).toBe("");
    expect(render(<StateEdge state="approved" />).container.innerHTML).toBe("");
  });

  test("maps the states to their hue variables", () => {
    expect(stateColor("draft")).toBe("var(--state-progress)");
    expect(stateColor("review")).toBe("var(--state-progress)");
    expect(stateColor("approved")).toBe("var(--state-done)");
    expect(stateColor("missing")).toBe("var(--state-missing)");
  });
});

describe("ProgressStack", () => {
  test("runs the segments in one fixed order and names the bar in words, the most urgent first", () => {
    const { container } = render(
      <ProgressStack
        label="Japanese"
        segments={[
          { state: "missing", count: 12 },
          { state: "done", count: 197 },
          { state: "draft", count: 3 },
          { state: "problem", count: 0 },
        ]}
      />,
    );
    const bar = screen.getByRole("img", { name: "Japanese: 212 in all: Missing: 12, Draft: 3, and Done: 197" });
    const order = [...bar.children].map((segment) => segment.getAttribute("data-state"));
    expect(order).toEqual(["done", "draft", "missing"]);
    expect((bar.children[0] as HTMLElement).style.flex).toMatch(/^197 1 0/);
    expect(container.querySelector("ul")).toBeNull();
  });

  test("hatches drafts and only drafts", () => {
    render(<ProgressStack segments={[{ state: "draft", count: 2 }, { state: "review", count: 2 }]} />);
    const bar = screen.getByRole("img");
    const draft = bar.querySelector<HTMLElement>('[data-state="draft"]');
    const review = bar.querySelector<HTMLElement>('[data-state="review"]');
    expect(draft?.classList.contains("state-hatched")).toBe(true);
    expect(review?.classList.contains("state-hatched")).toBe(false);
  });

  test("leaves the rest of a larger whole empty", () => {
    render(<ProgressStack total={10} segments={[{ state: "done", count: 4 }]} />);
    const rest = screen.getByRole("img").querySelector<HTMLElement>('[data-state="rest"]');
    expect(rest?.style.flex).toMatch(/^6 1 0/);
    expect(screen.getByRole("img", { name: "10 in all: Done: 4" })).toBeTruthy();
  });

  test("says when there is nothing in it, in German", () => {
    document.documentElement.lang = "de";
    render(<ProgressStack segments={[]} />);
    expect(screen.getByRole("img", { name: "Noch nichts vorhanden" })).toBeTruthy();
  });

  test("writes the states out below with the legend", () => {
    document.documentElement.lang = "ja";
    const { container } = render(<ProgressStack legend segments={[{ state: "done", count: 5 }, { state: "outdated", count: 2 }]} />);
    const items = [...container.querySelectorAll("li")].map((item) => item.textContent);
    expect(items).toEqual(["要更新2", "完了5"]);
    expect(screen.getByRole("img", { name: "全 7 件：要更新：2、完了：5" })).toBeTruthy();
  });

  test("keeps every counted segment visible", () => {
    render(<ProgressStack segments={[{ state: "problem", count: 1 }, { state: "done", count: 9999 }]} />);
    expect(screen.getByRole("img").querySelector('[data-state="problem"]')?.className).toContain("min-w-[3px]");
  });
});

describe("ProgressMini", () => {
  test("is the same bar, 4 px high, without a legend", () => {
    const { container } = render(<ProgressMini segments={[{ state: "done", count: 1 }, { state: "missing", count: 1 }]} />);
    const bar = screen.getByRole("img", { name: "2 in all: Missing: 1 and Done: 1" });
    expect(bar.className).toContain("h-1");
    expect(container.querySelector("ul")).toBeNull();
  });

  test("is hidden from assistive technology and has no tooltip when it is decorative", () => {
    const { container } = render(<ProgressMini decorative segments={[{ state: "done", count: 1 }, { state: "missing", count: 1 }]} />);
    expect(screen.queryByRole("img")).toBeNull();
    expect(container.firstElementChild?.getAttribute("aria-hidden")).toBe("true");
    expect(container.querySelector("[title]")).toBeNull();
  });
});

/** The generic states a module reports, with their words, icons and colors. */
const GENERIC: readonly { readonly state: StateName; readonly en: string; readonly de: string; readonly ja: string; readonly icon: string; readonly text: string }[] = [
  { state: "MISSING", en: "Missing", de: "Fehlt", ja: "未入力", icon: "lucide-circle-dashed", text: "text-state-missing-text" },
  { state: "IN_PROGRESS", en: "In progress", de: "In Arbeit", ja: "作業中", icon: "lucide-circle-dot-dashed", text: "text-state-progress-text" },
  { state: "ATTENTION", en: "Needs attention", de: "Braucht Aufmerksamkeit", ja: "要確認", icon: "lucide-triangle-alert", text: "text-state-outdated-text" },
  { state: "PROBLEM", en: "Problem", de: "Problem", ja: "問題あり", icon: "lucide-octagon-x", text: "text-state-problem-text" },
  { state: "DONE", en: "Done", de: "Fertig", ja: "完了", icon: "lucide-circle-check", text: "text-state-done-text" },
];

describe("the generic states of a module's progress", () => {
  for (const language of ["en", "de", "ja"] as const) {
    test(`show a generic word, icon and color in ${language}`, () => {
      document.documentElement.lang = language;
      for (const generic of GENERIC) {
        const { container, unmount } = render(<StateLabel state={generic.state} />);
        const label = container.firstElementChild as HTMLElement;
        expect(label.textContent).toBe(generic[language]);
        expect(label.querySelector("svg")?.getAttribute("class")).toContain(generic.icon);
        expect(label.className).toContain(generic.text);
        unmount();
      }
    });
  }

  test("count under one name with their presets, and take a module's own word", () => {
    expect(canonicalState("MISSING")).toBe("missing");
    expect(canonicalState("DONE")).toBe("done");
    expect(canonicalState("ATTENTION")).toBe("ATTENTION");
    expect(STATE_ORDER).not.toContain("MISSING");
    render(<StateMarker state="ATTENTION" count={2} label="Colliding" />);
    expect(screen.getByRole("img", { name: "Colliding: 2" })).toBeTruthy();
  });

  test("share one segment between an alias and its preset, and name the bar in generic words", () => {
    render(
      <ProgressStack
        label="Ground"
        segments={[
          { state: "DONE", count: 5 },
          { state: "done", count: 2 },
          { state: "IN_PROGRESS", count: 3 },
          { state: "ATTENTION", count: 1 },
          { state: "MISSING", count: 4 },
        ]}
      />,
    );
    const bar = screen.getByRole("img", { name: "Ground: 15 in all: Missing: 4, Needs attention: 1, In progress: 3, and Done: 7" });
    expect([...bar.children].map((segment) => segment.getAttribute("data-state"))).toEqual(["done", "IN_PROGRESS", "ATTENTION", "missing"]);
    expect(bar.querySelector('[data-state="IN_PROGRESS"]')?.classList.contains("state-hatched")).toBe(true);
  });

  test("draw no edge for finished work and map to the state hues", () => {
    expect(render(<StateEdge state="DONE" />).container.innerHTML).toBe("");
    expect(stateColor("IN_PROGRESS")).toBe("var(--state-progress)");
    expect(stateColor("ATTENTION")).toBe("var(--state-outdated)");
  });
});
