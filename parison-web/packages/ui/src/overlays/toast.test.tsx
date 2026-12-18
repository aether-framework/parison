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
 * Tests of the toast store and the toaster.
 *
 * @packageDocumentation
 */

import { patience } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { afterEach, describe, expect, test, vi } from "vitest";

import { createToastStore, MAX_TOASTS } from "./toast.ts";
import { TOAST_HOTKEY, Toaster, toastDuration } from "./toaster.tsx";

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  document.documentElement.lang = "";
});

describe("a toaster that is held back", () => {
  test("shows nothing, and each toast has its full time once it is let go", () => {
    vi.useFakeTimers();
    const store = createToastStore();
    store.show({ message: "kept" });
    const view = render(<Toaster store={store} held />);
    act(() => void vi.advanceTimersByTime(10 * toastDuration({ id: "toast-1", message: "kept" })));
    expect(screen.queryByText("kept")).toBeNull();
    expect(store.getSnapshot()).toHaveLength(1);
    view.rerender(<Toaster store={store} />);
    act(() => void vi.advanceTimersByTime(toastDuration({ id: "toast-1", message: "kept" }) - 100));
    expect(screen.getByText("kept")).toBeTruthy();
    act(() => void vi.advanceTimersByTime(200));
    expect(store.getSnapshot()).toHaveLength(0);
  });

  test("takes back what it showed and shows it again", () => {
    const store = createToastStore();
    store.show({ message: "shown" });
    const view = render(<Toaster store={store} />);
    expect(screen.getByText("shown")).toBeTruthy();
    view.rerender(<Toaster store={store} held />);
    expect(screen.queryByText("shown")).toBeNull();
    view.rerender(<Toaster store={store} />);
    expect(screen.getByText("shown")).toBeTruthy();
  });
});

describe("createToastStore", () => {
  test("empties on request and tells its listeners once", () => {
    const store = createToastStore();
    store.show({ message: "one" });
    store.show({ message: "two" });
    const listener = vi.fn();
    store.subscribe(listener);
    store.clear();
    expect(store.getSnapshot()).toEqual([]);
    expect(listener).toHaveBeenCalledTimes(1);
    store.clear();
    expect(listener, "an empty store has nothing to tell").toHaveBeenCalledTimes(1);
  });

  test("starts empty", () => {
    expect(createToastStore().getSnapshot()).toEqual([]);
  });

  test("shows toasts oldest first with ids counted per store", () => {
    const store = createToastStore();
    expect(store.show({ message: "one" })).toBe("toast-1");
    expect(store.show({ message: "two", kind: "error" })).toBe("toast-2");
    expect(store.getSnapshot()).toEqual([
      { id: "toast-1", message: "one" },
      { id: "toast-2", message: "two", kind: "error" },
    ]);
    expect(createToastStore().show({ message: "elsewhere" })).toBe("toast-1");
  });

  test("copies the toast, so later changes to the caller's object show nothing", () => {
    const store = createToastStore();
    const toast = { message: "before" };
    store.show(toast);
    toast.message = "after";
    expect(store.getSnapshot()[0]?.message).toBe("before");
  });

  test("keeps the snapshot identical until something changes", () => {
    const store = createToastStore();
    store.show({ message: "one" });
    const first = store.getSnapshot();
    expect(store.getSnapshot()).toBe(first);
    store.dismiss("toast-99");
    expect(store.getSnapshot()).toBe(first);
    store.dismiss("toast-1");
    expect(store.getSnapshot()).not.toBe(first);
    expect(store.getSnapshot()).toEqual([]);
  });

  test("dismisses only the given toast and never reuses its id", () => {
    const store = createToastStore();
    store.show({ message: "one" });
    store.show({ message: "two" });
    store.dismiss("toast-1");
    expect(store.getSnapshot().map((toast) => toast.id)).toEqual(["toast-2"]);
    expect(store.show({ message: "three" })).toBe("toast-3");
  });

  test("keeps at most the newest five toasts", () => {
    const store = createToastStore();
    for (let index = 1; index <= MAX_TOASTS + 2; index += 1) {
      store.show({ message: `toast ${index}` });
    }
    expect(MAX_TOASTS).toBe(5);
    expect(store.getSnapshot().map((toast) => toast.message)).toEqual(["toast 3", "toast 4", "toast 5", "toast 6", "toast 7"]);
  });

  test("drops the oldest toast that is not an error first, so an unread failure stays", () => {
    const store = createToastStore();
    store.show({ message: "failed", kind: "error" });
    for (let index = 1; index <= MAX_TOASTS; index += 1) {
      store.show({ message: `toast ${index}` });
    }
    expect(store.getSnapshot().map((toast) => toast.message)).toEqual(["failed", "toast 2", "toast 3", "toast 4", "toast 5"]);
  });

  test("drops the oldest error only when every toast is an error", () => {
    const store = createToastStore();
    for (let index = 1; index <= MAX_TOASTS + 1; index += 1) {
      store.show({ message: `error ${index}`, kind: "error" });
    }
    expect(store.getSnapshot().map((toast) => toast.message)).toEqual(["error 2", "error 3", "error 4", "error 5", "error 6"]);
  });

  test("notifies listeners after each change, in the order they subscribed, until they unsubscribe", () => {
    const store = createToastStore();
    const calls: string[] = [];
    const stopFirst = store.subscribe(() => calls.push(`first ${store.getSnapshot().length}`));
    store.subscribe(() => calls.push(`second ${store.getSnapshot().length}`));
    store.show({ message: "one" });
    stopFirst();
    stopFirst();
    store.dismiss("toast-1");
    store.dismiss("toast-1");
    expect(calls).toEqual(["first 1", "second 1", "second 0"]);
  });

  test("lets a listener unsubscribe while being notified without skipping the others", () => {
    const store = createToastStore();
    const calls: string[] = [];
    const stop = store.subscribe(() => {
      calls.push("first");
      stop();
    });
    store.subscribe(() => calls.push("second"));
    store.show({ message: "one" });
    store.show({ message: "two" });
    expect(calls).toEqual(["first", "second", "second"]);
  });
});

