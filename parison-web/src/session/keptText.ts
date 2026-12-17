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
 * What a person typed and has not saved, kept in the browser's session storage so that a reload, an expired session
 * or a broken page gives it back.
 *
 * @remarks
 * An entry belongs to the person who typed it and is never given to another one. It lives until it is saved or the
 * person discards it, and at most as long as the browser tab. Where the browser keeps nothing, entries live in memory
 * for as long as the page does. Signing out asks about them and then removes them all, in every tab of the browser; a
 * session that ran out does not. A tab that is asleep or closed while the person signs out removes them once it is
 * back, before anyone works in it; so that the person is asked about those too, every tab notes the names of its
 * unsaved texts, never a text itself, where all tabs read them.
 *
 * @packageDocumentation
 */

/** The prefix of every entry. */
const PREFIX = "parison.kept.";

/**
 * The beginning of the names of entries that hold nothing unsaved, such as which changes of others the person has not
 * seen: signing out does not ask about them.
 */
const REMINDER = "reminder/";

/** The prefix of the entries, shared by all tabs, that name each person's last sign-out; a sign-out gives a new name. */
const SIGN_OUT = "parison.signOut.";

/** The prefix of the entries in which a tab notes the last sign-out it removed a person's texts for. */
const FOLLOWED = "parison.signOutFollowed.";

/** The prefix of the entries, shared by all tabs, in which each page notes the names of the unsaved texts it holds. */
const UNSAVED = "parison.unsaved.";

/** The entry in which a tab notes under which key its page shares the names, so that the next page takes it over. */
const SHARED_AS = "parison.unsavedAs";

/** The name of the channel over which the tabs tell each other which unsaved texts they hold. */
const CHANNEL = "parison.keptText";

/** How long a sign-out waits for the other tabs to name their texts, in milliseconds. */
const ANSWER_TIME = 200;

/** The names of unsaved texts, by the person's part of their keys. */
type Names = Record<string, string[]>;

/** A message between the tabs; it carries names only, never a text. */
type TabMessage = { kind: "ask"; id: string; of: string } | { kind: "answer"; id: string; names: string[] };

/** The sign-outs this page removed a person's texts for, by the person's part of the keys. */
const followed = new Map<string, string>();

/** The key under which this page shares the names of its unsaved texts, or `null` before it has any. */
let sharedAs: string | null = null;

/** What this page last shared under that key, or `null` for nothing. */
let sharedNames: string | null = null;

/** Whether the person signed out, after which nothing is kept until somebody is named again. */
let signedOut = false;

/** Entries the browser's storage did not take, by their full key; they are newer than a stored one. */
const memory = new Map<string, string>();

/** The person whose entries are read and written. */
let owner = "";

/**
 * Names the person who is signed in, whose entries are read and written from now on. The entries of others stay
 * theirs; those of anyone who signed out in another tab meanwhile are removed.
 *
 * @param username - the person
 */
export function keepTextFor(username: string): void {
  owner = username;
  signedOut = false;
  followSignOuts();
  const part = encodeURIComponent(username);
  const last = lastSignOut(part);
  if (last !== null) {
    followed.set(part, last);
  }
  shareNames();
}

/**
 * Tells whether the texts of a person are the ones read and written now.
 *
 * @param username - the person
 * @returns `false` once somebody else is signed in
 */
export function keepsTextFor(username: string): boolean {
  return owner === username;
}

/**
 * Notes for the other tabs which unsaved texts this one holds, by name, if that changed. A page takes over from the
 * one that was in its tab before; a tab that was copied with its texts notes them again under its own key.
 */
function shareNames(): void {
  const names: Names = {};
  for (const key of allKeys().sort()) {
    const slash = key.indexOf("/");
    const name = key.slice(slash + 1);
    if (isText(name)) {
      (names[key.slice(PREFIX.length, slash)] ??= []).push(name);
    }
  }
  const next = Object.keys(names).length === 0 ? null : JSON.stringify(names);
  try {
    const before = window.sessionStorage.getItem(SHARED_AS);
    if (before !== null && before !== sharedAs) {
      window.localStorage.removeItem(before);
      window.sessionStorage.removeItem(SHARED_AS);
    }
    if (next === sharedNames) {
      return;
    }
    if (next === null) {
      window.localStorage.removeItem(sharedAs ?? "");
    } else {
      sharedAs ??= UNSAVED + token();
      window.localStorage.setItem(sharedAs, next);
      // Shared from here on, even if the tab's own storage is full and the next line fails.
      sharedNames = next;
      window.sessionStorage.setItem(SHARED_AS, sharedAs);
    }
    sharedNames = next;
  } catch {
    // Without shared storage only the tabs that are awake name their texts.
  }
}

/**
 * Reads what every tab of the browser noted, those asleep or closed among them.
 *
 * @returns the names each page noted, by the key it shares them under
 */
