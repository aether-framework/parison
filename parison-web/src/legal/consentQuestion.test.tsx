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
 * Tests that the agreement step takes every press, key and the focus, whatever was open, and leaves it all as it was.
 */

import { act, cleanup, fireEvent, render } from "@testing-library/react";
import { useEffect, useRef, useState, type ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { Combobox, ConfirmDialog, ContextMenu, Dialog, DropdownMenu, Popover, primitives, Select, Tooltip } from "@parison/ui";

import type { PendingAgreement } from "@/api/legal";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { ConsentStep, type AskInStep } from "@/legal/ConsentStep";
import { legalAgreementRequired, legalGateState, resetLegalGate } from "@/legal/gate";
import { random, type Random } from "../../test/chaos.test-support";
import { installBrowser, isInert, press, type } from "../../test/browser.test-support";

const api = vi.hoisted(() => ({
  getPendingAgreements: vi.fn(),
  acceptAgreements: vi.fn(),
}));

vi.mock("@/api/legal", async (original) => ({
  ...(await original<object>()),
  getPendingAgreements: api.getPendingAgreements,
  acceptAgreements: api.acceptAgreements,
}));

/** The bound of every wait in these tests. */
const BOUND = { timeout: patience(2000) };

/** The seeds of the model. */
const SEEDS = seedRange(1, 200, 15);

/** The steps of one seed. */
const STEPS = 25;

/** One pending document. */
const DOCUMENT: PendingAgreement = {
  slug: "privacy",
  kind: "PRIVACY",
  label: "2026-12",
  title: "Privacy policy",
  language: "en",
  summary: "What we keep and why.",
  changeNote: null,
  body: "We keep your name.",
  sha256: "a".repeat(64),
  effectiveAt: null,
  first: true,
};

/** What an overlay of the test is told by its component: that it was answered, closed or chosen from. */
type Told = (what: string) => void;

/** One kind of overlay. */
interface Kind {
  /** Renders it, open or ready to open. */
  readonly view: (told: Told) => ReactElement;
  /** Opens it where the component opens on a gesture only. */
  readonly open?: () => void;
  /** Whether it holds a text. */
  readonly text: boolean;
  /** Finds the control in it a stray press would do harm on. */
  readonly control: () => HTMLElement | null;
}

/**
 * The text field with which an overlay proves that nothing typed is lost.
 *
 * @returns the field
 */
function Typed(): ReactElement {
  return <input data-testid="typed" defaultValue="" />;
}

/**
 * Finds an element by its test id.
 *
 * @param id - the test id
 * @returns the element, or `null`
 */
const byId = (id: string): HTMLElement | null => document.querySelector<HTMLElement>(`[data-testid="${id}"]`);

/**
 * The control every overlay of the test has.
 *
 * @returns the control, or `null` while no overlay is open
 */
const harm = (): HTMLElement | null => byId("harm");

/**
 * A button that answers the overlay.
 *
 * @param props - who is told
 * @returns the button
 */
function Harm({ told }: { readonly told: Told }): ReactElement {
  return <button type="button" data-testid="harm" onClick={() => told("pressed")}>Discard</button>;
}

/**
 * A dialog as a module might write it by hand: it listens to the window and the document itself.
 *
 * @param props - who is told
 * @returns the dialog
 */
function HandMade({ told }: { readonly told: Told }): ReactElement {
  const pane = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const outside = (event: Event): void => {
      if (pane.current?.contains(event.target as Node) !== true) told(`outside ${event.type}`);
    };
    const key = (event: KeyboardEvent): void => {
      if (event.key === "Escape") told("escape");
    };
    const blur = (event: Event): void => {
      if (event.target === window) told("window blur");
    };
    for (const name of ["pointerdown", "mousedown", "focusin", "touchstart"]) document.addEventListener(name, outside, true);
    for (const name of ["click", "focusin", "wheel"]) document.addEventListener(name, outside);
    window.addEventListener("keydown", key);
    document.addEventListener("keydown", key, true);
    window.addEventListener("blur", blur);
    return () => {
      for (const name of ["pointerdown", "mousedown", "focusin", "touchstart"]) document.removeEventListener(name, outside, true);
      for (const name of ["click", "focusin", "wheel"]) document.removeEventListener(name, outside);
      window.removeEventListener("keydown", key);
      document.removeEventListener("keydown", key, true);
      window.removeEventListener("blur", blur);
    };
  }, [told]);
  return (
    <div ref={pane} role="dialog" aria-label="Hand made" style={{ pointerEvents: "auto", zIndex: 99_999 }} className="fixed inset-0">
      <Typed />
      <Harm told={told} />
    </div>
  );
}

