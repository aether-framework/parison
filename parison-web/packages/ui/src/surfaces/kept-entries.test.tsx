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
 * Tests of `KeptEntries`: the question about an entry someone else deleted is said once, in the person's language,
 * and never costs them the keyboard.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, expect, test } from "vitest";

import { defineMessages, documentType, useDocument, useDraft } from "@parison/module-sdk";
import { renderView } from "@parison/module-sdk/testing";
import type { RenderViewResult } from "@parison/module-sdk/testing";

import { KeptEntries } from "./kept-entries.tsx";

/** A document with one list. */
interface Plan {
  /** The list. */
  readonly items: readonly { readonly id: string; readonly text: string }[];
}

const PLAN = documentType<Plan>("acme.plans", "plan", { parse: (content) => content as Plan });
const module = { id: "acme.plans", messages: defineMessages({ en: { title: "Plan" } }), views: [] };
const JONA = { id: "u-jona", username: "jona", displayName: "Jona", role: "USER" } as const;

/**
 * The list.
 *
 * @returns the view
 */
function PlanView(): ReactElement {
  const plan = useDocument(PLAN);
  return (
    <KeptEntries document={plan} path={["items"]} read={(content) => content.items}>
      {(item, change) => (
        <input
          aria-label={item.id}
          value={item.text}
          onChange={(event) => change((content) => ({ items: content.items.map((each) => (each.id === item.id ? { ...each, text: event.target.value } : each)) }))}
        />
      )}
    </KeptEntries>
  );
}

/**
 * Opens the list, puts the keyboard into an entry and lets Jona delete it.
 *
 * @param language - the person's language
 * @returns the view
 */
async function deletedWhileTyping(language: string): Promise<RenderViewResult<Plan>> {
  const view = await renderView<Plan>(PlanView, { documentType: PLAN, content: { items: [{ id: "a", text: "A" }, { id: "b", text: "B" }] }, module, language });
  act(() => view.getByLabelText("a").focus());
  view.host.server.edit(view.documentId, () => ({ items: [{ id: "b", text: "B" }] }), JONA);
  await view.document.refresh();
  return view;
}

afterEach(cleanup);

test.each([
  ["en", "Jona"],
  ["de", "Jona"],
  ["ja", "Jona"],
])("in %s the notice names who deleted the entry, in a place that was there to be listened to", async (language, name) => {
  const view = await deletedWhileTyping(language);
  const places = view.container.querySelectorAll("[aria-live=polite]");
  expect([...places].map((place) => place.textContent?.includes(name))).toEqual([true, false]);
  expect(document.activeElement).toBe(view.getByLabelText("a"));
});

test("keeping the entry puts the keyboard back into its field, letting it go onto the list", async () => {
  const view = await deletedWhileTyping("en");
  const field = view.getByLabelText("a");
  const [letGo, keep] = view.getAllByRole("button");
  act(() => keep?.focus());
  fireEvent.click(keep as HTMLElement);
  expect(document.activeElement).toBe(field);
  expect(view.content()).toEqual({ items: [{ id: "a", text: "A" }, { id: "b", text: "B" }] });
  expect(letGo?.isConnected).toBe(false);

  await act(async () => void (await view.document.handle.flush()));
  view.host.server.edit(view.documentId, () => ({ items: [{ id: "b", text: "B" }] }), JONA);
  await view.document.refresh();
  const again = view.getAllByRole("button")[0] as HTMLElement;
  act(() => again.focus());
  fireEvent.click(again);
  expect(view.queryByLabelText("a")).toBeNull();
  expect(document.activeElement).not.toBe(document.body);
  expect(view.container.contains(document.activeElement)).toBe(true);
});

test.each([
  ["en", "Take Jona’s", "Keep mine"],
  ["de", "Das von Jona nehmen", "Meins behalten"],
  ["ja", "Jonaさんの版にする", "自分の版にする"],
])("in %s an entry Jona brought back in another version asks which of the two stays, and the keyboard stays in its field", async (language, take, keep) => {
  for (const [choice, text] of [[take, "Jona’s"], [keep, "mine"]] as const) {
    const view = await deletedWhileTyping(language);
    const field = view.getByLabelText("a") as HTMLInputElement;
    fireEvent.change(field, { target: { value: "mine" } });
    view.host.server.edit(view.documentId, () => ({ items: [{ id: "a", text: "Jona’s" }, { id: "b", text: "B" }] }), JONA);
    await view.document.refresh();
    expect(field.value).toBe("mine");
    const button = view.getByRole("button", { name: choice });
    act(() => button.focus());
    fireEvent.click(button);
    expect((view.getByLabelText("a") as HTMLInputElement).value).toBe(text);
    expect(document.activeElement).toBe(field);
    expect(view.queryAllByRole("button")).toHaveLength(0);
    cleanup();
  }
});

/**
 * A field that keeps its typing as a draft until it is left.
 *
 * @param props - the entry and where its text goes
 * @returns the field
 */
function Typed(props: { readonly id: string; readonly text: string; readonly onStore: (text: string) => void }): ReactElement {
  const [draft, setDraft] = useState<string | null>(null);
  const commit = (): void => {
    if (draft !== null && draft !== props.text) props.onStore(draft);
    setDraft(null);
  };
  useDraft(`text:${props.id}`, draft === null ? null : { flush: commit });
  return <input aria-label={props.id} value={draft ?? props.text} onChange={(event) => setDraft(event.target.value)} onBlur={commit} />;
}

/**
 * The list with fields that keep a draft.
 *
 * @returns the view
 */
function TypedView(): ReactElement {
  const plan = useDocument(PLAN);
  return (
    <KeptEntries document={plan} path={["items"]} read={(content) => content.items}>
      {(item, change) => <Typed id={item.id} text={item.text} onStore={(text) => change((content) => ({ items: content.items.map((each) => (each.id === item.id ? { ...each, text } : each)) }))} />}
    </KeptEntries>
  );
}

test("taking the other version drops the typing a field still held, and the keyboard goes into the field that replaces it", async () => {
  const view = await renderView<Plan>(TypedView, { documentType: PLAN, content: { items: [{ id: "a", text: "A" }, { id: "b", text: "B" }] }, module });
  const field = view.getByLabelText("a") as HTMLInputElement;
  act(() => field.focus());
  fireEvent.change(field, { target: { value: "mine" } });
  act(() => field.blur());
  act(() => field.focus());
  fireEvent.change(field, { target: { value: "mine more" } });
  view.host.server.edit(view.documentId, () => ({ items: [{ id: "b", text: "B" }] }), JONA);
  await view.document.refresh();
  view.host.server.edit(view.documentId, () => ({ items: [{ id: "a", text: "Jona’s" }, { id: "b", text: "B" }] }), JONA);
  await view.document.refresh();
  expect((view.getByLabelText("a") as HTMLInputElement).value).toBe("mine more");
  await act(async () => void fireEvent.click(view.getByRole("button", { name: "Take Jona’s" })));
  const next = view.getByLabelText("a") as HTMLInputElement;
  expect(next.value).toBe("Jona’s");
  expect(document.activeElement).toBe(next);
  act(() => next.blur());
  await act(async () => void (await view.document.handle.flush()));
  expect(view.content()).toEqual({ items: [{ id: "a", text: "Jona’s" }, { id: "b", text: "B" }] });
});
