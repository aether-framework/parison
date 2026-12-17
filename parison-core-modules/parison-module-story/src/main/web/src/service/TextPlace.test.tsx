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
 * Tests of a text two people meet in: what one of them types stays on the screen and is never lost when the other
 * removes the slot, the note or the thread around it.
 *
 * @packageDocumentation
 */

import { DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import { useDocument } from "@parison/module-sdk";
import type { DocumentTypeRef, JsonPath } from "@parison/module-sdk";
import { act, cleanup } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import type { PointJson, StoryJson } from "../api.ts";
import { EMPTY_POINT, editNote, removeNote } from "../model/points.ts";
import { EMPTY_STORY, answerSlot, editThread } from "../model/story.ts";
import { POINT_DOCUMENT, STORY_DOCUMENT } from "./documents.ts";
import { TextList } from "./TextList.tsx";
import { TextPlace } from "./TextPlace.tsx";

/** The colleague who removes things. */
const GRETA = { username: "greta", displayName: "Greta" };

/** An element with a text, as every list of these tests has them. */
interface Row {
  /** The id. */
  readonly id: string;
  /** The text. */
  readonly text: string;
}

/** A list of texts in one of the story's documents. */
interface Kind<T> {
  /** The document type. */
  readonly type: DocumentTypeRef<T>;
  /** Three elements with the texts "one", "two" and "three". */
  readonly content: T;
  /** Reads the elements. */
  readonly rows: (content: T) => readonly Row[];
  /** The place of an element's text. */
  readonly path: (id: string) => JsonPath;
  /** Writes a text. */
  readonly write: (content: T, id: string, text: string) => T;
  /** Removes an element. */
  readonly remove: (content: T, id: string) => T;
}

const SLOTS: Kind<StoryJson> = {
  type: STORY_DOCUMENT,
  content: { ...EMPTY_STORY, slots: ["one", "two", "three"].map((text, at) => ({ id: `e${at + 1}`, shapeSlot: `s${at + 1}`, answer: text, state: "answered" })) },
  rows: (story) => story.slots.map((slot) => ({ id: slot.id, text: slot.answer })),
  path: (id) => ["slots", { id }, "answer"],
  write: answerSlot,
  remove: (story, id) => ({ ...story, slots: story.slots.filter((slot) => slot.id !== id) }),
};

const THREADS: Kind<StoryJson> = {
  type: STORY_DOCUMENT,
  content: { ...EMPTY_STORY, threads: ["one", "two", "three"].map((text, at) => ({ id: `e${at + 1}`, name: `Thread ${at + 1}`, color: "", question: text })) },
  rows: (story) => story.threads.map((thread) => ({ id: thread.id, text: thread.question })),
  path: (id) => ["threads", { id }, "question"],
  write: (story, id, question) => editThread(story, id, { question }),
  remove: (story, id) => ({ ...story, threads: story.threads.filter((thread) => thread.id !== id) }),
};

const NOTES: Kind<PointJson> = {
  type: POINT_DOCUMENT,
  content: { ...EMPTY_POINT, notes: ["one", "two", "three"].map((text, at) => ({ id: `e${at + 1}`, text })) },
  rows: (point) => point.notes,
  path: (id) => ["notes", { id }, "text"],
  write: editNote,
  remove: removeNote,
};

/**
 * Opens a list of texts.
 *
 * @param kind - which list
 * @param shown - whether a screen shows the person's own version of the list, or what is saved
 * @returns the rendered list, with what the tests do to it
 */
async function open<T>(kind: Kind<T>, shown: "own" | "saved" = "own") {
  const List = () => {
    const document = useDocument(kind.type);
    const field = (row: Row) => (
      <div key={row.id}>
        <span id={row.id}>{row.id}</span>
        <TextPlace
          document={document}
          path={kind.path(row.id)}
          read={(content) => kind.rows(content).find((entry) => entry.id === row.id)?.text ?? ""}
          write={(content, text) => kind.write(content, row.id, text)}
          labelledBy={row.id}
          changeLabel="Text"
        />
      </div>
    );
    if (shown === "saved") return kind.rows(document.content).map(field);
    return (
      <>
        <h2 id="heading">Texts</h2>
        <TextList document={document} read={kind.rows} labelledBy="heading">
          {field}
        </TextList>
      </>
    );
  };
  const view = await renderView(List, { content: kind.content, documentType: kind.type });
  const pass = (ms: number) => act(() => view.host.clock.advance(ms));
  return {
    ...view,
    pass,
    field: (id = "e2") => view.getByRole("textbox", { name: id }) as HTMLTextAreaElement,
    order: () => view.getAllByRole("textbox").map((field) => (field as HTMLTextAreaElement).value),
    saved: () => kind.rows(view.host.server.get(view.documentId)?.content as T).map((row) => row.text),
    remove: async (id = "e2") => {
      view.host.server.edit(view.documentId, (content) => kind.remove(content as T, id), GRETA);
      await view.document.refresh();
    },
    settle: () => pass(DOCUMENT_TIMING.quietMs * 2),
  };
}

const KEEP = { name: "Keep it with my text" };
const LET_GO = { name: "Leave it deleted" };

/**
 * Declares the tests of one list.
 *
 * @param name - what its elements are called
 * @param kind - the list
 */
function removedWhileTyping<T>(name: string, kind: Kind<T>): void {
  describe(`a ${name} a colleague deletes while somebody types in it`, () => {
    afterEach(cleanup);

    for (const before of ["unsaved", "saved", "untouched"] as const) {
      test(`keeps its ${before} text in place, takes what is typed on, and comes back with it`, async () => {
        const view = await open(kind);
        const field = view.field();
        await view.user.click(field);
        if (before !== "untouched") await view.user.keyboard(" mine");
        if (before === "saved") await view.settle();
        const typed = before === "untouched" ? "two" : "two mine";

        await view.remove();

        expect(view.order()).toEqual(["one", typed, "three"]);
        expect(view.field()).toBe(field);
        expect(document.activeElement).toBe(field);
        const told = view.getByText("Greta deleted this while you were working on it.");
        expect(told.closest("[aria-live=polite]")).toBeTruthy();

        await view.user.keyboard(", during");
        await view.settle();
        expect(view.order()).toEqual(["one", `${typed}, during`, "three"]);
        expect(view.saved()).toEqual(["one", "three"]);

        await view.user.click(view.getByRole("button", KEEP));
        expect(document.activeElement).toBe(view.field());
        expect(view.queryByRole("button", KEEP)).toBeNull();
        await view.user.keyboard(", after");
        await view.settle();
        expect([...view.saved()].sort()).toEqual(["one", "three", `${typed}, during, after`].sort());
        expect(view.document.handle.conflicts).toEqual([]);
        expect(view.document.handle.dirty).toBe(false);
      });
    }

    test("goes when the person lets it go, and the keyboard stays in the list", async () => {
      const view = await open(kind);
      await view.user.type(view.field(), " mine");
      await view.remove();

      view.getByRole("button", LET_GO).focus();
      await view.user.keyboard("{Enter}");
      await view.settle();

      expect(view.order()).toEqual(["one", "three"]);
      expect(view.saved()).toEqual(["one", "three"]);
      expect(document.activeElement).toBe(view.getByRole("list", { name: "Texts" }));
      expect(view.document.handle.dirty).toBe(false);
    });

    test("goes without a question when nobody is in it", async () => {
      const view = await open(kind);
      await view.user.type(view.field("e1"), " mine");
      await view.settle();

      await view.remove();

      expect(view.order()).toEqual(["one mine", "three"]);
      expect(view.document.handle.conflicts).toEqual([]);
    });

    test("goes without a question when the person deletes it", async () => {
      const view = await open(kind);
      await view.user.click(view.field());

      await act(() => view.document.handle.change((content) => kind.remove(content, "e2"), { label: "Delete" }));
      await view.settle();

      expect(view.order()).toEqual(["one", "three"]);
      expect(view.document.handle.conflicts).toEqual([]);
    });

    test("is shown again when the person deleted it and a colleague wrote in it, and takes what is typed", async () => {
      const view = await open(kind, "saved");
      await act(() => view.document.handle.change((content) => kind.remove(content, "e2"), { label: "Delete" }));
      view.host.server.edit(view.documentId, (content) => kind.write(content as T, "e2", "hers"), GRETA);
      await view.settle();

      expect(view.getByText("You deleted this, and Greta changed it meanwhile. It is saved as:")).toBeTruthy();
      await view.user.type(view.field(), " and mine");
      await view.user.click(view.getByRole("button", { name: "Keep mine" }));
      await view.settle();
      expect(view.saved()).toContain("hers and mine");
      expect(view.document.handle.conflicts).toEqual([]);
    });
  });
}

removedWhileTyping("slot", SLOTS);
removedWhileTyping("note", NOTES);
removedWhileTyping("thread", THREADS);