/** Every kind of overlay the kit has, the bare primitives modules use, and one written by hand. */
const KINDS: Readonly<Record<string, Kind>> = {
  dialog: {
    view: (told) => <Dialog open onOpenChange={(open) => told(`open ${open}`)} title="Not saved" footer={<Harm told={told} />}><Typed /></Dialog>,
    text: true,
    control: harm,
  },
  "question": {
    view: (told) => <ConfirmDialog request={QUESTION} onResolve={(yes) => told(`answered ${yes}`)} />,
    text: false,
    control: () => [...document.querySelectorAll<HTMLElement>("[role=alertdialog] button")].find((one) => one.textContent === "Delete it") ?? null,
  },
  sheet: {
    view: (told) => (
      <primitives.Dialog.Root open onOpenChange={(open) => told(`open ${open}`)}>
        <primitives.Dialog.Portal>
          <primitives.Dialog.Overlay />
          <primitives.Dialog.Content aria-describedby={undefined}>
            <primitives.Dialog.Title>Menu</primitives.Dialog.Title>
            <Typed />
            <Harm told={told} />
          </primitives.Dialog.Content>
        </primitives.Dialog.Portal>
      </primitives.Dialog.Root>
    ),
    text: true,
    control: harm,
  },
  menu: {
    view: (told) => (
      <DropdownMenu.Root open onOpenChange={(open) => told(`open ${open}`)}>
        <DropdownMenu.Trigger>More</DropdownMenu.Trigger>
        <DropdownMenu.Content><DropdownMenu.Item data-testid="harm" onSelect={() => told("chosen")}>Delete</DropdownMenu.Item></DropdownMenu.Content>
      </DropdownMenu.Root>
    ),
    text: false,
    control: harm,
  },
  "context menu": {
    view: (told) => (
      <ContextMenu.Root onOpenChange={(open) => (open ? undefined : told("closed"))}>
        <ContextMenu.Trigger data-testid="place">Row</ContextMenu.Trigger>
        <ContextMenu.Content><ContextMenu.Item data-testid="harm" onSelect={() => told("chosen")}>Delete</ContextMenu.Item></ContextMenu.Content>
      </ContextMenu.Root>
    ),
    open: () => fireEvent.contextMenu(byId("place") as HTMLElement),
    text: false,
    control: harm,
  },
  popover: {
    view: (told) => (
      <Popover.Root open onOpenChange={(open) => told(`open ${open}`)}>
        <Popover.Trigger>Filter</Popover.Trigger>
        <Popover.Content aria-label="Filter"><Typed /><Harm told={told} /></Popover.Content>
      </Popover.Root>
    ),
    text: true,
    control: harm,
  },
  select: {
    view: (told) => <Select aria-label="Role" value="a" onValueChange={(value) => told(`chosen ${value}`)} options={[{ value: "a", label: "Reader" }, { value: "b", label: "Writer" }]} />,
    open: () => fireEvent.keyDown(document.querySelector("[role=combobox]") as HTMLElement, { key: "ArrowDown" }),
    text: false,
    control: () => document.querySelectorAll<HTMLElement>("[role=option]")[1] ?? null,
  },
  combobox: {
    view: (told) => <Combobox aria-label="Person" value={null} onValueChange={(value) => told(`chosen ${value}`)} options={[{ value: "a", label: "Mina Aiko" }, { value: "b", label: "Minato" }]} />,
    open: () => {
      const field = document.querySelector("input[role=combobox]") as HTMLInputElement;
      field.focus();
      fireEvent.change(field, { target: { value: "Min" } });
    },
    text: false,
    control: () => document.querySelector<HTMLElement>("[role=option]"),
  },
  tooltip: {
    view: (told) => <Tooltip open content={<span data-testid="harm">Hint</span>} onOpenChange={(open) => (open ? undefined : told("closed"))}><button type="button">Hinted</button></Tooltip>,
    text: false,
    control: harm,
  },
  "hand-made dialog": { view: (told) => <HandMade told={told} />, text: true, control: harm },
};

/** The question that was open before the step. */
const QUESTION = { title: "Delete the document?", confirmLabel: "Delete it", cancelLabel: "Keep it", destructive: true };

/** What the test's page was told, by kind. */
let told: string[] = [];

/**
 * Asks the page to show other kinds of overlay.
 *
 * @returns nothing
 */
let show: (kinds: readonly string[]) => void = () => undefined;

