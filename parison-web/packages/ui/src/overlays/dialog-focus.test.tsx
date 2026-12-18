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
 * Tests of where the focus goes when the kit's dialogs open and close in the harder cases: a field with `autoFocus`,
 * an opener that is gone, a dialog opened from a menu, chained and repeated questions, nested dialogs, forms and the
 * portal container.
 *
 * @packageDocumentation
 */

import type { ConfirmRequest } from "@parison/module-sdk";
import { patience } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { useRef, useState, type ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import { Button } from "../controls/button.tsx";
import { ConfirmDialog, Dialog } from "./dialog.tsx";
import { IconButton } from "../controls/icon-button.tsx";
import { Input } from "../controls/input.tsx";
import { ContextMenu, DropdownMenu } from "./menus.tsx";
import { PortalContainerProvider } from "./portal.tsx";

afterEach(() => {
  cleanup();
});

/** How long a test waits for Radix's zero-delay focus timer. */
const SETTLE = { timeout: patience(1_000) };

describe("Dialog focus", () => {
  test("returns the focus to the opener when a field of the dialog has autoFocus", async () => {
    const user = userEvent.setup();
    /**
     * A dialog whose second field takes the focus itself.
     *
     * @returns the opener and the dialog
     */
    function AutoFocus(): ReactElement {
      const [open, setOpen] = useState(false);
      return (
        <>
          <button type="button" onClick={() => setOpen(true)}>
            Open
          </button>
          <Dialog open={open} onOpenChange={setOpen} title="Add">
            <Input aria-label="First" />
            <Input aria-label="Second" autoFocus />
          </Dialog>
        </>
      );
    }
    render(<AutoFocus />);
    const opener = screen.getByRole("button", { name: "Open" });
    await user.click(opener);
    expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Second" }));
    await user.keyboard("{Escape}");
    await waitFor(() => expect(document.activeElement).toBe(opener), SETTLE);
  });

  test("gives the focus to initialFocus when the dialog opens", async () => {
    const user = userEvent.setup();
    /**
     * A dialog that focuses its second field.
     *
     * @returns the opener and the dialog
     */
    function Initial(): ReactElement {
      const [open, setOpen] = useState(false);
      const second = useRef<HTMLInputElement>(null);
      return (
        <>
          <button type="button" onClick={() => setOpen(true)}>
            Open
          </button>
          <Dialog open={open} onOpenChange={setOpen} title="Add" initialFocus={second}>
            <Input aria-label="First" />
            <Input ref={second} aria-label="Second" />
          </Dialog>
        </>
      );
    }
    render(<Initial />);
    await user.click(screen.getByRole("button", { name: "Open" }));
    expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Second" }));
  });

  test("returns the focus to returnFocus, else to the nearest former ancestor that can take it", async () => {
    const user = userEvent.setup();
    /**
     * A list whose row opens a dialog that removes the row.
     *
     * @param props - where the focus goes back to, if anywhere
     * @returns the list and the dialog
     */
    function Rows({ explicit }: { readonly explicit: boolean }): ReactElement {
      const [open, setOpen] = useState(false);
      const [gone, setGone] = useState(false);
      const next = useRef<HTMLButtonElement>(null);
      return (
        <div role="list" aria-label="Rows" tabIndex={-1}>
          <div role="listitem">
            {gone ? null : (
              <button type="button" onClick={() => setOpen(true)}>
                Remove row
              </button>
            )}
          </div>
          <button ref={next} type="button">
            Next row
          </button>
          <Dialog
            open={open}
            onOpenChange={setOpen}
            title="Remove the row?"
            returnFocus={explicit ? next : undefined}
            footer={
              <Button
                onClick={() => {
                  setGone(true);
                  setOpen(false);
                }}
              >
                Remove
              </Button>
            }
          />
        </div>
      );
    }
    const { unmount } = render(<Rows explicit />);
    await user.click(screen.getByRole("button", { name: "Remove row" }));
    await user.click(screen.getByRole("button", { name: "Remove" }));
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("button", { name: "Next row" })), SETTLE);
    unmount();

    render(<Rows explicit={false} />);
    await user.click(screen.getByRole("button", { name: "Remove row" }));
    await user.click(screen.getByRole("button", { name: "Remove" }));
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("list", { name: "Rows" })), SETTLE);
  });

  test("returns the focus to the trigger of the menu the dialog was opened from", async () => {
    const user = userEvent.setup();
    /**
     * A menu whose entry opens a dialog, as a toolbar's "More" menu does.
     *
     * @returns the menu and the dialog
     */
    function MenuDialog(): ReactElement {
      const [open, setOpen] = useState(false);
      return (
        <>
          <DropdownMenu.Root>
            <DropdownMenu.Trigger asChild>
              <IconButton label="More" icon={<span />} />
            </DropdownMenu.Trigger>
            <DropdownMenu.Content>
              <DropdownMenu.Item onSelect={() => setOpen(true)}>Rename…</DropdownMenu.Item>
            </DropdownMenu.Content>
          </DropdownMenu.Root>
          <Dialog open={open} onOpenChange={setOpen} title="Rename">
            <Input aria-label="Name" />
          </Dialog>
        </>
      );
    }
    render(<MenuDialog />);
    const trigger = screen.getByRole("button", { name: "More" });
    trigger.focus();
    await user.keyboard("{Enter}");
    expect(document.activeElement).toBe(screen.getByRole("menuitem", { name: "Rename…" }));
    await user.keyboard("{Enter}");
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Name" })), SETTLE);
    await user.keyboard("{Escape}");
    await waitFor(() => expect(document.activeElement).toBe(trigger), SETTLE);
  });

  test("returns the focus to where it was before a context menu opened the dialog", async () => {
    const user = userEvent.setup();
    const onResolve = vi.fn();
    /**
     * A row with a context menu whose entry asks a question.
     *
     * @returns the row, the menu and the question
     */
    function RowMenu(): ReactElement {
      const [request, setRequest] = useState<ConfirmRequest | null>(null);
      return (
        <>
          <ContextMenu.Root>
            <ContextMenu.Trigger asChild>
              <button type="button">Row</button>
            </ContextMenu.Trigger>
            <ContextMenu.Content>
              <ContextMenu.Item onSelect={() => setRequest({ title: "Remove?", confirmLabel: "Remove", destructive: true })}>
                Remove…
              </ContextMenu.Item>
            </ContextMenu.Content>
          </ContextMenu.Root>
          <ConfirmDialog
            request={request}
            onResolve={(confirmed) => {
              onResolve(confirmed);
              setRequest(null);
            }}
          />
        </>
      );
    }
    render(<RowMenu />);
    const row = screen.getByRole("button", { name: "Row" });
    row.focus();
    fireEvent.contextMenu(row);
    await user.click(screen.getByRole("menuitem", { name: "Remove…" }));
    await waitFor(() => expect(screen.getByRole("alertdialog", { name: "Remove?" })).toBeTruthy(), SETTLE);
    await user.keyboard("{Escape}");
    expect(onResolve.mock.calls).toEqual([[false]]);
    await waitFor(() => expect(document.activeElement).toBe(row), SETTLE);
  });

  test("submits its form with Enter in a field and not without one", async () => {
    const user = userEvent.setup();
    const onSubmit = vi.fn();
    const { rerender } = render(
      <Dialog open onOpenChange={() => undefined} title="Add" onSubmit={onSubmit} footer={<Button type="submit">Add</Button>}>
        <Input aria-label="Code" />
      </Dialog>,
    );
    await user.type(screen.getByRole("textbox", { name: "Code" }), "de{Enter}");
    expect(onSubmit).toHaveBeenCalledTimes(1);
    await user.click(screen.getByRole("button", { name: "Add" }));
    expect(onSubmit).toHaveBeenCalledTimes(2);
    rerender(
      <Dialog open onOpenChange={() => undefined} title="Add">
        <Input aria-label="Code" />
      </Dialog>,
    );
    expect(screen.getByRole("dialog").querySelector("form")).toBeNull();
  });

  test("keeps a required field's validation before submitting", async () => {
    const user = userEvent.setup();
    const onSubmit = vi.fn();
    render(
      <Dialog open onOpenChange={() => undefined} title="Add" onSubmit={onSubmit} footer={<Button type="submit">Add</Button>}>
        <Input aria-label="Code" required />
      </Dialog>,
    );
    await user.click(screen.getByRole("button", { name: "Add" }));
    expect(onSubmit).not.toHaveBeenCalled();
  });

  test("portals into the provided container, else to the document body", () => {
    const container = document.createElement("div");
    document.body.append(container);
    try {
      const first = render(
        <PortalContainerProvider container={container}>
          <Dialog open onOpenChange={() => undefined} title="Inside" />
        </PortalContainerProvider>,
      );
      expect(container.contains(screen.getByRole("dialog", { name: "Inside" }))).toBe(true);
      first.unmount();
      const second = render(
        <PortalContainerProvider container={container}>
          <ConfirmDialog request={{ title: "Sure?", confirmLabel: "Yes" }} onResolve={() => undefined} />
        </PortalContainerProvider>,
      );
      expect(container.contains(screen.getByRole("alertdialog", { name: "Sure?" }))).toBe(true);
      second.unmount();
      render(<Dialog open onOpenChange={() => undefined} title="Outside" />);
      const dialog = screen.getByRole("dialog", { name: "Outside" });
      expect(container.contains(dialog)).toBe(false);
      expect(document.body.contains(dialog)).toBe(true);
    } finally {
      container.remove();
    }
  });
});

