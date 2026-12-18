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
 * Tests of the dialog and the confirmation dialog: naming, focus, keyboard and answers.
 *
 * @packageDocumentation
 */

import type { ConfirmRequest } from "@parison/module-sdk";
import { patience } from "@parison/module-sdk/testing";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import { Button } from "../controls/button.tsx";
import { ConfirmDialog, Dialog, type ConfirmDialogRequest } from "./dialog.tsx";
import { Input } from "../controls/input.tsx";

afterEach(() => {
  cleanup();
});

/**
 * A button that opens a dialog with a field and an action, as a view would.
 *
 * @param props - whether the dialog has a body
 * @returns the button and the dialog
 */
function Opener({ body = true }: { readonly body?: boolean }): ReactElement {
  const [open, setOpen] = useState(false);
  return (
    <>
      <button type="button" onClick={() => setOpen(true)}>
        Add language
      </button>
      <Dialog
        open={open}
        onOpenChange={setOpen}
        title="Add a language"
        description="The new column starts empty."
        footer={<Button onClick={() => setOpen(false)}>Add</Button>}
      >
        {body ? <Input aria-label="Language code" /> : null}
      </Dialog>
    </>
  );
}

describe("Dialog", () => {
  test("is a modal dialog named by its title and described by its description", async () => {
    const user = userEvent.setup();
    render(<Opener />);
    await user.click(screen.getByRole("button", { name: "Add language" }));
    const dialog = screen.getByRole("dialog", { name: "Add a language" });
    const describedBy = dialog.getAttribute("aria-describedby") ?? "";
    expect(document.getElementById(describedBy)?.textContent).toBe("The new column starts empty.");
  });

  test("focuses the first field of the body, not the close button", async () => {
    const user = userEvent.setup();
    render(<Opener />);
    await user.click(screen.getByRole("button", { name: "Add language" }));
    expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Language code" }));
  });

  test("focuses the first action when the body has nothing to focus", async () => {
    const user = userEvent.setup();
    render(<Opener body={false} />);
    await user.click(screen.getByRole("button", { name: "Add language" }));
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Add" }));
  });

  test("closes on Escape and returns the focus to the element that opened it", async () => {
    const user = userEvent.setup();
    render(<Opener />);
    const opener = screen.getByRole("button", { name: "Add language" });
    await user.click(opener);
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("dialog")).toBeNull();
    // Radix gives the focus back in a zero-delay timer after the dialog unmounted; waitFor bounds the wait at 1 s.
    await waitFor(() => expect(document.activeElement).toBe(opener), { timeout: patience(1_000) });
  });

  test("keeps the focus inside while tabbing", async () => {
    const user = userEvent.setup();
    render(<Opener />);
    await user.click(screen.getByRole("button", { name: "Add language" }));
    const dialog = screen.getByRole("dialog");
    for (let step = 0; step < 4; step += 1) {
      await user.tab();
      expect(dialog.contains(document.activeElement)).toBe(true);
    }
  });

  test("asks to close through the labeled close button", async () => {
    const user = userEvent.setup();
    const onOpenChange = vi.fn();
    render(<Dialog open onOpenChange={onOpenChange} title="Settings" />);
    await user.click(screen.getByRole("button", { name: "Close" }));
    expect(onOpenChange).toHaveBeenCalledWith(false);
  });

  test("has no description reference without a description", () => {
    render(<Dialog open onOpenChange={() => undefined} title="Settings" />);
    expect(screen.getByRole("dialog", { name: "Settings" }).hasAttribute("aria-describedby")).toBe(false);
  });

  test("names the close button in the page's language", () => {
    document.documentElement.lang = "ja";
    try {
      render(<Dialog open onOpenChange={() => undefined} title="設定" />);
      expect(screen.getByRole("button", { name: "閉じる" })).toBeTruthy();
    } finally {
      document.documentElement.lang = "";
    }
  });
});

/**
 * Renders a confirmation dialog the way the host does: one request at a time, cleared once answered.
 *
 * @param props - the request and the spy for the answers
 * @returns the dialog
 */
function Host({ request, onAnswer }: { readonly request: ConfirmDialogRequest; readonly onAnswer: (confirmed: boolean) => void }): ReactElement {
  const [pending, setPending] = useState<ConfirmDialogRequest | null>(request);
  return (
    <ConfirmDialog
      request={pending}
      onResolve={(confirmed) => {
        onAnswer(confirmed);
        setPending(null);
      }}
    />
  );
}

