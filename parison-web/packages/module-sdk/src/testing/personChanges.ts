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
 * Plays people who take turns at one browser while a module still sends what they wrote, and watches whose name every
 * text ends up under.
 *
 * @packageDocumentation
 */

import type { FakeHost } from "../contracts/testing.ts";

import { createFakeBrowser, type FakeTab } from "./fakeBrowser.ts";

/** How a page of the module under test sends texts. */
export interface PersonSender {
  /**
   * Writes a text as the person at the page does, and lets the module send it when it wants to.
   *
   * @param words - the text, different every time
   */
  write(words: string): void | Promise<void>;
  /**
   * Returns the texts the page shows the person or counts for them as not stored yet.
   *
   * @returns the texts
   */
  shown(): readonly string[];
  /** Leaves the page, as when it is loaded again or shows the sign-in page. */
  close(): void | Promise<void>;
}

/** What a play needs of the module. */
export interface PersonChangesOptions {
  /** The seed of everything that happens. */
  readonly seed: number;
  /** In how many tabs the people work. */
  readonly tabs: 1 | 2;
  /**
   * How many things happen.
   *
   * @defaultValue 40
   */
  readonly steps?: number;
  /** The action that stores texts. */
  readonly action: string;
  /**
   * Returns the texts an input of the action carries. The server stores all of them.
   *
   * @param input - the input
   * @returns the texts
   */
  readonly wordsOf: (input: unknown) => readonly string[];
  /**
   * Opens the module in a page. Called for every new host, and again for the same one when its person is back.
   *
   * @param host - the host of the page
   * @returns the page's sender
   */
  readonly open: (host: FakeHost) => PersonSender | Promise<PersonSender>;
  /**
   * Runs one thing that happens, for a module whose sender renders: pass a function that calls React's `act`.
   *
   * @defaultValue runs it
   */
  readonly act?: (run: () => Promise<void>) => Promise<void>;
  /**
   * How long the module pauses at most before it sends again, in milliseconds.
   *
   * @defaultValue 60_000
   */
  readonly pauseMs?: number;
}

/** The people at the browser. */
const PEOPLE = ["anna", "ben", "cleo"];

/** A tab and the module in it. */
interface Seat {
  /** The tab. */
  readonly tab: FakeTab;
  /** The host the sender works with; `null` without a sender. */
  host: FakeHost | null;
  /** The module in the page; `null` while the page shows the sign-in page. */
  sender: PersonSender | null;
}

/**
 * Creates the random numbers of a run.
 *
 * @param seed - the seed
 * @returns the next number from 0 to 1 at every call
 */
function randomOf(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = Math.imul(state ^ (state >>> 15), state | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4_294_967_296;
  };
}

/**
 * Plays changes of person in one browser against a module's sender: sign-outs with and without discarding, sessions
 * that run out, other people who sign in here or in the other tab, pages loaded again and answers that get lost.
 *
 * @remarks
 * After every step and at the end, when everybody was back once more, it looks for texts that were stored under
 * another person's name, that a page shows to another person, that were discarded and are still there, or that are gone
 * although nobody discarded them.
 *
 * @example
 * ```ts
 * for (const tabs of [1, 2] as const) {
 *   for (const seed of seedRange(1, 400, 15)) {
 *     expect(await playPersonChanges({ seed, tabs, action: "acme.notes.add", wordsOf, open: openNotes })).toEqual([]);
 *   }
 * }
 * ```
 *
 * @param options - the seed, the action and the module's sender
 * @returns what went wrong, followed by everything that happened; empty for nothing
 */