/** How signing out went in the step, per press. */
let answers: boolean[] = [];

/**
 * Signs out as the shell does when unsaved texts would be lost: after a pause, it asks in the step.
 *
 * @param ask - asks in the step
 */
async function signOut(ask: AskInStep): Promise<void> {
  await Promise.resolve();
  answers.push(await ask({ title: "Sign out?", confirmLabel: "Discard and sign out", cancelLabel: "Stay signed in", destructive: true }));
}

/**
 * The page: a field of the app, the overlays, and the step.
 *
 * @returns the page
 */
function Page(): ReactElement {
  const [kinds, setKinds] = useState<readonly string[]>([]);
  useEffect(() => {
    show = setKinds;
  }, []);
  return (
    <>
      <input aria-label="app" />
      {kinds.map((kind) => <Shown key={kind} name={kind} />)}
      <ConsentStep onSignOut={signOut} />
    </>
  );
}

/** Reports what each overlay was told under its own name; stable, so listeners are not registered anew. */
const REPORT: Readonly<Record<string, Told>> = Object.fromEntries(Object.keys(KINDS).map((name) => [name, (what: string) => told.push(`${name}: ${what}`)]));

/**
 * One overlay of the page.
 *
 * @param props - the kind
 * @returns the overlay
 */
function Shown({ name }: { readonly name: string }): ReactElement {
  return (KINDS[name] as Kind).view(REPORT[name] as Told);
}

/**
 * The step, or `null`.
 *
 * @returns the step's dialog
 */
const stepOf = (): HTMLElement | null => document.querySelector("[aria-labelledby='legal-consent-title']");

/**
 * The button of the step with a label.
 *
 * @param label - the label
 * @returns the button
 */
function stepButton(label: string): HTMLElement {
  const found = [...(stepOf()?.querySelectorAll("button") ?? [])].find((one) => one.textContent === label);
  if (found === undefined) throw new Error(`the step has no button "${label}"`);
  return found;
}

/** Lets timers and promises of the components run, as the pause between two gestures of a person does. */
async function pause(): Promise<void> {
  await act(async () => new Promise((resolve) => setTimeout(resolve, 5)));
}

/**
 * Opens an overlay and types into it.
 *
 * @param names - the kinds that show
 * @param opened - the one of them to open and type into
 */
async function openOverlay(names: readonly string[], opened: string): Promise<void> {
  act(() => show(names));
  await pause();
  const kind = KINDS[opened] as Kind;
  if (kind.open !== undefined) act(() => kind.open?.());
  const field = byId("typed") as HTMLInputElement | null;
  if (kind.text && field !== null) {
    act(() => field.focus());
    fireEvent.change(field, { target: { value: "half a sentence" } });
  }
  await pause();
}

/** Publishes new terms: the next call is refused and the step appears. */
async function appear(): Promise<void> {
  act(() => legalAgreementRequired());
  await vi.waitFor(() => expect(legalGateState().status).toBe("asking"), BOUND);
  await pause();
  expect(stepOf()).not.toBeNull();
}

/** Agrees, with a press on the button. */
async function agree(): Promise<void> {
  press(stepButton("I agree"));
  await vi.waitFor(() => expect(stepOf()).toBeNull(), BOUND);
  await pause();
}

let uninstall: () => void = () => undefined;

beforeEach(() => {
  uninstall = installBrowser();
  clearResources();
  resetLegalGate();
  told = [];
  answers = [];
  api.getPendingAgreements.mockReset().mockResolvedValue([DOCUMENT]);
  api.acceptAgreements.mockReset().mockResolvedValue([]);
});

afterEach(() => {
  cleanup();
  act(() => resetLegalGate());
  uninstall();
});