describe("ConfirmDialog questions", () => {
  const harmless: ConfirmRequest = { title: "Reload the editor?", confirmLabel: "Reload" };
  const destructive: ConfirmRequest = { title: "Delete 120 texts?", confirmLabel: "Delete", destructive: true };

  test("starts a destructive question that follows another at once on the canceling button", async () => {
    const user = userEvent.setup();
    const answers: string[] = [];
    /**
     * Asks a harmless question and, once it is confirmed, a destructive one without closing in between.
     *
     * @returns the opener and the dialog
     */
    function Chain(): ReactElement {
      const [request, setRequest] = useState<ConfirmRequest | null>(null);
      return (
        <>
          <button type="button" onClick={() => setRequest(harmless)}>
            Ask
          </button>
          <ConfirmDialog
            request={request}
            onResolve={(confirmed) => {
              answers.push(`${request?.title ?? ""} ${String(confirmed)}`);
              setRequest(request === harmless && confirmed ? destructive : null);
            }}
          />
        </>
      );
    }
    render(<Chain />);
    const opener = screen.getByRole("button", { name: "Ask" });
    await user.click(opener);
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Reload" }));
    await user.keyboard("{Enter}");
    await waitFor(() => expect(screen.getByRole("alertdialog", { name: "Delete 120 texts?" })).toBeTruthy(), SETTLE);
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("button", { name: "Cancel" })), SETTLE);
    await user.keyboard("{Enter}");
    expect(answers).toEqual(["Reload the editor? true", "Delete 120 texts? false"]);
    await waitFor(() => expect(document.activeElement).toBe(opener), SETTLE);
  });

  test("answers the same request object again after it was closed", async () => {
    const user = userEvent.setup();
    const onAnswer = vi.fn();
    /**
     * Asks one constant question each time the button is pressed.
     *
     * @returns the opener and the dialog
     */
    function Reuse(): ReactElement {
      const [request, setRequest] = useState<ConfirmRequest | null>(null);
      return (
        <>
          <button type="button" onClick={() => setRequest(destructive)}>
            Ask
          </button>
          <ConfirmDialog
            request={request}
            onResolve={(confirmed) => {
              onAnswer(confirmed);
              setRequest(null);
            }}
          />
        </>
      );
    }
    render(<Reuse />);
    await user.click(screen.getByRole("button", { name: "Ask" }));
    await user.keyboard("{Escape}");
    await user.click(screen.getByRole("button", { name: "Ask" }));
    expect(screen.getByRole("alertdialog")).toBeTruthy();
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(onAnswer.mock.calls).toEqual([[false], [false]]);
  });

  test("asks inside a dialog, hides the dialog meanwhile and gives the focus back to it", async () => {
    const user = userEvent.setup();
    const onAnswer = vi.fn();
    /**
     * A dialog whose action asks before it discards.
     *
     * @returns the opener, the dialog and the question
     */
    function Nested(): ReactElement {
      const [open, setOpen] = useState(true);
      const [request, setRequest] = useState<ConfirmRequest | null>(null);
      return (
        <>
          <Dialog
            open={open}
            onOpenChange={setOpen}
            title="Outer"
            footer={<Button onClick={() => setRequest({ title: "Discard?", confirmLabel: "Discard", destructive: true })}>Discard…</Button>}
          >
            <Input aria-label="Field" />
          </Dialog>
          <ConfirmDialog
            request={request}
            onResolve={(confirmed) => {
              onAnswer(confirmed);
              setRequest(null);
            }}
          />
        </>
      );
    }
    render(<Nested />);
    const discard = screen.getByRole("button", { name: "Discard…" });
    await user.click(discard);
    const inner = screen.getByRole("alertdialog", { name: "Discard?" });
    expect(inner.closest("[aria-hidden=true]")).toBeNull();
    expect(screen.queryByRole("dialog", { name: "Outer" })).toBeNull();
    await user.keyboard("{Escape}");
    expect(onAnswer.mock.calls).toEqual([[false]]);
    expect(screen.getByRole("dialog", { name: "Outer" })).toBeTruthy();
    await waitFor(() => expect(document.activeElement).toBe(discard), SETTLE);
  });

  test("calls a returnFocus function after the answer", async () => {
    const user = userEvent.setup();
    const order: string[] = [];
    /**
     * A question that names where the focus goes once answered.
     *
     * @returns the opener, a target and the dialog
     */
    function Target(): ReactElement {
      const [request, setRequest] = useState<ConfirmRequest | null>(null);
      const target = useRef<HTMLButtonElement>(null);
      return (
        <>
          <button type="button" onClick={() => setRequest(harmless)}>
            Ask
          </button>
          <button ref={target} type="button">
            Target
          </button>
          <ConfirmDialog
            request={request}
            returnFocus={() => {
              order.push("returnFocus");
              return target.current;
            }}
            onResolve={() => {
              order.push("resolve");
              setRequest(null);
            }}
          />
        </>
      );
    }
    render(<Target />);
    await user.click(screen.getByRole("button", { name: "Ask" }));
    await user.click(screen.getByRole("button", { name: "Reload" }));
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("button", { name: "Target" })), SETTLE);
    expect(order).toEqual(["resolve", "returnFocus"]);
  });

  test("ignores a second answer to one question before the caller re-renders", () => {
    const onResolve = vi.fn();
    render(<ConfirmDialog request={destructive} onResolve={onResolve} />);
    act(() => {
      fireEvent.keyDown(document.activeElement ?? document.body, { key: "Escape" });
      fireEvent.keyDown(document.activeElement ?? document.body, { key: "Escape" });
    });
    expect(onResolve.mock.calls).toEqual([[false]]);
  });
});