export async function playPersonChanges(options: PersonChangesOptions): Promise<readonly string[]> {
  const { seed, steps = 40, action, wordsOf, open, act = (run) => run(), pauseMs = 60_000 } = options;
  const random = randomOf(seed);
  const pick = <T>(values: readonly T[]): T => values[Math.floor(random() * values.length)] as T;
  const writers = new Map<string, string>();
  const stored = new Map<string, string>();
  const discarded = new Set<string>();
  const log: string[] = [];
  const wrong: string[] = [];
  let calm = false;

  const browser = createFakeBrowser({
    prepare: (host) => host.setAction(action, (input) => {
      const by = browser.session ?? "nobody";
      const fate = calm ? 1 : random();
      if (fate < 0.15) {
        throw Object.assign(new Error("No connection."), { status: 0 });
      }
      for (const words of wordsOf(input)) {
        stored.set(words, by);
        if (writers.get(words) !== by) {
          wrong.push(`${words} of ${String(writers.get(words))} is stored under ${by}`);
        }
        if (discarded.has(words)) {
          wrong.push(`${words} was discarded and is stored`);
        }
      }
      if (fate < 0.3) {
        throw Object.assign(new Error("No answer."), { status: 0 });
      }
      return {};
    }),
  });
  const seats: Seat[] = Array.from({ length: options.tabs }, () => ({ tab: browser.openTab(), host: null, sender: null }));

  /** Opens and closes the module as the pages show it, and looks at what they show. */
  const follow = async (): Promise<void> => {
    for (const seat of seats) {
      const { host } = seat.tab;
      if (seat.host !== host) {
        await seat.sender?.close();
        seat.host = host;
        seat.sender = host === null ? null : await open(host);
      }
      for (const words of seat.sender?.shown() ?? []) {
        const person = host?.person.username;
        if (writers.get(words) !== person) {
          wrong.push(`${words} of ${String(writers.get(words))} is shown to ${String(person)}`);
        }
        if (discarded.has(words)) {
          wrong.push(`${words} was discarded and is shown`);
        }
      }
    }
  };
  /**
   * Lets one thing happen, with everything that follows at once.
   *
   * @param what - what it is, for the log
   * @param run - does it
   */
  const happen = async (what: string, run: () => unknown): Promise<void> => {
    log.push(what);
    await act(async () => {
      await run();
      await browser.world.clock.advance(1);
    });
    await act(follow);
  };

  for (let step = 0; step < steps && wrong.length === 0; step++) {
    const at = Math.floor(random() * seats.length);
    const { tab, sender } = seats[at] as Seat;
    const person = tab.host?.person.username;
    const roll = random();
    if (person === undefined || sender === null) {
      const next = pick(PEOPLE);
      await happen(`${next} signs in in tab ${at}`, () => tab.signIn(next));
    } else if (roll < 0.4) {
      const words = `${person} ${seed}.${step}`;
      writers.set(words, person);
      await happen(`writes "${words}" in tab ${at}`, () => sender.write(words));
    } else if (roll < 0.5) {
      await happen("the session runs out", () => browser.expireSession());
    } else if (roll < 0.6) {
      await happen(`tab ${at} is loaded again`, () => tab.reload());
    } else if (roll < 0.7) {
      await happen(`${person} signs out in tab ${at}`, () => tab.signOut());
    } else if (roll < 0.8) {
      await happen(`${person} signs out in tab ${at} and discards`, () => {
        for (const [words, writer] of writers) {
          if (writer === person && !stored.has(words)) {
            discarded.add(words);
          }
        }
        tab.signOut({ discard: true });
      });
    } else {
      await happen("time passes", () => browser.world.clock.advance(random() * pauseMs * 2));
    }
  }

  calm = true;
  for (const [at, { tab }] of seats.entries()) {
    for (const person of PEOPLE) {
      if (wrong.length === 0) {
        await happen(`${person} is back in tab ${at}`, () => tab.signIn(person));
        await happen("everything is sent", () => browser.world.clock.advance(pauseMs * 3));
      }
    }
  }
  if (wrong.length === 0) {
    for (const [words, writer] of writers) {
      if (!stored.has(words) && !discarded.has(words)) {
        wrong.push(`${words} of ${writer} is lost`);
      }
    }
  }
  await act(async () => {
    for (const seat of seats) {
      await seat.sender?.close();
      seat.host?.person.close();
    }
  });
  return wrong.length === 0 ? [] : [`seed ${seed}, ${options.tabs} tab(s)`, ...new Set(wrong), ...log];
}
