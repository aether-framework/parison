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
 * Tests of the kit's form controls: the text area, the checkbox, the select and the combobox, for keyboard and
 * assistive technology.
 *
 * @packageDocumentation
 */

import { patience } from "@parison/module-sdk/testing";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import { Checkbox } from "./checkbox.tsx";
import { Combobox, type ComboboxOption } from "./combobox.tsx";
import { Dialog } from "../overlays/dialog.tsx";
import { Label, Textarea } from "./input.tsx";
import { Select, type SelectOption } from "./select.tsx";

afterEach(() => {
  cleanup();
  document.documentElement.lang = "";
});

describe("Textarea", () => {
  test("is a multi-line text box that keeps Enter as a new line and shows the error state", async () => {
    const user = userEvent.setup();
    render(<Textarea aria-label="German" aria-invalid className="max-h-40" />);
    const field = screen.getByRole("textbox", { name: "German" });
    expect(field.tagName).toBe("TEXTAREA");
    await user.type(field, "Zeile eins{Enter}Zeile zwei");
    expect((field as HTMLTextAreaElement).value).toBe("Zeile eins\nZeile zwei");
    expect(field.className).toContain("aria-invalid:border-destructive");
    expect(field.className).toContain("max-h-40");
    expect(field.className).toContain("border-field-edge");
  });
});

describe("Checkbox", () => {
  /**
   * A labeled checkbox with its state.
   *
   * @param props - the first state
   * @returns the box and its label
   */
  function Box({ initial }: { readonly initial: boolean | "indeterminate" }): ReactElement {
    const [checked, setChecked] = useState<boolean | "indeterminate">(initial);
    return (
      <>
        <Checkbox id="missing" checked={checked} onCheckedChange={setChecked} />
        <Label htmlFor="missing">Only missing</Label>
      </>
    );
  }

  test("is a checkbox named by its label that Space and a click on the label toggle", async () => {
    const user = userEvent.setup();
    render(<Box initial={false} />);
    const box = screen.getByRole("checkbox", { name: "Only missing" });
    expect(box.getAttribute("aria-checked")).toBe("false");
    box.focus();
    await user.keyboard(" ");
    expect(box.getAttribute("aria-checked")).toBe("true");
    await user.click(screen.getByText("Only missing"));
    expect(box.getAttribute("aria-checked")).toBe("false");
  });

  test("is announced as mixed while indeterminate and becomes ticked when chosen", async () => {
    const user = userEvent.setup();
    const onCheckedChange = vi.fn();
    const { rerender } = render(<Box initial="indeterminate" />);
    const box = screen.getByRole("checkbox", { name: "Only missing" });
    expect(box.getAttribute("aria-checked")).toBe("mixed");
    await user.click(box);
    expect(box.getAttribute("aria-checked")).toBe("true");
    rerender(<Checkbox aria-label="Disabled" checked={false} disabled onCheckedChange={onCheckedChange} />);
    await user.click(screen.getByRole("checkbox", { name: "Disabled" }));
    expect(onCheckedChange).not.toHaveBeenCalled();
  });
});

