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
 * The person a page works for, as the host knows them, and what the browser keeps for that person alone.
 *
 * @packageDocumentation
 */

/**
 * Whether the person a view works for is at the browser: `here`; `away` after their session ran out or while somebody
 * else is signed in, until they sign in again; or `gone` for good, after they signed out.
 *
 * @category Context
 */
export type PersonPresence = "here" | "away" | "gone";

/**
 * What a module keeps for the person in the browser.
 *
 * @category Context
 */
export interface PersonalStorageOptions {
  /**
   * How long it stays: in the browser, shared by the person's tabs, or in this tab alone.
   *
   * @defaultValue "browser"
   */
  readonly lifetime?: "browser" | "tab";
  /**
   * Tells by its key whether an entry is something the person wrote and the server does not have yet. Signing out asks
   * the person about each such entry and deletes them only when they agree; every other entry goes without a question.
   *
   * @remarks
   * The answer has to be the same for a key every time.
   *
   * @param key - the module's key
   * @returns `true` for a text that still waits
   * @defaultValue every entry waits
   */
  readonly waits?: (key: string) => boolean;
}

/**
 * The person a module's view works for.
 *
 * @remarks
 * The object stays the same for as long as the person works in this page, also through a session that ran out, and is
 * another one once they signed out or somebody else signed in. So it is the right key for what a module runs for the
 * person, such as a queue that sends by itself.
 *
 * @category Context
 */
export interface PersonAtWork {
  /** The login name; it never changes. */
  readonly username: string;
  /**
   * Tells whether the person is at the browser. While they are not, every action, save and upload of the host is
   * refused with the status `401` and reaches no server.
   *
   * @returns the presence
   */
  presence(): PersonPresence;
  /**
   * Listens for the person leaving and coming back.
   *
   * @param listener - called after each change of the presence
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void;
  /**
   * Returns the module's own place in the browser for this person.
   *
   * @remarks
   * Keys are the module's own: no other module and no other person sees or overwrites them. Once the person is gone the
   * place is empty, keeps nothing any more and deletes nothing either.
   *
   * @example
   * ```ts
   * const kept = person.storage({ waits: (key) => key.startsWith("text/") });
   * kept?.setItem("text/greeting", "Hello"); // Signing out now asks about one text.
   * ```
   *
   * @param options - how long entries stay and which of them wait for the server
   * @returns the place, with the methods of the browser's `Storage`; `null` when the browser keeps nothing
   */
  storage(options?: PersonalStorageOptions): Storage | null;
}

/**
 * The person at the host, from whom every module gets its own {@link PersonAtWork}.
 */
export interface HostPerson {
  /** The login name. */
  readonly username: string;
  /**
   * Tells whether the person is at the browser.
   *
   * @returns the presence
   */
  presence(): PersonPresence;
  /**
   * Listens for changes of the presence.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void;
  /**
   * Returns a module's place in the browser for the person.
   *
   * @param module - the module's id
   * @param options - how long entries stay and which of them wait for the server
   * @returns the place, or `null` when the browser keeps nothing
   */
  storage(module: string, options?: PersonalStorageOptions): Storage | null;
}
