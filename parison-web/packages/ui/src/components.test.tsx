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
 * Tests of the kit's smaller parts: feedback, buttons, keys, the avatar, the pane, the picker, class joining,
 * formatting and the kit's strings.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, screen } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { afterEach, describe, expect, test, vi } from "vitest";

import { Avatar, initials } from "./controls/avatar.tsx";
import { Button, buttonVariants } from "./controls/button.tsx";
import { cn } from "./lib/cn.ts";
import { describeError, ErrorMessage, Loading, PaneError, type ErrorSentences } from "./surfaces/feedback.tsx";
import { absoluteTime, languageName, relativeTime } from "./lib/format.ts";
import { IconButton, Kbd } from "./controls/icon-button.tsx";
import { translateLocally, UI_CATALOGS } from "./lib/messages.ts";
import { PrismPane } from "./surfaces/prism-pane.tsx";
import { Select } from "./controls/select.tsx";

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

const UNREACHABLE = "The server cannot be reached.";

const SENTENCES: ErrorSentences = {
  unreachable: UNREACHABLE,
  failed: "Something went wrong.",
  failedStatus: (status) => `The server refused (HTTP ${status}).`,
};

describe("describeError", () => {
  test("gives a refusal's detail, else its title", () => {
    expect(describeError({ status: 409, title: "Conflict", detail: "The key is taken." }, SENTENCES)).toBe("The key is taken.");
    expect(describeError({ status: 403, title: "Forbidden", detail: null }, SENTENCES)).toBe("Forbidden");
    expect(describeError({ status: 403, title: "Forbidden", detail: "" }, SENTENCES)).toBe("Forbidden");
  });

  test("gives the unreachable sentence for status 0", () => {
    expect(describeError({ status: 0, title: "Network", detail: "fetch failed" }, SENTENCES)).toBe(UNREACHABLE);
  });

  test("recognizes a refusal by its shape, also on an Error subclass", () => {
    class ApiFailure extends Error {
      readonly status = 422;
      readonly title = "Unprocessable";
      readonly detail = "The table has no source language.";
    }
    expect(describeError(new ApiFailure("HTTP 422"), SENTENCES)).toBe("The table has no source language.");
  });

  test("gives the status sentence for a refusal that explains nothing", () => {
    expect(describeError({ status: 500 }, SENTENCES)).toBe("The server refused (HTTP 500).");
    expect(describeError(Object.assign(new Error("Boom"), { status: 500 }), SENTENCES)).toBe("The server refused (HTTP 500).");
  });

  test("gives the message of an error written for the user, also of a subclass", () => {
    class RuleError extends Error {}
    expect(describeError(new Error("The key is taken."), SENTENCES)).toBe("The key is taken.");
    expect(describeError(new RuleError("Two rows share a key."), SENTENCES)).toBe("Two rows share a key.");
  });

  test("never shows a programmer's message or a string form", () => {
    expect(describeError(new TypeError("Failed to fetch"), SENTENCES)).toBe("Something went wrong.");
    expect(describeError(new RangeError("Invalid time value"), SENTENCES)).toBe("Something went wrong.");
    expect(describeError(new DOMException("The operation was aborted.", "AbortError"), SENTENCES)).toBe("Something went wrong.");
    expect(describeError(new Error(""), SENTENCES)).toBe("Something went wrong.");
    expect(describeError("plain", SENTENCES)).toBe("Something went wrong.");
    expect(describeError({ status: "409", detail: "no" }, SENTENCES)).toBe("Something went wrong.");
    expect(describeError({ message: "object" }, SENTENCES)).toBe("Something went wrong.");
    expect(describeError(null, SENTENCES)).toBe("Something went wrong.");
  });
});

describe("Loading", () => {
  test("is a status that shows its word only after the delay", () => {
    vi.useFakeTimers();
    render(<Loading />);
    const word = screen.getByText("Loading…");
    expect(screen.getByRole("status").contains(word)).toBe(true);
    expect(word.className).toContain("invisible");
    act(() => {
      vi.advanceTimersByTime(180);
    });
    expect(word.className).not.toContain("invisible");
  });
});

