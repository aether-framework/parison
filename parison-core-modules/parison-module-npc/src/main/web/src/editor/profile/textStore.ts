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
 * Connects the text store to the module's actions and to React: one store per person and project, kept for the whole session,
 * so a text that was refused stays the person's value when they leave the character and come back.
 *
 * @packageDocumentation
 */

import { actionRef, takeOverEntries, useAction, useDraft, useEditorContext, usePerson } from "@parison/module-sdk";
import type { FieldDraft } from "@parison/module-sdk";
import { useEffect, useSyncExternalStore } from "react";

import { perPerson } from "../../service/keptTexts.ts";

import { TextEdits } from "./model/textEdits.ts";
import type { TextField, TextSlot, WriteInput, WrittenText } from "./model/textEdits.ts";

/** Writes a text of a character or archetype into its owned row of Translation. */
export const CHARACTER_TEXT = actionRef<WriteInput, WrittenText>("core.npc.character_text", 1);

/** Takes the trash mark from the texts of a character back from the trash. */
export const CHARACTER_TEXTS_RESTORE = actionRef<{ readonly character: string }, { readonly texts: number }>("core.npc.character_texts_restore", 1);

/** Finds a person's text store of a project, made with the drafts an earlier page of the person left. */
const textEditsOf = perPerson((person, project) => {
  const storage = person.storage();
  const key = `texts/${project}`;
  // An earlier version kept them here; those of a project not opened yet stay there, under a key that names the person.
  takeOverEntries(storage, `parison.npc.textDrafts:${person.username}:${project}`, (rest) => (rest === "" ? key : null));
  const edits = new TextEdits(
    null,
    storage && { read: () => storage.getItem(key), write: (value) => (value === null ? storage.removeItem(key) : storage.setItem(key, value)) },
  );
  // The store lives as long as the person, so nothing ever stops this.
  person.subscribe(() => {
    if (person.presence() === "here") edits.comeBack();
  });
  return edits;
});

/**
 * Returns the text store of the open project, writing through the module's actions.
 *
 * @returns the store
 */
export function useTextEdits(): TextEdits {
  const project = useEditorContext().project.id;
  const store = textEditsOf(usePerson(), project);
  const write = useAction(CHARACTER_TEXT).run;
  const restore = useAction(CHARACTER_TEXTS_RESTORE).run;
  useEffect(() => {
    store.connect({ write, restoreTexts: (character) => restore({ character }) });
  }, [store, write, restore]);
  return store;
}

/**
 * Follows one field of the store.
 *
 * @param store - the store
 * @param owner - the id of the character or archetype
 * @param slot - the slot
 * @returns the field, new whenever it changes
 */
export function useTextField(store: TextEdits, owner: string, slot: TextSlot): TextField {
  return useSyncExternalStore(
    (listener) => store.subscribe(listener),
    () => store.field(owner, slot),
  );
}

/**
 * Tells the document of a character that its texts hold typing the server does not have yet: the document never reads
 * as saved meanwhile, and the typing is written when the page goes away, before a save and when the editor closes.
 *
 * @param store - the store
 * @param owner - the id of the character or archetype
 */
export function useTextDrafts(store: TextEdits, owner: string): void {
  const name = useTextField(store, owner, "name");
  const description = useTextField(store, owner, "description");
  // A text is written through Translation, so it stays a draft until the server holds it: the flush sends it and the
  // draft goes once the answer came. A reload in between brings it back from the browser's backup.
  const draftOf = (slot: TextSlot, field: TextField): FieldDraft | null =>
    field.draft === null
      ? null
      : {
          flush: () => {
            // Only an edit under way is ended: a refused text waits for the person's retry, a sent one for its answer.
            if (store.field(owner, slot).editing) store.commit(owner, slot);
            return false;
          },
        };
  useDraft(`text:${owner}:name`, draftOf("name", name));
  useDraft(`text:${owner}:description`, draftOf("description", description));
}