function notedNames(): Map<string, Names> {
  const noted = new Map<string, Names>();
  try {
    for (let index = 0; index < window.localStorage.length; index += 1) {
      const key = window.localStorage.key(index);
      const value = key?.startsWith(UNSAVED) ? window.localStorage.getItem(key) : null;
      if (key !== null && value !== null) {
        noted.set(key, JSON.parse(value) as Names);
      }
    }
  } catch {
    // Only what could be read.
  }
  return noted;
}

/**
 * Reads the name of a person's last sign-out in this browser.
 *
 * @param part - the person's part of the keys
 * @returns the name, or `null` when the browser knows of none
 */
function lastSignOut(part: string): string | null {
  try {
    return window.localStorage.getItem(SIGN_OUT + part);
  } catch {
    return null;
  }
}

/**
 * Names a person's last sign-out in this browser, whichever tab it happened in.
 *
 * @param username - the person
 * @returns a name no other sign-out has, or `null` when the browser knows of none
 */
export function lastSignOutOf(username: string): string | null {
  return lastSignOut(encodeURIComponent(username));
}

/**
 * Lists the keys of every entry of this tab, whoever it belongs to.
 *
 * @returns the keys
 */
function allKeys(): string[] {
  const keys = new Set(memory.keys());
  try {
    for (let index = 0; index < window.sessionStorage.length; index += 1) {
      const key = window.sessionStorage.key(index);
      if (key !== null && key.startsWith(PREFIX)) {
        keys.add(key);
      }
    }
  } catch {
    // Only what the page holds.
  }
  return [...keys];
}

/**
 * Removes an entry by its key.
 *
 * @param key - the full key
 */
function removeKey(key: string): void {
  memory.delete(key);
  try {
    window.sessionStorage.removeItem(key);
  } catch {
    // Without storage nothing was kept there.
  }
}

/**
 * Removes from this tab the entries of everyone who signed out since they were written.
 */
function followSignOuts(): void {
  const parts = new Set(allKeys().map((key) => key.slice(PREFIX.length).split("/")[0] ?? ""));
  for (const part of parts) {
    const last = lastSignOut(part);
    let known = followed.get(part) ?? null;
    if (known === null) {
      try {
        known = window.sessionStorage.getItem(FOLLOWED + part);
      } catch {
        // The tab noted nothing.
      }
    }
    if (last !== null && last !== known) {
      allKeys().filter((key) => key.startsWith(`${PREFIX}${part}/`)).forEach(removeKey);
      followed.set(part, last);
    }
  }
  shareNames();
}

/**
 * Notes in the tab's storage which sign-out its entries are newer than, so that a reload does not take them for older
 * ones.
 *
 * @throws DOMException if the storage does not take the note
 */
function noteFollowed(): void {
  const part = encodeURIComponent(owner);
  const known = followed.get(part);
  if (known !== undefined && window.sessionStorage.getItem(FOLLOWED + part) !== known) {
    window.sessionStorage.setItem(FOLLOWED + part, known);
  }
}

/**
 * Makes a name no other sign-out or question has. The browser's own unique ids exist only on a secure origin, which a
 * server in a local network may not have.
 *
 * @returns the name
 */
function token(): string {
  return `${Date.now()}-${Math.random()}`;
}

/**
 * Opens the channel between the tabs.
 *
 * @returns the channel, or `null` when the browser has none
 */
function openChannel(): BroadcastChannel | null {
  return typeof BroadcastChannel === "function" ? new BroadcastChannel(CHANNEL) : null;
}

/**
 * Follows what the person does in the other tabs of the browser: names this tab's unsaved texts when another one
 * signs out, and removes them once it has.
 *
 * @example
 * ```ts
 * const stop = followOtherTabs((username) => leave(username));
 * ```
 *
 * @param onSignOut - told who signed out in another tab, after their entries are gone from this one
 * @returns stops following
 */
export function followOtherTabs(onSignOut: (username: string) => void): () => void {
  const channel = openChannel();
  const answer = (event: MessageEvent<TabMessage>): void => {
    if (event.data.kind === "ask") {
      const start = `${PREFIX}${event.data.of}/`;
      const names = allKeys().filter((key) => key.startsWith(start)).map((key) => key.slice(start.length));
      channel?.postMessage({ kind: "answer", id: event.data.id, names: names.filter(isText) } satisfies TabMessage);
    }
  };
  const stored = (event: StorageEvent): void => {
    if (event.storageArea === window.localStorage && event.key === sharedAs && event.newValue !== sharedNames) {
      // Another tab changed this one's note: a copy of it took the note over, or the person signed out.
      sharedNames = event.newValue;
      shareNames();
      return;
    }
    if (event.storageArea !== window.localStorage || event.newValue === null || !event.key?.startsWith(SIGN_OUT)) {
      return;
    }
    const part = event.key.slice(SIGN_OUT.length);
    followSignOuts();
    if (part === encodeURIComponent(owner)) {
      signedOut = true;
    }
    onSignOut(decodeURIComponent(part));
  };
  const shown = (): void => {
    // A page the Back button brings back heard nothing of a sign-out meanwhile and still shows what it showed.
    const part = encodeURIComponent(owner);
    const last = lastSignOut(part);
    const left = owner !== "" && !signedOut && last !== null && last !== followed.get(part);
    followSignOuts();
    if (left) {
      signedOut = true;
      onSignOut(owner);
    }
  };
  channel?.addEventListener("message", answer);
  window.addEventListener("storage", stored);
  window.addEventListener("pageshow", shown);
  followSignOuts();
  return () => {
    channel?.close();
    window.removeEventListener("storage", stored);
    window.removeEventListener("pageshow", shown);
  };
}