describe("ErrorMessage", () => {
  test("is an alert with the description and a retry that does not submit a form", async () => {
    const user = userEvent.setup();
    const onRetry = vi.fn();
    const onSubmit = vi.fn((event: Event) => event.preventDefault());
    render(
      <form onSubmit={(event) => onSubmit(event.nativeEvent)}>
        <ErrorMessage error={{ status: 0 }} onRetry={onRetry} />
      </form>,
    );
    expect(screen.getByRole("alert").textContent).toContain(UI_CATALOGS.en.unreachable);
    await user.click(screen.getByRole("button", { name: "Try again" }));
    expect(onRetry).toHaveBeenCalledTimes(1);
    expect(onSubmit).not.toHaveBeenCalled();
  });

  test("has no retry button without a retry", () => {
    render(<PaneError error={new Error("Boom")} />);
    expect(screen.getByRole("alert").textContent).toBe("Boom");
    expect(screen.queryByRole("button")).toBeNull();
  });
});

describe("IconButton and Kbd", () => {
  test("names the button by its label, shows it as the tooltip and hides the icon", () => {
    render(<IconButton label="Add entry" icon={<svg data-testid="icon" />} />);
    const button = screen.getByRole("button", { name: "Add entry" });
    expect(button.getAttribute("title")).toBe("Add entry");
    expect(button.getAttribute("type")).toBe("button");
    expect(screen.getByTestId("icon").closest("[aria-hidden]")).not.toBeNull();
    expect(button.classList.contains("size-7")).toBe(true);
  });

  test("takes a variant's colors in the chosen square", () => {
    render(<IconButton label="Remove" icon={<svg />} variant="destructive" size="default" />);
    const button = screen.getByRole("button", { name: "Remove" });
    expect(button.classList.contains("bg-destructive")).toBe(true);
    expect(button.classList.contains("size-9")).toBe(true);
  });

  test("activates with the keyboard", async () => {
    const user = userEvent.setup();
    const onClick = vi.fn();
    render(<IconButton label="Add entry" icon={<svg />} onClick={onClick} />);
    await user.tab();
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Add entry" }));
    await user.keyboard("{Enter}");
    await user.keyboard(" ");
    expect(onClick).toHaveBeenCalledTimes(2);
  });

  test("renders a key in a kbd element", () => {
    render(<Kbd className="ml-1">F8</Kbd>);
    const key = screen.getByText("F8");
    expect(key.tagName).toBe("KBD");
    expect(key.classList.contains("ml-1")).toBe(true);
  });
});

describe("Button", () => {
  test("merges the caller's classes after the variant's", () => {
    render(<Button className="h-7">Save</Button>);
    const button = screen.getByRole("button", { name: "Save" });
    expect(button.classList.contains("h-7")).toBe(true);
    expect(button.classList.contains("h-9")).toBe(false);
  });

  test("renders its child with asChild", () => {
    render(
      <Button asChild variant="outline">
        <a href="/docs">Docs</a>
      </Button>,
    );
    expect(screen.getByRole("link", { name: "Docs" }).className).toContain("border");
  });

  test("draws each level of the action hierarchy, and the old names as aliases of the new ones", () => {
    expect(buttonVariants({ variant: "primary" })).toContain("bg-primary");
    expect(buttonVariants({ variant: "primary" })).toContain("font-semibold");
    expect(buttonVariants({ variant: "secondary" })).toMatch(/border border-border bg-secondary/);
    expect(buttonVariants({ variant: "tertiary" })).toContain("text-text-secondary");
    expect(buttonVariants({ variant: "tertiary" })).not.toMatch(/(^| )bg-/);
    expect(buttonVariants({ variant: "destructive" })).toContain("bg-destructive");
    expect(buttonVariants({ variant: "destructive-inline" })).toContain("text-state-problem-text");
    expect(buttonVariants({ variant: "destructive-inline" })).not.toMatch(/(^| )bg-/);
    expect(buttonVariants({ variant: "default" })).toBe(buttonVariants({ variant: "primary" }));
    expect(buttonVariants({ variant: "outline" })).toBe(buttonVariants({ variant: "secondary" }));
    expect(buttonVariants({ variant: "ghost" })).toBe(buttonVariants({ variant: "tertiary" }));
    expect(buttonVariants()).toBe(buttonVariants({ variant: "primary" }));
  });

  test("gives a disabled primary a translucent wash with a hairline, never the filled cobalt or an opaque slab", () => {
    const primary = buttonVariants({ variant: "primary" });
    for (const state of ["disabled", "aria-disabled"]) {
      expect(primary).toContain(`${state}:bg-foreground/[0.05]`);
      expect(primary).toContain(`${state}:border-foreground/10`);
      expect(primary).toContain(`${state}:text-foreground/50`);
      expect(primary).not.toContain(`${state}:bg-secondary`);
    }
    expect(primary).not.toContain("disabled:opacity-50");
  });

  test("keeps a disabled button with a reason focusable, described and inert", async () => {
    const user = userEvent.setup();
    const onClick = vi.fn();
    const onSubmit = vi.fn((event: { preventDefault: () => void }) => event.preventDefault());
    render(
      <form onSubmit={onSubmit}>
        <Button type="submit" disabled disabledReason="Fix the placeholder first" onClick={onClick}>
          Confirm
        </Button>
      </form>,
    );
    const button = screen.getByRole("button", { name: "Confirm" });
    expect(button.hasAttribute("disabled")).toBe(false);
    expect(button.getAttribute("aria-disabled")).toBe("true");
    const described = document.getElementById(button.getAttribute("aria-describedby") ?? "");
    expect(described?.textContent).toBe("Fix the placeholder first");
    await user.tab();
    expect(document.activeElement).toBe(button);
    await user.keyboard("{Enter}");
    await user.click(button);
    expect(onClick).not.toHaveBeenCalled();
    expect(onSubmit).not.toHaveBeenCalled();
  });

  test("is natively disabled without a reason, and ignores a reason while enabled", () => {
    render(
      <>
        <Button disabled>Save</Button>
        <Button disabledReason="Nothing to save">Send</Button>
      </>,
    );
    expect(screen.getByRole("button", { name: "Save" }).hasAttribute("disabled")).toBe(true);
    const send = screen.getByRole("button", { name: "Send" });
    expect(send.hasAttribute("aria-disabled")).toBe(false);
    expect(send.hasAttribute("aria-describedby")).toBe(false);
  });

  test("returns the variant classes for other elements", () => {
    expect(buttonVariants({ variant: "ghost", size: "sm" })).toContain("h-8");
    expect(buttonVariants()).toContain("bg-primary");
  });
});