describe("the agreement step over something open", () => {
  it.each(Object.keys(KINDS))("takes every press, key and the focus from an open %s and leaves it unanswered", async (name) => {
    render(<Page />);
    await openOverlay([name], name);
    const kind = KINDS[name] as Kind;
    const control = kind.control();
    expect(control, "the overlay is open").not.toBeNull();
    const before = document.activeElement;
    told = [];
    await appear();
    const step = stepOf() as HTMLElement;
    const open = (when: string): void => {
      expect(told, when).toEqual([]);
      expect(kind.control(), `${when}: still the same overlay`).toBe(control);
      if (kind.text) expect((byId("typed") as HTMLInputElement).value, when).toBe("half a sentence");
      expect(step.contains(document.activeElement), `${when}: the focus is in the step, not on ${document.activeElement?.outerHTML.slice(0, 120)}`).toBe(true);
    };
    open("the step appeared");
    for (const place of [step.firstElementChild, step.querySelector("h1"), step.querySelector("article"), step.querySelector("footer")]) {
      press(place as Element, control);
      await pause();
      open(`pressed ${place?.tagName}`);
    }
    press(control as HTMLElement, control);
    open("aimed at the overlay");
    act(() => control?.focus());
    open("focused by a script");
    for (const key of ["Tab", "Tab", "Tab", "Escape", "Escape", "ArrowDown", "x"]) {
      type(key);
      await pause();
      open(`pressed ${key}`);
    }
    type("Tab", { shift: true });
    act(() => {
      step.dispatchEvent(new WheelEvent("wheel", { bubbles: true, cancelable: true }));
      window.dispatchEvent(new FocusEvent("blur"));
    });
    await pause();
    open("scrolled, and the window lost the focus");
    await agree();
    expect(told).toEqual([]);
    expect(kind.control()).toBe(control);
    if (kind.text) expect((byId("typed") as HTMLInputElement).value).toBe("half a sentence");
    expect(document.activeElement, "the focus is back where it was").toBe(before);
  });

  it("scrolls its text while a modal dialog beneath locks the page's scrolling", async () => {
    render(<Page />);
    await openOverlay(["dialog"], "dialog");
    await appear();
    const wheel = new WheelEvent("wheel", { bubbles: true, cancelable: true, deltaY: 40 });
    (stepOf()?.querySelector("article") as Element).dispatchEvent(wheel);
    expect(wheel.defaultPrevented).toBe(false);
  });

  it("asks before signing out above itself, and has the focus again when the person stays", async () => {
    render(<Page />);
    await openOverlay(["question"], "question");
    await appear();
    press(stepButton("Sign out"));
    await pause();
    const stay = stepButton("Stay signed in");
    expect(isInert(stepButton("I agree")), "the step waits for the answer").toBe(true);
    expect(stepOf()?.querySelector("[role=alertdialog]")?.contains(document.activeElement)).toBe(true);
    press(stay);
    await pause();
    expect(answers).toEqual([false]);
    expect(document.activeElement).toBe(stepButton("Sign out"));
    press(stepButton("Sign out"));
    await pause();
    type("Escape");
    await pause();
    expect(answers).toEqual([false, false]);
    expect(document.activeElement).toBe(stepButton("Sign out"));
    expect(told).toEqual([]);
  });

  it("says in the step that signing out did not work, and forgets it with the step", async () => {
    render(<ConsentStep onSignOut={() => Promise.reject(new Error("unreachable"))} />);
    await appear();
    press(stepButton("Sign out"));
    await pause();
    expect(stepOf()?.querySelector("footer [role=alert]")?.textContent).toMatch(/Signing out did not work/);
    await agree();
    await appear();
    expect(stepOf()?.querySelector("footer [role=alert]")).toBeNull();
  });

  it("stays while the texts are loaded again after a failure", async () => {
    let answer: (value: PendingAgreement[]) => void = () => undefined;
    api.getPendingAgreements.mockReset().mockRejectedValueOnce(new Error("offline")).mockReturnValueOnce(new Promise((resolve) => { answer = resolve; }));
    render(<ConsentStep onSignOut={() => undefined} />);
    act(() => legalAgreementRequired());
    await vi.waitFor(() => expect(stepOf()).not.toBeNull(), BOUND);
    press(stepOf()?.querySelector("[role=alert] button, article button, button") as HTMLElement);
    await pause();
    expect(stepOf(), "nothing beneath shows meanwhile").not.toBeNull();
    expect(stepOf()?.contains(document.activeElement)).toBe(true);
    await act(async () => answer([DOCUMENT]));
    expect(stepButton("I agree")).toBeTruthy();
  });

  it("does not pass a key that is still held down on to what lies beneath", async () => {
    render(<Page />);
    await openOverlay(["hand-made dialog"], "hand-made dialog");
    act(() => harm()?.focus());
    await appear();
    const button = stepButton("I agree");
    act(() => button.focus());
    act(() => {
      button.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", code: "Enter", bubbles: true, cancelable: true }));
      button.click();
    });
    await vi.waitFor(() => expect(stepOf()).toBeNull(), BOUND);
    expect(document.activeElement).toBe(harm());
    type("Enter", { repeat: true });
    expect(told).toEqual([]);
    type("Enter");
    expect(told, "a press of its own counts").toEqual(["hand-made dialog: pressed"]);
  });

  it("lets a drag that began before it end", async () => {
    const heard: string[] = [];
    const listen = (event: Event): void => void heard.push(event.type);
    for (const name of ["pointermove", "pointerup"]) document.addEventListener(name, listen);
    try {
      render(<Page />);
      act(() => void document.body.dispatchEvent(new PointerEvent("pointerdown", { bubbles: true, pointerId: 7 })));
      await appear();
      const step = stepOf() as HTMLElement;
      act(() => {
        step.dispatchEvent(new PointerEvent("pointermove", { bubbles: true, pointerId: 7 }));
        step.dispatchEvent(new PointerEvent("pointerup", { bubbles: true, pointerId: 7 }));
        step.dispatchEvent(new PointerEvent("pointermove", { bubbles: true, pointerId: 7 }));
      });
      expect(heard).toEqual(["pointermove", "pointerup"]);
    } finally {
      for (const name of ["pointermove", "pointerup"]) document.removeEventListener(name, listen);
    }
  });
});