describe("ConfirmDialog", () => {
  const removal: ConfirmRequest = {
    title: "Remove the German column?",
    description: "Its 120 texts are removed with it.",
    confirmLabel: "Remove",
    destructive: true,
  };

  test("is an alert dialog named by the question and described by its consequence", () => {
    render(<Host request={removal} onAnswer={() => undefined} />);
    const dialog = screen.getByRole("alertdialog", { name: "Remove the German column?" });
    expect(document.getElementById(dialog.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Its 120 texts are removed with it.");
  });

  test("names what is lost under the description and describes the dialog with both", () => {
    render(<Host request={{ ...removal, consequence: "120 texts are deleted for good." }} onAnswer={() => undefined} />);
    const dialog = screen.getByRole("alertdialog", { name: "Remove the German column?" });
    const described = document.getElementById(dialog.getAttribute("aria-describedby") ?? "")?.textContent ?? "";
    expect(described).toContain("Its 120 texts are removed with it.");
    expect(described).toContain("120 texts are deleted for good.");
    expect(screen.getByText("120 texts are deleted for good.").className).toContain("text-state-problem-text");
  });

  test("describes the dialog by the consequence alone, and keeps a harmless consequence in the text color", () => {
    render(<Host request={{ title: "Reload?", confirmLabel: "Reload", consequence: "Unsaved edits are lost." }} onAnswer={() => undefined} />);
    const dialog = screen.getByRole("alertdialog", { name: "Reload?" });
    expect(document.getElementById(dialog.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Unsaved edits are lost.");
    expect(screen.getByText("Unsaved edits are lost.").className).not.toContain("text-state-problem-text");
  });

  test("marks a destructive question with a warning that assistive technology skips", () => {
    const { container } = render(<Host request={removal} onAnswer={() => undefined} />);
    expect(container.ownerDocument.querySelector("[role=alertdialog] svg.lucide-triangle-alert")).not.toBeNull();
    expect(container.ownerDocument.querySelector("[role=alertdialog] [aria-hidden=true] svg")).not.toBeNull();
  });

  test("returns the focus to the invoker after confirming, too", async () => {
    const user = userEvent.setup();
    /**
     * A button that asks the question, as a view's remove button would.
     *
     * @returns the button and the dialog
     */
    function Asker(): ReactElement {
      const [pending, setPending] = useState<ConfirmRequest | null>(null);
      return (
        <>
          <button type="button" onClick={() => setPending(removal)}>
            Remove column
          </button>
          <ConfirmDialog request={pending} onResolve={() => setPending(null)} />
        </>
      );
    }
    render(<Asker />);
    const asker = screen.getByRole("button", { name: "Remove column" });
    await user.click(asker);
    await user.click(screen.getByRole("button", { name: "Remove" }));
    await waitFor(() => expect(document.activeElement).toBe(asker), { timeout: patience(1_000) });
  });

  test("focuses the canceling button first for a destructive request, so Enter keeps everything", async () => {
    const user = userEvent.setup();
    const onAnswer = vi.fn();
    render(<Host request={removal} onAnswer={onAnswer} />);
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Cancel" }));
    expect(screen.getByRole("button", { name: "Remove" }).className).toContain("bg-destructive");
    await user.keyboard("{Enter}");
    expect(onAnswer.mock.calls).toEqual([[false]]);
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });

  test("focuses the confirming button first for a harmless request", () => {
    render(<Host request={{ title: "Reload the editor?", confirmLabel: "Reload" }} onAnswer={() => undefined} />);
    const confirm = screen.getByRole("button", { name: "Reload" });
    expect(document.activeElement).toBe(confirm);
    expect(confirm.className).not.toContain("bg-destructive");
  });

  test("answers true exactly once when confirmed", async () => {
    const user = userEvent.setup();
    const onAnswer = vi.fn();
    render(<Host request={removal} onAnswer={onAnswer} />);
    await user.click(screen.getByRole("button", { name: "Remove" }));
    expect(onAnswer.mock.calls).toEqual([[true]]);
  });

  test("answers false exactly once on Escape", async () => {
    const user = userEvent.setup();
    const onAnswer = vi.fn();
    render(<Host request={removal} onAnswer={onAnswer} />);
    await user.keyboard("{Escape}");
    expect(onAnswer.mock.calls).toEqual([[false]]);
  });

  test("answers each request once even when the caller keeps it open", async () => {
    const user = userEvent.setup();
    const onResolve = vi.fn();
    render(<ConfirmDialog request={removal} onResolve={onResolve} />);
    await user.click(screen.getByRole("button", { name: "Remove" }));
    await user.keyboard("{Escape}");
    expect(onResolve.mock.calls).toEqual([[true]]);
  });

  test("answers a new request again", async () => {
    const user = userEvent.setup();
    const onResolve = vi.fn();
    const { rerender } = render(<ConfirmDialog request={removal} onResolve={onResolve} />);
    await user.click(screen.getByRole("button", { name: "Cancel" }));
    rerender(<ConfirmDialog request={{ ...removal, title: "Remove the Japanese column?" }} onResolve={onResolve} />);
    await user.click(screen.getByRole("button", { name: "Remove" }));
    expect(onResolve.mock.calls).toEqual([[false], [true]]);
  });

  test("uses the given cancel label, else the kit's word in the page's language", () => {
    const { unmount } = render(<ConfirmDialog request={{ ...removal, cancelLabel: "Keep it" }} onResolve={() => undefined} />);
    expect(screen.getByRole("button", { name: "Keep it" })).toBeTruthy();
    unmount();
    document.documentElement.lang = "de-DE";
    try {
      render(<ConfirmDialog request={removal} onResolve={() => undefined} />);
      expect(screen.getByRole("button", { name: "Abbrechen" })).toBeTruthy();
    } finally {
      document.documentElement.lang = "";
    }
  });

  test("returns the focus to where it was when the question was asked", async () => {
    const user = userEvent.setup();
    /**
     * A button that asks the question, as a view's remove button would.
     *
     * @returns the button and the dialog
     */
    function Asker(): ReactElement {
      const [pending, setPending] = useState<ConfirmRequest | null>(null);
      return (
        <>
          <button type="button" onClick={() => setPending(removal)}>
            Remove column
          </button>
          <ConfirmDialog request={pending} onResolve={() => setPending(null)} />
        </>
      );
    }
    render(<Asker />);
    const asker = screen.getByRole("button", { name: "Remove column" });
    await user.click(asker);
    await user.click(screen.getByRole("button", { name: "Cancel" }));
    await waitFor(() => expect(document.activeElement).toBe(asker), { timeout: patience(1_000) });
  });

  test("is closed while there is no request", () => {
    render(<ConfirmDialog request={null} onResolve={() => undefined} />);
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });
});