describe("Avatar", () => {
  test("takes two initials, else two letters of the display name, else of the login name", () => {
    expect(initials({ displayName: "Mira Kowalski", username: "mira" })).toBe("MK");
    expect(initials({ displayName: "  Erik  ", username: "erik" })).toBe("ER");
    expect(initials({ displayName: "  Mira   Kowalski ", username: "mira" })).toBe("MK");
    expect(initials({ displayName: "   ", username: " aiko" })).toBe("AI");
    expect(initials({ displayName: "erik", username: "x" })).toBe("ER");
    expect(initials({ displayName: "", username: "aiko" })).toBe("AI");
  });

  test("keeps a character the reader sees as one whole", () => {
    expect(initials({ displayName: "\u{1F98A} Fox", username: "fox" })).toBe("\u{1F98A}F");
    expect(initials({ displayName: "\u{1F98A}\u{1F43B}\u{1F431}", username: "zoo" })).toBe("\u{1F98A}\u{1F43B}");
    expect(initials({ displayName: "e\u0301mile zola", username: "emile" })).toBe("E\u0301Z");
  });

  test("is hidden from assistive technology", () => {
    render(<Avatar person={{ displayName: "Mira Kowalski", username: "mira" }} />);
    expect(screen.getByText("MK").getAttribute("aria-hidden")).toBe("true");
  });

  test("never shows an agent as its person alone: a badge on the person, or the agent's own letters on a square", () => {
    const { container } = render(
      <>
        <Avatar person={{ displayName: "Mira Kowalski", username: "mira" }} />
        <Avatar person={{ displayName: "Aiko Tanaka", username: "aiko", agent: { name: "Claude", ownParticipant: false } }} />
        <Avatar person={{ displayName: "Jonas Berg", username: "jonas", agent: { name: "Lektor-Bot", ownParticipant: true } }} />
      </>,
    );
    const [person, badged, own] = Array.from(container.querySelectorAll<HTMLElement>("span[aria-hidden]")).filter((span) => span.parentElement === container);
    expect(person?.querySelector("[data-agent-badge]")).toBeNull();
    expect(person?.className).toContain("rounded-full");
    expect(badged?.textContent).toBe("AT");
    expect(badged?.dataset["agent"]).toBe("badge");
    expect(badged?.className).toContain("rounded-full");
    expect(badged?.querySelector("[data-agent-badge] svg")).not.toBeNull();
    expect(own?.textContent).toBe("LE");
    expect(own?.dataset["agent"]).toBe("own");
    expect(own?.className).toContain("rounded-md");
    expect(own?.className).not.toContain("rounded-full");
    expect(own?.querySelector("[data-agent-badge] svg")).not.toBeNull();
  });
});