/** The kinds that may open by themselves beneath the step, such as after a request was answered. */
const LATE = ["dialog", "question", "sheet", "popover", "menu", "hand-made dialog"] as const;

/**
 * Plays one seed: overlays open, the step comes and goes, and a person presses and types anywhere meanwhile.
 *
 * @param seed - the seed
 */
async function play(seed: number): Promise<void> {
  const chance: Random = random(seed);
  render(<Page />);
  let open: string[] = [];
  const log: string[] = [];
  for (let at = 0; at < STEPS; at += 1) {
    const shown = stepOf() !== null;
    const control = open.length === 0 ? null : (KINDS[open.at(-1) as string] as Kind).control();
    const step = stepOf();
    const action = shown
      ? chance.pick(["press", "press", "beneath", "tab", "back", "escape", "blur", "late", "sign out", "agree"] as const)
      : chance.pick(["open", "open", "appear"] as const);
    let did: string = action;
    if (action === "open") {
      const name = chance.pick(Object.keys(KINDS));
      did = `open ${name}`;
      open = [name];
      act(() => show([]));
      await pause();
      await openOverlay(open, name);
      told = [];
    } else if (action === "appear") {
      await appear();
    } else if (action === "late") {
      const name = chance.pick(LATE);
      did = `late ${name}`;
      // One text field at a time, so the test knows which one it looks at.
      const second = (KINDS[name] as Kind).text || (KINDS[name] as Kind).control === harm;
      const first = open.some((one) => (KINDS[one] as Kind).control === harm);
      if (!open.includes(name) && !(second && first)) {
        open = [...open, name];
        act(() => show(open));
        const field = byId("typed") as HTMLInputElement | null;
        if ((KINDS[name] as Kind).text && field !== null) field.value = "half a sentence";
      }
    } else if (action === "press") {
      const places = [...(step?.querySelectorAll("h1, article, p, footer, header") ?? []), step?.firstElementChild];
      press(chance.pick(places) as Element, control);
    } else if (action === "beneath") {
      if (control !== null) press(control, control);
    } else if (action === "tab" || action === "back") {
      type("Tab", { shift: action === "back" });
    } else if (action === "escape") {
      type("Escape");
    } else if (action === "blur") {
      act(() => void window.dispatchEvent(new FocusEvent("blur")));
    } else if (action === "sign out") {
      press(stepButton("Sign out"));
      await pause();
      if (chance.below(2) === 0) press(stepButton("Stay signed in"));
      else type("Escape");
    } else {
      await agree();
    }
    log.push(did);
    await pause();
    const where = `seed ${seed}: ${log.join(", ")}`;
    expect(told, where).toEqual([]);
    for (const name of open) expect((KINDS[name] as Kind).control(), `${where}: the ${name} is there`).not.toBeNull();
    if (open.some((name) => (KINDS[name] as Kind).text)) expect((byId("typed") as HTMLInputElement).value, where).toBe("half a sentence");
    const now = stepOf();
    if (now !== null) expect(now.contains(document.activeElement), `${where}: the focus is in the step`).toBe(true);
  }
  expect(answers.every((answer) => !answer), `seed ${seed}: nobody was signed out`).toBe(true);
}

describe("anything open, pressed and typed while the step comes and goes", () => {
  it(`is never answered, closed or emptied by it, ${seedsTitle(SEEDS, 200)}`, async () => {
    for (const seed of SEEDS) {
      await play(seed);
      cleanup();
      act(() => resetLegalGate());
      told = [];
    }
  }, SEEDS.length * 2_000);
});