describe("toastDuration", () => {
  test("gives a toast with an action ten seconds, and errors longer than the rest", () => {
    expect(toastDuration({ id: "a", message: "m" })).toBe(5_000);
    expect(toastDuration({ id: "a", message: "m", kind: "success" })).toBe(5_000);
    expect(toastDuration({ id: "a", message: "m", kind: "error" })).toBe(8_000);
    expect(toastDuration({ id: "a", message: "m", kind: "error", action: { label: "Undo", run: () => undefined } })).toBe(10_000);
  });
});

describe("Toaster", () => {
  test("shows the store's toasts and removes one when its close button is chosen", async () => {
    const user = userEvent.setup();
    const store = createToastStore();
    render(<Toaster store={store} />);
    act(() => {
      store.show({ message: "Saved", kind: "success" });
    });
    expect(screen.getByText("Saved")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Dismiss" }));
    expect(store.getSnapshot()).toEqual([]);
    expect(screen.queryByText("Saved")).toBeNull();
  });

  test("runs the action once and closes the toast", async () => {
    const user = userEvent.setup();
    const store = createToastStore();
    const run = vi.fn();
    render(<Toaster store={store} />);
    act(() => {
      store.show({ message: "Entry removed", action: { label: "Undo", run } });
    });
    await user.click(screen.getByRole("button", { name: "Undo" }));
    expect(run).toHaveBeenCalledTimes(1);
    expect(store.getSnapshot()).toEqual([]);
  });

  test("times a toast out and removes it from the store", () => {
    vi.useFakeTimers();
    const store = createToastStore();
    render(<Toaster store={store} />);
    act(() => {
      store.show({ message: "Copied" });
    });
    act(() => {
      vi.advanceTimersByTime(4_900);
    });
    expect(store.getSnapshot()).toHaveLength(1);
    act(() => {
      vi.advanceTimersByTime(200);
    });
    expect(store.getSnapshot()).toEqual([]);
  });

  test("names the toast region with the hotkey that reaches it", () => {
    const store = createToastStore();
    render(<Toaster store={store} />);
    expect(TOAST_HOTKEY).toBe("F6");
    expect(screen.getByRole("region", { name: "Notifications (F6)" })).toBeTruthy();
  });

  test("keeps a toast with an action for ten seconds, then removes it", () => {
    vi.useFakeTimers();
    const store = createToastStore();
    render(<Toaster store={store} />);
    act(() => {
      store.show({ message: "Entry removed", action: { label: "Undo", run: () => undefined } });
    });
    act(() => {
      vi.advanceTimersByTime(9_000);
    });
    expect(store.getSnapshot()).toHaveLength(1);
    act(() => {
      vi.advanceTimersByTime(1_500);
    });
    expect(store.getSnapshot()).toHaveLength(0);
  });

  test("keeps an undo toast while the pointer is over it and times it out afterwards", () => {
    vi.useFakeTimers();
    const store = createToastStore();
    render(<Toaster store={store} />);
    act(() => {
      store.show({ message: "Entry removed", action: { label: "Undo", run: () => undefined } });
    });
    const viewport = screen.getByRole("region", { name: /Notifications/ });
    act(() => {
      fireEvent.pointerEnter(viewport);
      fireEvent.pointerMove(viewport);
      vi.advanceTimersByTime(60_000);
    });
    expect(store.getSnapshot()).toHaveLength(1);
    act(() => {
      fireEvent.pointerLeave(viewport);
      vi.advanceTimersByTime(10_500);
    });
    expect(store.getSnapshot()).toHaveLength(0);
  });

  test("keeps an undo toast while it has the focus, reaches Undo by keyboard, and returns the focus", () => {
    vi.useFakeTimers();
    const store = createToastStore();
    const run = vi.fn();
    render(
      <>
        <button type="button">Remove row</button>
        <Toaster store={store} />
      </>,
    );
    const invoker = screen.getByRole("button", { name: "Remove row" });
    invoker.focus();
    act(() => {
      store.show({ message: "Entry removed", action: { label: "Undo", run } });
    });
    act(() => {
      fireEvent.keyDown(document, { key: TOAST_HOTKEY });
    });
    const undo = screen.getByRole("button", { name: "Undo" });
    act(() => {
      undo.focus();
      vi.advanceTimersByTime(60_000);
    });
    expect(store.getSnapshot()).toHaveLength(1);
    expect(document.activeElement).toBe(undo);
    act(() => {
      fireEvent.click(undo);
    });
    expect(run).toHaveBeenCalledTimes(1);
    expect(store.getSnapshot()).toHaveLength(0);
    expect(document.activeElement).toBe(invoker);
  });

  test("announces an undo toast politely", async () => {
    const store = createToastStore();
    render(<Toaster store={store} />);
    act(() => {
      store.show({ message: "Entry removed", action: { label: "Undo", run: () => undefined } });
    });
    await waitFor(() => {
      const polite = [...document.querySelectorAll("[aria-live=polite]")].map((node) => node.textContent);
      const assertive = [...document.querySelectorAll("[aria-live=assertive]")].map((node) => node.textContent);
      expect(polite.some((text) => text.includes("Entry removed"))).toBe(true);
      expect(assertive.some((text) => text.includes("Entry removed"))).toBe(false);
    }, { timeout: patience(1_000) });
  });

  test("announces how to reach a toast's action in place of the button", () => {
    const store = createToastStore();
    render(<Toaster store={store} />);
    act(() => {
      store.show({ message: "Entry removed", action: { label: "Undo", run: () => undefined } });
    });
    const action = screen.getByRole("button", { name: "Undo" });
    expect(action.getAttribute("data-radix-toast-announce-alt")).toBe("Press F6 to reach “Undo”.");
  });

  test("announces errors assertively and everything else politely", async () => {
    const store = createToastStore();
    render(<Toaster store={store} />);
    act(() => {
      store.show({ message: "Saved", kind: "success" });
      store.show({ message: "Not saved", kind: "error" });
    });
    await waitFor(() => {
      const assertive = [...document.querySelectorAll("[aria-live=assertive]")].map((node) => node.textContent);
      const polite = [...document.querySelectorAll("[aria-live=polite]")].map((node) => node.textContent);
      expect(assertive.some((text) => text.includes("Not saved"))).toBe(true);
      expect(polite.some((text) => text.includes("Saved") && !text.includes("Not saved"))).toBe(true);
    }, { timeout: patience(1_000) });
  });

  test("moves the focus to the toasts with F6 while some show, from a text field too, and never types", async () => {
    const user = userEvent.setup();
    const store = createToastStore();
    render(
      <>
        <input aria-label="Text" />
        <Toaster store={store} />
      </>,
    );
    const field = screen.getByRole("textbox", { name: "Text" });
    field.focus();
    await user.keyboard("{F6}");
    expect(document.activeElement).toBe(field);
    act(() => {
      store.show({ message: "Saved" });
    });
    await user.keyboard("{Shift>}{F6}{/Shift}");
    expect(document.activeElement).toBe(field);
    await user.keyboard("{F6}");
    expect(screen.getByRole("region", { name: "Notifications (F6)" }).contains(document.activeElement)).toBe(true);
    expect((field as HTMLInputElement).value).toBe("");
  });

  test("follows a change of the page's language while it shows", async () => {
    const store = createToastStore();
    render(<Toaster store={store} />);
    expect(screen.getByRole("region", { name: "Notifications (F6)" })).toBeTruthy();
    act(() => {
      document.documentElement.lang = "ja";
    });
    await waitFor(() => expect(screen.getByRole("region", { name: "通知（F6）" })).toBeTruthy(), { timeout: patience(1_000) });
  });

  test("speaks German on a German page", () => {
    document.documentElement.lang = "de";
    try {
      const store = createToastStore();
      render(<Toaster store={store} />);
      act(() => {
        store.show({ message: "Gespeichert" });
      });
      expect(screen.getByRole("button", { name: "Ausblenden" })).toBeTruthy();
    } finally {
      document.documentElement.lang = "";
    }
  });
});
