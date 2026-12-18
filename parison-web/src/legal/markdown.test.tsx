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

import { cleanup, render, screen } from "@testing-library/react";
import { Lexer } from "marked";
import { afterEach, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";

import { decodeEntities, LegalMarkdown, safeHref } from "@/legal/markdown";
import { patience } from "@parison/module-sdk/testing";

afterEach(cleanup);

/**
 * Renders a text and returns its container.
 *
 * @param source - the Markdown
 * @returns the container
 */
function show(source: string): HTMLElement {
  return render(<LegalMarkdown source={source} />).container;
}

describe("a legal text in Markdown", () => {
  it("shows a script tag as the characters typed and never makes it an element", () => {
    const view = show("Before <script>window.hacked = 1</script> after\n\n<script>alert(1)</script>");
    expect(view.querySelector("script")).toBeNull();
    expect(view.textContent).toContain("<script>");
    expect((window as unknown as { hacked?: number }).hacked).toBeUndefined();
  });

  it("shows an image tag with an error handler as text, with no image and no handler", () => {
    const view = show("<img src=x onerror=\"window.hacked = 1\">\n\nInline <img src=y onerror=alert(1)> too");
    expect(view.querySelector("img")).toBeNull();
    expect(view.querySelector("[onerror]")).toBeNull();
    expect(view.textContent).toContain("<img src=x onerror=");
  });

  it("keeps the words of a javascript link and drops the link", () => {
    const view = show("[Click me](javascript:alert(1)) and [also](JaVaScRiPt:alert(1)) and [data](data:text/html,x)");
    expect(view.querySelector("a")).toBeNull();
    expect(view.textContent).toContain("Click me");
    expect(view.innerHTML).not.toMatch(/javascript:/i);
  });

  it("drops a reference-style javascript link too", () => {
    const view = show("[Click][evil]\n\n[evil]: javascript:alert(1)");
    expect(view.querySelector("a")).toBeNull();
    expect(view.textContent).toContain("Click");
  });

  it("opens safe links outside Parison without handing over the page", () => {
    const view = show("[Site](https://example.org/a) and <mailto:privacy@example.org> and https://example.com");
    const links = [...view.querySelectorAll("a")];
    expect(links.map((link) => link.getAttribute("href"))).toEqual(["https://example.org/a", "mailto:privacy@example.org", "https://example.com"]);
    for (const link of links) {
      expect(link.getAttribute("rel")).toBe("noopener noreferrer");
      expect(link.getAttribute("target")).toBe("_blank");
    }
  });

  it("turns an image into a link to it, so nothing loads", () => {
    const view = show("![Our logo](https://tracker.example/pixel.png) ![bad](javascript:alert(1))");
    expect(view.querySelector("img")).toBeNull();
    expect(view.querySelector("a")?.getAttribute("href")).toBe("https://tracker.example/pixel.png");
    expect(view.querySelectorAll("a")).toHaveLength(1);
    expect(view.textContent).toContain("bad");
  });

  it("moves headings one level down so the page title stays the only first-level heading", () => {
    const view = show("# Privacy\n\n## Data we keep\n\n###### Deep");
    expect(view.querySelector("h1")).toBeNull();
    expect(view.querySelector("h2")?.textContent).toBe("Privacy");
    expect(view.querySelector("h3")?.textContent).toBe("Data we keep");
    expect(view.querySelector("h6")?.textContent).toBe("Deep");
  });

  it("renders lists, emphasis, code and tables as Parison elements", () => {
    const view = show("- **one**\n- *two*\n\n1. `three`\n\n| a | b |\n|---|---|\n| 1 | 2 |");
    expect(view.querySelectorAll("ul li")).toHaveLength(2);
    expect(view.querySelector("strong")?.textContent).toBe("one");
    expect(view.querySelector("code")?.textContent).toBe("three");
    expect(view.querySelector("table th")?.textContent).toBe("a");
  });

  it("shows character references as characters, and a reference that spells markup as text", () => {
    const view = show("&copy; 2026 &amp; &lt;b&gt;bold&lt;/b&gt; &#x41;");
    expect(view.textContent).toContain("© 2026 & <b>bold</b> A");
    expect(view.querySelector("b")).toBeNull();
  });
});

describe("which addresses a link may use", () => {
  it("allows only absolute http, https and mailto addresses", () => {
    expect(safeHref("https://example.org")).toBe("https://example.org");
    expect(safeHref("http://example.org")).toBe("http://example.org");
    expect(safeHref("mailto:a@example.org")).toBe("mailto:a@example.org");
    expect(safeHref("javascript:alert(1)")).toBeNull();
    expect(safeHref("java\tscript:alert(1)")).toBeNull();
    expect(safeHref(" javascript:alert(1)")).toBeNull();
    expect(safeHref("vbscript:x")).toBeNull();
    expect(safeHref("data:text/html,x")).toBeNull();
    expect(safeHref("/relative")).toBeNull();
    expect(safeHref("")).toBeNull();
    expect(safeHref(null)).toBeNull();
  });

  it("refuses invalid code points in numeric references", () => {
    expect(decodeEntities("&#0; &#xD800; &#x110000;")).toBe("� � �");
    expect(decodeEntities("&unknown; stays")).toBe("&unknown; stays");
  });
});

describe("a legal text that Markdown cannot lay out", () => {
  /** Texts that overflow the stack of the parser or of the renderer, or keep the parser busy for seconds. */
  const hostile: Readonly<Record<string, string>> = {
    quotes: `${">".repeat(2_000)} We keep your name.`,
    moreQuotes: `${"> ".repeat(60_000)} We keep your name.`,
    lists: `${"- ".repeat(10_000)}We keep your name.`,
    indented: `${Array.from({ length: 500 }, (_, depth) => `${"  ".repeat(depth)}- a`).join("\n")}\n\nWe keep your name.`,
    ordered: `${"1. ".repeat(2_000)}We keep your name.`,
    delimiters: `${"_a".repeat(90_000)} We keep your name.`,
  };

  for (const [name, source] of Object.entries(hostile)) {
    it(`shows it as it was written, quickly: ${name}`, () => {
      const error = vi.spyOn(console, "error").mockImplementation(() => undefined);
      const started = performance.now();
      const { container } = render(<LegalMarkdown source={source} lang="en" />);
      expect(performance.now() - started).toBeLessThan(patience(2_000));
      const plain = container.querySelector("[data-plain]");
      expect(plain?.textContent).toBe(source);
      expect(plain?.getAttribute("lang")).toBe("en");
      expect(screen.getByText(/shown as it was written/)).toBeTruthy();
      error.mockRestore();
    });
  }

  it("shows it as it was written when laying it out fails for any other reason", () => {
    const error = vi.spyOn(console, "error").mockImplementation(() => undefined);
    const lex = vi.spyOn(Lexer, "lex").mockImplementation(() => {
      throw new RangeError("Maximum call stack size exceeded");
    });
    const { container, rerender } = render(<LegalMarkdown source="We keep your **name**." />);
    expect(container.querySelector("[data-plain]")?.textContent).toBe("We keep your **name**.");
    lex.mockRestore();
    rerender(<LegalMarkdown source="We keep your **email**." />);
    expect(screen.getByText("email").tagName).toBe("STRONG");
    error.mockRestore();
  });

  it("lays the next text out again", () => {
    const { container, rerender } = render(<LegalMarkdown source={hostile["quotes"] ?? ""} />);
    expect(container.querySelector("[data-plain]")).not.toBeNull();
    rerender(<LegalMarkdown source="We keep your **name**." />);
    expect(container.querySelector("[data-plain]")).toBeNull();
    expect(screen.getByText("name").tagName).toBe("STRONG");
  });

  it("shows as written exactly the texts that cannot be published", () => {
    const { container, rerender } = render(<LegalMarkdown source={`${"> ".repeat(100)}deep`} />);
    expect(container.querySelector("[data-plain]")).toBeNull();
    for (const refused of [`${"> ".repeat(101)}deep`, "*a _b ".repeat(1_500)]) {
      rerender(<LegalMarkdown source={refused} />);
      expect(container.querySelector("[data-plain]")?.textContent).toBe(refused);
    }
  });

  it("gives the reason the caller has for it", () => {
    render(<LegalMarkdown source={hostile["quotes"] ?? ""} unshown="Take out some levels." />);
    expect(screen.getByText("Take out some levels.")).toBeTruthy();
    expect(screen.queryByText(/shown as it was written/)).toBeNull();
  });

  it("still lays out a long text, and one nested as deep as people write", () => {
    const { container } = render(<LegalMarkdown source={`${"# Part\n\nSome *words* and **more**.\n\n".repeat(3_000)}${"> ".repeat(8)}deep`} />);
    expect(container.querySelector("[data-plain]")).toBeNull();
    expect(container.querySelectorAll("blockquote")).toHaveLength(8);
  });
});