describe("Select", () => {
  const roles: readonly SelectOption[] = [
    { value: "VIEWER", label: "Viewer", description: "Can read" },
    { value: "EDITOR", label: "Editor" },
    { value: "OWNER", label: "Owner", disabled: true },
  ];

  /**
   * A labeled select with its state.
   *
   * @param props - the first value
   * @returns the label and the select
   */
  function Role({ initial }: { readonly initial: string }): ReactElement {
    const [value, setValue] = useState(initial);
    return (
      <>
        <Label htmlFor="role">Role</Label>
        <Select id="role" value={value} onValueChange={setValue} options={roles} placeholder="Choose a role" aria-describedby="hint" aria-invalid />
        <p id="hint">Owners are set elsewhere.</p>
      </>
    );
  }

  test("shows the placeholder while nothing is chosen and passes the description and error state to the trigger", () => {
    render(<Role initial="" />);
    const trigger = screen.getByRole("combobox", { name: "Role" });
    expect(trigger.textContent).toContain("Choose a role");
    expect(trigger.getAttribute("aria-describedby")).toBe("hint");
    expect(trigger.getAttribute("aria-invalid")).toBe("true");
  });

  test("opens from the keyboard, names its list like the trigger, describes options and chooses with Enter", async () => {
    const user = userEvent.setup();
    render(<Role initial="EDITOR" />);
    const trigger = screen.getByRole("combobox", { name: "Role" });
    trigger.focus();
    await user.keyboard("{Enter}");
    const list = await screen.findByRole("listbox", { name: "Role" });
    const viewer = screen.getByRole("option", { name: "Viewer" });
    expect(document.getElementById(viewer.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Can read");
    expect(list.contains(document.activeElement)).toBe(true);
    await user.keyboard("{ArrowUp}");
    expect(document.activeElement).toBe(viewer);
    await user.keyboard("{Enter}");
    await waitFor(() => expect(screen.queryByRole("listbox")).toBeNull(), { timeout: patience(1_000) });
    expect(trigger.textContent).toContain("Viewer");
  });

  test("submits its value under its name in a form", () => {
    render(
      <form aria-label="Member">
        <Select name="role" aria-label="Role" value="EDITOR" onValueChange={() => undefined} options={roles} required />
      </form>,
    );
    const form = screen.getByRole("form", { name: "Member" }) as HTMLFormElement;
    expect(new FormData(form).get("role")).toBe("EDITOR");
  });

  test("marks a label and a second name with their own languages, in the list and in the closed control", async () => {
    const user = userEvent.setup();
    const languages: readonly SelectOption[] = [
      { value: "ja", label: "Japanese", secondary: { text: "日本語", lang: "ja" } },
      { value: "de", label: "Deutsch", lang: "de" },
    ];
    render(<Select aria-label="Translate into" value="ja" onValueChange={() => undefined} options={languages} />);
    const trigger = screen.getByRole("combobox", { name: "Translate into" });
    expect(trigger.textContent).toContain("Japanese · 日本語");
    expect(trigger.querySelector('[lang="ja"]')?.textContent).toBe("日本語");
    trigger.focus();
    await user.keyboard("{Enter}");
    const german = await screen.findByRole("option", { name: "Deutsch" });
    expect(german.querySelector('[lang="de"]')?.textContent).toBe("Deutsch");
    expect(screen.getByRole("option", { name: /Japanese/ }).querySelector('[lang="ja"]')?.textContent).toBe("日本語");
  });
});

describe("Combobox", () => {
  const languages: readonly ComboboxOption[] = [
    { value: "de", label: "German", keywords: ["Deutsch"] },
    { value: "ja", label: "Japanese", keywords: ["日本語"], description: "Japan" },
    { value: "fr", label: "French", disabled: true },
    { value: "pt-BR", label: "Portuguese (Brazil)", keywords: ["Português"] },
  ];

  /**
   * A labeled language picker with its state.
   *
   * @param props - the first value and whether typed tags are accepted
   * @returns the label and the picker
   */
  function Picker({ initial = null, typed = false }: { readonly initial?: string | null; readonly typed?: boolean }): ReactElement {
    const [value, setValue] = useState<string | null>(initial);
    return (
      <>
        <Label htmlFor="locale">Language</Label>
        <Combobox
          id="locale"
          value={value}
          onValueChange={setValue}
          options={languages}
          placeholder="Search languages"
          {...(typed ? { acceptTyped: (text: string) => (/^[a-z]{2,3}(-[A-Za-z0-9]+)*$/.test(text) ? text : null) } : {})}
        />
        <span data-testid="value">{value ?? ""}</span>
      </>
    );
  }

  test("is a collapsed combobox named by its label that shows the chosen value's label", () => {
    render(<Picker initial="ja" />);
    const field = screen.getByRole("combobox", { name: "Language" });
    expect(field.getAttribute("aria-expanded")).toBe("false");
    expect(field.getAttribute("aria-autocomplete")).toBe("list");
    expect((field as HTMLInputElement).value).toBe("Japanese");
  });

  test("filters by label, keyword and accents as the user types, and chooses with the arrow keys and Enter", async () => {
    const user = userEvent.setup();
    render(<Picker />);
    const field = screen.getByRole("combobox", { name: "Language" });
    await user.type(field, "portugues");
    expect(field.getAttribute("aria-expanded")).toBe("true");
    const list = screen.getByRole("listbox", { name: "Language" });
    expect(field.getAttribute("aria-controls")).toBe(list.id);
    expect(screen.getAllByRole("option").map((option) => option.textContent)).toEqual(["Portuguese (Brazil)"]);
    expect(field.getAttribute("aria-activedescendant")).toBe(screen.getByRole("option").id);
    await user.keyboard("{Enter}");
    expect(screen.getByTestId("value").textContent).toBe("pt-BR");
    expect((field as HTMLInputElement).value).toBe("Portuguese (Brazil)");
    expect(field.getAttribute("aria-expanded")).toBe("false");
    expect(document.activeElement).toBe(field);
  });

  test("a click on a field that shows a chosen value and typing replaces the value's text instead of adding to it", async () => {
    const user = userEvent.setup();
    render(<Picker initial="de" />);
    const field = screen.getByRole("combobox", { name: "Language" });
    await user.click(field);
    await user.keyboard("japan");
    expect((field as HTMLInputElement).value).toBe("japan");
    expect(screen.getAllByRole("option").map((option) => option.textContent)).toEqual(["JapaneseJapan"]);
    await user.keyboard("{Enter}");
    expect(screen.getByTestId("value").textContent).toBe("ja");
    // Tabbing into the field selects the value too.
    field.blur();
    await user.tab();
    expect(document.activeElement).toBe(field);
    await user.keyboard("germ");
    expect((field as HTMLInputElement).value).toBe("germ");
  });

  test("moves with the arrow keys over disabled choices, wraps around and marks the chosen one selected", async () => {
    const user = userEvent.setup();
    render(<Picker initial="ja" />);
    const field = screen.getByRole("combobox", { name: "Language" });
    field.focus();
    await user.keyboard("{ArrowDown}");
    const active = (): string | null => document.getElementById(field.getAttribute("aria-activedescendant") ?? "")?.textContent ?? null;
    expect(active()).toContain("Japanese");
    expect(screen.getByRole("option", { name: "Japanese" }).getAttribute("aria-selected")).toBe("true");
    const japanese = screen.getByRole("option", { name: "Japanese" });
    expect(document.getElementById(japanese.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Japan");
    await user.keyboard("{ArrowDown}");
    expect(active()).toBe("Portuguese (Brazil)");
    await user.keyboard("{ArrowDown}");
    expect(active()).toBe("German");
    await user.keyboard("{ArrowUp}");
    expect(active()).toBe("Portuguese (Brazil)");
    expect(screen.getByRole("option", { name: "French" }).getAttribute("aria-disabled")).toBe("true");
  });

  test("closes on Escape and shows the chosen value again, and a second Escape reaches the dialog", async () => {
    const user = userEvent.setup();
    const onOpenChange = vi.fn();
    render(
      <Dialog open onOpenChange={onOpenChange} title="Add a language">
        <Picker initial="de" />
      </Dialog>,
    );
    const field = screen.getByRole("combobox", { name: "Language" });
    await user.clear(field);
    await user.type(field, "jap");
    expect(field.getAttribute("aria-expanded")).toBe("true");
    await user.keyboard("{Escape}");
    expect(field.getAttribute("aria-expanded")).toBe("false");
    expect((field as HTMLInputElement).value).toBe("German");
    expect(onOpenChange).not.toHaveBeenCalled();
    await user.keyboard("{Escape}");
    expect(onOpenChange).toHaveBeenCalledWith(false);
  });

  test("says when nothing matches, in the list and through a status", async () => {
    const user = userEvent.setup();
    document.documentElement.lang = "de";
    render(<Picker />);
    await user.type(screen.getByRole("combobox", { name: "Language" }), "xyz");
    expect(screen.getByRole("listbox").textContent).toBe("Keine Treffer");
    expect(screen.queryAllByRole("option")).toEqual([]);
    expect(screen.getByRole("status").textContent).toBe("Keine Treffer");
  });

  test("offers the typed text as a value of its own when it is acceptable", async () => {
    const user = userEvent.setup();
    render(<Picker typed />);
    const field = screen.getByRole("combobox", { name: "Language" });
    await user.type(field, "en-x-pirate");
    expect(screen.getAllByRole("option").map((option) => option.textContent)).toEqual(["Use “en-x-pirate”"]);
    await user.keyboard("{Enter}");
    expect(screen.getByTestId("value").textContent).toBe("en-x-pirate");
    expect((field as HTMLInputElement).value).toBe("en-x-pirate");
  });

  test("chooses with a click and keeps the focus in the field", async () => {
    const user = userEvent.setup();
    render(<Picker />);
    const field = screen.getByRole("combobox", { name: "Language" });
    await user.click(field);
    await user.click(screen.getByRole("option", { name: "German" }));
    expect(screen.getByTestId("value").textContent).toBe("de");
    expect(document.activeElement).toBe(field);
    await user.click(screen.getByRole("button", { name: "Show the choices" }));
    expect(field.getAttribute("aria-expanded")).toBe("true");
  });

  test("leaves Enter to an input method that is composing a word", async () => {
    render(<Picker />);
    const field = screen.getByRole("combobox", { name: "Language" });
    const user = userEvent.setup();
    await user.type(field, "ja");
    field.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true, isComposing: true }));
    expect(screen.getByTestId("value").textContent).toBe("");
    expect(field.getAttribute("aria-expanded")).toBe("true");
  });

  test("drops what was typed when the field loses the focus", async () => {
    const user = userEvent.setup();
    render(
      <>
        <Picker initial="de" />
        <button type="button">Elsewhere</button>
      </>,
    );
    const field = screen.getByRole("combobox", { name: "Language" });
    await user.clear(field);
    await user.type(field, "fre");
    await user.click(screen.getByRole("button", { name: "Elsewhere" }));
    expect(field.getAttribute("aria-expanded")).toBe("false");
    expect((field as HTMLInputElement).value).toBe("German");
    expect(screen.getByTestId("value").textContent).toBe("de");
  });

  test("tells what is typed for a search, keeps the options it is given, and says why the list is empty", async () => {
    const user = userEvent.setup();
    const typed: string[] = [];
    /**
     * A picker whose choices come from a search that answers from two letters on.
     *
     * @returns the label and the picker
     */
    function Search(): ReactElement {
      const [text, setText] = useState("");
      const found = text.trim().length < 2 ? [] : languages.filter((option) => option.value !== "fr");
      return (
        <>
          <Label htmlFor="who">Person</Label>
          <Combobox id="who" value={null} onValueChange={() => undefined} options={found} filter={() => true}
            emptyText={text.trim().length < 2 ? "Type two letters" : "Nobody found"}
            onQueryChange={(next) => {
              typed.push(next);
              setText(next);
            }} />
        </>
      );
    }
    render(<Search />);
    const field = screen.getByRole("combobox", { name: "Person" });
    await user.type(field, "x");
    expect(screen.getByRole("listbox", { name: "Person" }).textContent).toBe("Type two letters");
    expect(screen.getByRole("status").textContent).toBe("Type two letters");
    await user.type(field, "y");
    expect(screen.getAllByRole("option")).toHaveLength(3);
    await user.keyboard("{Escape}");
    expect(typed).toEqual(["x", "xy", ""]);
  });
});