/**
 * Tells whether an entry holds unsaved text.
 *
 * @param name - the entry's name
 * @returns `false` for a reminder
 */
function isText(name: string): boolean {
  return !name.startsWith(REMINDER);
}

/**
 * The full key of an entry.
 *
 * @param name - the entry's name
 * @returns the key
 */
function keyOf(name: string): string {
  return `${PREFIX}${encodeURIComponent(owner)}/${name}`;
}

/**
 * Keeps what the person typed. Where the storage is full, an older text stays in it and the newer one is kept for as
 * long as the page is open. After the person signed out nothing is kept, so a page that is just closing brings no text
 * back.
 *
 * @example
 * ```ts
 * keepText("legal-draft/privacy/2026-12", JSON.stringify(editing));
 * ```
 *
 * @param name - the entry's name
 * @param value - what to keep
 * @returns `false` when only the open page has it, so that a reload would lose it
 */
export function keepText(name: string, value: string): boolean {
  if (signedOut) {
    return false;
  }
  const key = keyOf(name);
  try {
    noteFollowed();
    window.sessionStorage.setItem(key, value);
    memory.delete(key);
    shareNames();
    return true;
  } catch {
    // Full or forbidden: the page still has it.
    memory.set(key, value);
    shareNames();
    return false;
  }
}

/**
 * Names the entry of something the person is reminded of that is no unsaved text of theirs.
 *
 * @param name - what it belongs to, such as the name a text is kept under
 * @returns the entry's name
 */
export function reminderName(name: string): string {
  return REMINDER + name;
}

/**
 * Counts the person's unsaved texts in this browser tab.
 *
 * @returns how many entries hold text that signing out would lose
 */
export function unsavedTexts(): number {
  return keptNames("").filter(isText).length;
}

/**
 * Counts the person's unsaved texts in every tab of the browser; a text that two tabs hold counts once.
 *
 * @remarks
 * The other tabs get a moment to answer. One that is asleep does not; it counts with the names it noted. So does one
 * that was closed with an unsaved text, which the browser can still open again; signing out ends that.
 *
 * @returns how many entries hold text that signing out would lose
 */
export async function unsavedTextsInAllTabs(): Promise<number> {
  const names = new Set(keptNames("").filter(isText));
  for (const noted of notedNames().values()) {
    noted[encodeURIComponent(owner)]?.forEach((name) => names.add(name));
  }
  const channel = openChannel();
  if (channel !== null) {
    const id = token();
    channel.addEventListener("message", (event: MessageEvent<TabMessage>) => {
      if (event.data.kind === "answer" && event.data.id === id) {
        event.data.names.forEach((name) => names.add(name));
      }
    });
    channel.postMessage({ kind: "ask", id, of: encodeURIComponent(owner) } satisfies TabMessage);
    await new Promise((resolve) => setTimeout(resolve, ANSWER_TIME));
    channel.close();
  }
  return names.size;
}

/**
 * Forgets everything kept for the person in every tab of the browser, after they signed out.
 */
export function forgetTexts(): void {
  keptNames("").forEach(forgetText);
  signedOut = true;
  const part = encodeURIComponent(owner);
  const name = token();
  try {
    window.localStorage.setItem(SIGN_OUT + part, name);
    followed.set(part, name);
  } catch {
    // Without shared storage the other tabs learn of it when the server refuses them.
  }
  for (const [key, { [part]: gone, ...others }] of notedNames()) {
    if (gone === undefined) {
      continue;
    }
    if (Object.keys(others).length === 0) {
      window.localStorage.removeItem(key);
    } else {
      window.localStorage.setItem(key, JSON.stringify(others));
    }
  }
}

/**
 * Reads what the person typed earlier.
 *
 * @param name - the entry's name
 * @returns what was kept, or `null`
 */
export function keptText(name: string): string | null {
  const key = keyOf(name);
  const held = memory.get(key);
  if (held !== undefined) {
    return held;
  }
  try {
    return window.sessionStorage.getItem(key);
  } catch {
    return null;
  }
}

/**
 * Forgets an entry, once it is saved or discarded.
 *
 * @param name - the entry's name
 */
export function forgetText(name: string): void {
  removeKey(keyOf(name));
  shareNames();
}

/**
 * Names the person's entries that begin with a prefix.
 *
 * @param prefix - the prefix, such as `legal-draft/privacy/`
 * @returns the names, in order
 */
export function keptNames(prefix: string): string[] {
  const start = keyOf("");
  return allKeys().filter((key) => key.startsWith(start + prefix)).map((key) => key.slice(start.length)).sort();
}