describe("PrismPane", () => {
  test("renders the pane alone, or with its tile behind it when stacked", () => {
    const { container, rerender } = render(<PrismPane as="section">Content</PrismPane>);
    expect(container.querySelector("section.prism-pane")).not.toBeNull();
    expect(container.querySelector(".prism-tile")).toBeNull();
    rerender(
      <PrismPane stacked wrapperClassName="w-full">
        Content
      </PrismPane>,
    );
    expect(container.querySelector(".prism-tile")?.getAttribute("aria-hidden")).toBe("true");
    expect(container.firstElementChild?.classList.contains("w-full")).toBe(true);
  });
});

describe("Select", () => {
  test("shows the chosen option's label on a named trigger", () => {
    render(
      <Select
        aria-label="Role"
        value="EDITOR"
        onValueChange={() => undefined}
        options={[
          { value: "VIEWER", label: "Viewer" },
          { value: "EDITOR", label: "Editor" },
        ]}
      />,
    );
    expect(screen.getByRole("combobox", { name: "Role" }).textContent).toContain("Editor");
  });
});

describe("cn", () => {
  test("treats the type scale as font sizes, never as text colors", () => {
    expect(cn("text-ui", "text-muted-foreground")).toBe("text-ui text-muted-foreground");
    expect(cn("text-state-done-text", "text-caption")).toBe("text-state-done-text text-caption");
    expect(cn("text-caption", "text-heading")).toBe("text-heading");
    expect(cn("text-sm", "text-count")).toBe("text-count");
    for (const step of ["caption", "ui", "heading", "reading", "title", "count"]) {
      expect(cn(`text-${step}`, "text-foreground")).toBe(`text-${step} text-foreground`);
    }
  });

  test("keeps a caller's type step on a button beside the button's color", () => {
    render(<Button variant="tertiary" className="text-heading">Open</Button>);
    const button = screen.getByRole("button", { name: "Open" });
    expect(button.classList.contains("text-heading")).toBe(true);
    expect(button.classList.contains("text-ui")).toBe(false);
    expect(button.classList.contains("text-text-secondary")).toBe(true);
  });

  test("joins conditions and lets the last conflicting utility win", () => {
    const active = true;
    const muted = false;
    expect(cn("px-2 text-sm", active && "font-medium", muted && "opacity-50", "px-4")).toBe("text-sm font-medium px-4");
  });
});

describe("formatting", () => {
  test("describes moments relative to now in the given language", () => {
    const now = Date.parse("2026-11-25T13:00:00Z");
    expect(relativeTime("2026-11-25T10:00:00Z", "en", now)).toBe("3 hours ago");
    expect(relativeTime("2026-11-25T10:00:00Z", "de", now)).toBe("vor 3 Stunden");
    expect(relativeTime("2026-11-25T12:59:30Z", "en", now)).toBe("30 seconds ago");
    expect(relativeTime("2026-11-24T13:00:00Z", "en", now)).toBe("yesterday");
  });

  test("formats an absolute moment", () => {
    expect(absoluteTime("2026-11-25T14:02:00", "en")).toBe("Nov 25, 2026, 2:02 PM");
  });

  test("names languages and falls back to the code", () => {
    expect(languageName("de", "en")).toBe("German");
    expect(languageName("en-US-x1", "en")).toBe("en-US-x1");
  });
});

describe("the kit's strings", () => {
  test("translates in the language, its primary subtag, else English, and fills placeholders", () => {
    expect(translateLocally("cancel", undefined, "de")).toBe("Abbrechen");
    expect(translateLocally("cancel", undefined, "ja-JP")).toBe("キャンセル");
    expect(translateLocally("cancel", undefined, "fr")).toBe("Cancel");
    expect(translateLocally("notifications", { hotkey: "Alt+Shift+N" }, "en")).toBe("Notifications (Alt+Shift+N)");
    expect(translateLocally("notifications", undefined, "en")).toBe("Notifications ({{hotkey}})");
  });

  test("has the same keys in every language", () => {
    const keys = Object.keys(UI_CATALOGS.en).sort();
    expect(Object.keys(UI_CATALOGS.de).sort()).toEqual(keys);
    expect(Object.keys(UI_CATALOGS.ja).sort()).toEqual(keys);
  });
});
