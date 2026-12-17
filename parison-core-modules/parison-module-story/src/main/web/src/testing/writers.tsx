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
 * Two people who write moments into one story, each in two tabs, over the real queue and the fake host, with a server
 * that answers late, twice, wrongly or never. The watch knows every sentence they wrote and where it is.
 *
 * @packageDocumentation
 */

import { continueTab, createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act } from "@testing-library/react";
import { useSyncExternalStore } from "react";

import type { PointJson } from "../api.ts";
import definition from "../index.ts";
import type { StoryPoint } from "../model/points.ts";
import { compareRanks } from "../model/rank.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { gotStuck, mayBeStored } from "../points/keptMoments.ts";
import type { NewMoment } from "../points/keptMoments.ts";
import { sentencesOf } from "../points/newMoments.ts";
import { useNewMoments } from "../points/useNewMoments.ts";
import type { NewMoments } from "../points/useNewMoments.ts";
import { CREATE_POINTS, ORDER_POINTS } from "../service/actions.ts";
import type { PointToCreate } from "../service/actions.ts";
import { STORY_DOCUMENT } from "../service/documents.ts";

import { createPoints, requestError, storedPoints } from "./pointActions.ts";
import { choicesOf } from "./random.ts";
import type { Choices } from "./random.ts";

/** A sentence that ends so is one the server never takes. */
const BAD = "!";

/** How long the queue waits before it sends again, in milliseconds, and a little more. */
const PAUSE_MS = 15_001;

/** A request on its way. */
interface Request {
  /** The page that sent it. */
  readonly page: Page;
  /** Does on the server what it asks for. */
  readonly run: () => void;
  /** Gives the page its answer. */
  readonly answer: (failure: Error | null) => void;
  /** What the server made of it; absent until it arrived. */
  result?: Error | null;
  /** Whether the page has an answer or gave up waiting for one. */
  over: boolean;
}

/** A tab as it is between two loads of the page. */
interface Page {
  /** Whose it is. */
  readonly person: number;
  /** The page's host. */
  readonly host: FakeHost;
  /** Whether it was loaded again since; nothing reaches it then. */
  dead: boolean;
  /** The moments its list has read. */
  listed: readonly StoryPoint[];
  /** Tells the view of them. */
  tell: () => void;
  /** What the person can do; `null` while the story is left. */
  writing: NewMoments | null;
  /** Takes the view away. */
  close: () => void;
}

/** A tab, which stays when its page is loaded again. */
interface Tab {
  /** The page in it. */
  page: Page;
}

/** Two people, their tabs, the server and everything between them. */
export class Writers {
  /** The run's choices. */
  private readonly choices: Choices;
  /** The first page's host, which has the server. */
  private readonly server = createFakeHost();
  /** The tabs, two of each person. */
  private tabs: readonly Tab[] = [];
  /** The story's document; `null` until it was opened once. */
  private story: string | null = null;
  /** What is on its way. */
  private requests: Request[] = [];
  /** Who wrote each sentence. */
  private readonly written = new Map<string, number>();
  /** The sentences their writer threw away. */
  private readonly givenUp = new Set<string>();
  /** How often each sentence was taken back by its writer knowing that the story may have it already. */
  private readonly warned = new Map<string, number>();
  /** The places each sentence was written after, one for every time it was written down; `gone` marks a place that no moment of the list holds any more. */
  private readonly chosen = new Map<string, (NewMoments["after"] | "gone")[]>();
  /** The moments the server made at another place than their writer chose. */
  private readonly misplaced: string[] = [];
  /** The documents the server ever made of each sentence. */
  private readonly made = new Map<string, Set<string>>();
  /** Why the server refuses everything now; zero for not at all. */
  private refusing = 0;
  /** The people whose connection is gone. */
  private readonly offline = new Set<number>();
  /** What happened, for a failure. */
  private readonly log: string[] = [];

  /**
   * Starts a run.
   *
   * @param seed - the seed of its choices
   */
  constructor(seed: number) {
    this.choices = choicesOf(seed);
  }

  /** Opens all tabs. */
  async start(): Promise<void> {
    const tabs: Tab[] = [];
    for (const person of [0, 0, 1, 1]) {
      const tab: Tab = { page: this.load(person) };
      await this.open(tab);
      tabs.push(tab);
    }
    this.tabs = tabs;
  }

  /** Does one thing that can happen. */
  async step(): Promise<void> {
    const tab = this.choices.pick(this.tabs);
    const { page } = tab;
    const { writing } = page;
    const what = this.choices.pick(["write", "write", "write", "type", "submit", "paste", "anchor", "arrive", "arrive", "arrive", "answer", "answer", "answer", "lose", "connection", "server", "leave", "open", "open", "reload", "retry", "takeBack", "throwAway", "wait", "colleague", "colleague", "look", "look", "tabs"]);
    this.log.push(`${what} ${String(this.tabs.indexOf(tab))}`);
    if (what === "write" && writing !== null) await this.submit(page, this.sentences(page, 1 + this.choices.below(2)));
    else if (what === "paste" && writing !== null) await this.submit(page, this.sentences(page, this.choices.chance(0.1) ? 120 : 5));
    else if (what === "submit" && writing !== null) await this.submit(page, []);
    else if (what === "type" && writing !== null) {
      const [sentence = ""] = this.sentences(page, 1);
      await act(async () => writing.setText(`${writing.text}\n${sentence}`));
    } else if (what === "anchor" && writing !== null) {
      const point = page.listed.length === 0 || this.choices.chance(0.4) ? null : this.choices.pick(page.listed);
      await act(async () => writing.setAfter(point === null ? null : { rank: point.content.rank, slotId: "", title: point.content.title }));
    } else if (what === "arrive") this.arrive(this.any((request) => request.result === undefined));
    else if (what === "answer") await this.answer(this.any((request) => !request.over && request.result !== undefined));
    else if (what === "lose") await this.lose(this.any((request) => !request.over));
    else if (what === "connection") await this.connect(page.person, this.offline.has(page.person));
    else if (what === "server") this.refusing = this.choices.pick([0, 0, 401, 403, 500, 503]);
    else if (what === "leave") await this.leave(page);
    else if (what === "open") await this.open(tab);
    else if (what === "reload") await this.reload(tab);
    else if (what === "retry" && writing !== null) await act(async () => writing.retry());
    else if (what === "takeBack" && writing !== null) {
      const failed = writing.queue.filter((entry) => entry.state === "refused" || entry.reason !== "");
      if (failed.length > 0) await this.takeBack(writing, this.choices.pick(failed));
    } else if (what === "throwAway" && writing !== null) await this.throwAway(page);
    else if (what === "wait") await act(() => this.server.clock.advance(PAUSE_MS));
    else if (what === "colleague") this.colleague();
    else if (what === "look") await this.look(page);
    else if (what === "tabs") await this.tellTabs();
  }

  /** Lets everything come to rest: all tabs open, the server well, every answer there. */
  async rest(): Promise<void> {
    this.refusing = 0;
    for (const person of [0, 1]) await this.connect(person, true);
    for (const tab of this.tabs) await this.open(tab);
    for (let round = 0; round < 4; round += 1) {
      for (let next = this.requests.shift(); next !== undefined; next = this.requests.shift()) {
        this.arrive(next);
        await this.answer(next);
      }
      await act(() => this.server.clock.advance(PAUSE_MS * 3));
      await this.tellTabs();
      for (const { page } of this.tabs) await this.look(page);
    }
  }

  /**
   * Looks for sentences that are lost or there twice.
   *
   * @param resting - whether nothing is on its way, so that what the server has is no longer shown as unsent
   * @returns what is wrong; empty for nothing
   */
  faults(resting: boolean): readonly string[] {
    const shown = [0, 1].map((person) => {
      const pages = this.tabs.map((tab) => tab.page).filter((page) => page.person === person);
      return new Set(pages.flatMap(({ writing }) => (writing === null ? [] : [...writing.queue.filter((entry) => entry.state !== "saved").map((entry) => entry.title), ...sentencesOf(writing.text)])));
    });
    const found: string[] = [];
    for (const [sentence, person] of this.written) {
      const made = this.made.get(sentence)?.size ?? 0;
      const visible = shown[person]?.has(sentence) === true;
      const taken = this.warned.get(sentence) ?? 0;
      const warned = taken > 0;
      if (made > 1 + taken) found.push(`${sentence} is there ${String(made)} times after ${String(taken)} warned take-backs`);
      else if (this.givenUp.has(sentence)) found.push(...(made > 0 && !warned ? [`${sentence} was thrown away and is there`] : []));
      else if (resting && made === 0 && !visible) found.push(`${sentence} is lost`);
      else if (resting && made === 1 && visible && !warned && !this.deletedUnseen(sentence)) found.push(`${sentence} is there and shown as unsent`);
    }
    found.push(...this.misplaced);
    return found.length === 0 ? found : [...found, ...this.log];
  }

  /**
   * Tells whether a colleague deleted a moment whose answers all got lost, before its writer's list had it. The browser
   * cannot know that; it has to say that the moment may be stored.
   *
   * @param sentence - the sentence of the moment
   * @returns whether the server has it no more and every page that shows it says so
   */
  private deletedUnseen(sentence: string): boolean {
    const ids = this.made.get(sentence) ?? new Set();
    if (storedPoints(this.server).some((point) => ids.has(point.id))) return false;
    return this.tabs.every(({ page: { writing } }) => writing === null || (!sentencesOf(writing.text).includes(sentence) && writing.queue.every((entry) => entry.title !== sentence || (gotStuck(entry) && mayBeStored(entry)))));
  }

  /** Closes everything. */
  async end(): Promise<void> {
    for (const { page } of this.tabs) await this.leave(page);
  }

  /**
   * Thinks of sentences.
   *
   * @param page - where they are written
   * @param count - how many
   * @returns the sentences
   */
  private sentences(page: Page, count: number): readonly string[] {
    return Array.from({ length: count }, () => {
      const sentence = `s${String(this.written.size)}${this.choices.chance(0.05) ? BAD : ""}`;
      this.written.set(sentence, page.person);
      return sentence;
    });
  }

  /**
   * Writes down what is in the field and more.
   *
   * @param page - the page
   * @param more - the sentences typed or pasted just now
   */
  private async submit(page: Page, more: readonly string[]): Promise<void> {
    const { writing } = page;
    if (writing === null) return;
    const sentences = [...sentencesOf(writing.text), ...more];
    if (sentences.length === 0) return;
    const { after } = writing;
    const there = after === null || page.listed.some((point) => point.content.rank === after.rank) || writing.queue.some((entry) => entry.rank === after.rank);
    for (const sentence of sentences) this.chosen.set(sentence, [...(this.chosen.get(sentence) ?? []), there ? after : "gone"]);
    await act(async () => {
      writing.write(sentences);
      writing.setText("");
    });
  }

  /**
   * Takes a sentence back, which needs a yes when the story may have it already.
   *
   * @param writing - the page's queue
   * @param entry - the sentence
   */
  private async takeBack(writing: NewMoments, entry: NewMoment): Promise<void> {
    const yes = entry.open.length > 0 && this.choices.chance(0.5);
    if (yes) this.warned.set(entry.title, (this.warned.get(entry.title) ?? 0) + 1);
    await act(async () => writing.takeBack(entry.id, yes));
  }

  /**
   * Empties the field, which the person means.
   *
   * @param page - the page
   */
  private async throwAway(page: Page): Promise<void> {
    for (const sentence of sentencesOf(page.writing?.text ?? "")) this.givenUp.add(sentence);
    await act(async () => page.writing?.setText(""));
  }

  /**
   * Loads a page.
   *
   * @param person - whose it is
   * @returns the page, with the story not open yet
   */
  private load(person: number): Page {
    const host = createFakeHost({ peer: this.server, user: { username: `writer${String(person)}`, displayName: "", administrator: false } });
    const page: Page = { person, host, dead: false, listed: [], tell: () => undefined, writing: null, close: () => undefined };
    const send = (run: () => void): Promise<unknown> => new Promise((resolve, reject) => {
      if (this.offline.has(person) && !page.dead) {
        reject(requestError("No connection.", 0));
        return;
      }
      const answer = (failure: Error | null): void => (failure === null ? resolve({}) : reject(failure));
      if (!page.dead) this.requests.push({ page, run, answer, over: false });
    });
    host.setAction(CREATE_POINTS.id, (input) => send(() => this.make((input as { readonly points: readonly PointToCreate[] }).points)));
    host.setAction(ORDER_POINTS.id, (input) => send(() => {
      for (const { id, rank } of (input as { readonly places: readonly { readonly id: string; readonly rank: string }[] }).places) this.change(id, { rank });
    }));
    return page;
  }

  /**
   * Makes points on the server and notes what came of them.
   *
   * @param points - the points
   */
  private make(points: readonly PointToCreate[]): void {
    if (points.some((point) => point.title.endsWith(BAD))) throw requestError("The server does not take this.", 422);
    const before = new Set(storedPoints(this.server).map((point) => point.id));
    for (const { title, rank, slotId = "" } of points) {
      const places = this.chosen.get(title) ?? [];
      if (places.length > 0 && !places.some((place) => place === null ? slotId === "" : slotId === (place === "gone" ? slotId : place.slotId) && (place === "gone" || compareRanks(rank, place.rank) > 0))) this.misplaced.push(`${title} was made at ${rank} in "${slotId}", not where its writer chose`);
    }
    createPoints(this.server, points);
    for (const { id, content } of storedPoints(this.server)) if (!before.has(id)) this.made.set(content.title, (this.made.get(content.title) ?? new Set()).add(id));
  }

  /**
   * Changes a point on the server.
   *
   * @param id - the point
   * @param change - what is new
   */
  private change(id: string, change: Partial<PointJson>): void {
    if (this.server.server.get(id) !== undefined) this.server.server.edit(id, (content) => ({ ...(content as PointJson), ...change }));
  }

  /** Moves, renames or deletes a point as a colleague does. */
  private colleague(): void {
    const points = storedPoints(this.server);
    if (points.length === 0) return;
    const { id, content } = this.choices.pick(points);
    const what = this.choices.below(3);
    if (what === 0) this.change(id, { rank: `${content.rank}${this.choices.pick(["5", "M", "x"])}` });
    else if (what === 1) this.change(id, { title: "Renamed" });
    else this.server.server.remove(id);
  }

  /**
   * Finds a request.
   *
   * @param fits - says whether one will do
   * @returns one of them, or `undefined`
   */
  private any(fits: (request: Request) => boolean): Request | undefined {
    this.requests = this.requests.filter((request) => !request.over || request.result === undefined);
    const fitting = this.requests.filter(fits);
    return fitting.length === 0 ? undefined : this.choices.pick(fitting);
  }

  /**
   * Lets a request reach the server, also one whose page is gone.
   *
   * @param request - the request
   */
  private arrive(request: Request | undefined): void {
    if (request === undefined || request.result !== undefined) return;
    request.result = this.refusing === 0 ? null : requestError("Not now.", this.refusing);
    if (request.result !== null) return;
    try {
      request.run();
    } catch (error) {
      request.result = error as Error;
    }
  }

  /**
   * Lets the answer reach the page.
   *
   * @param request - the request, which arrived
   */
  private async answer(request: Request | undefined): Promise<void> {
    if (request === undefined || request.over) return;
    request.over = true;
    await act(async () => request.answer(request.result ?? null));
  }

  /**
   * Tells a page that no answer came. The request may still arrive later.
   *
   * @param request - the request
   */
  private async lose(request: Request | undefined): Promise<void> {
    if (request === undefined) return;
    request.over = true;
    await act(async () => request.answer(requestError("No answer.", 0)));
  }

  /**
   * Takes a person's connection away or gives it back.
   *
   * @param person - the person
   * @param online - whether it is there
   */
  private async connect(person: number, online: boolean): Promise<void> {
    if (!online) {
      this.offline.add(person);
      return;
    }
    this.offline.delete(person);
    await act(async () => void window.dispatchEvent(new Event("online")));
  }

  /**
   * Opens the story in a tab, if it is not.
   *
   * @param tab - the tab
   */
  private async open(tab: Tab): Promise<void> {
    const { page } = tab;
    const [view] = definition.views;
    if (page.writing !== null || view === undefined) return;
    page.listed = storedPoints(this.server);
    const listeners = new Set<() => void>();
    page.tell = () => {
      for (const listener of listeners) listener();
    };
    const subscribe = (listener: () => void): (() => void) => {
      listeners.add(listener);
      return () => void listeners.delete(listener);
    };
    /**
     * Holds the queue as the story's view does.
     *
     * @returns nothing to see
     */
    const Probe = (): null => {
      page.writing = useNewMoments(useSyncExternalStore(subscribe, () => page.listed));
      return null;
    };
    const { unmount, documentId } = await renderView({ id: "probe", documentType: STORY_DOCUMENT, load: () => Promise.resolve(Probe) }, { content: EMPTY_STORY, module: definition, host: page.host, ...(this.story === null ? {} : { reopen: this.story }) });
    this.story = documentId;
    page.close = unmount;
  }

  /**
   * Leaves the story in a page.
   *
   * @param page - the page
   */
  private async leave(page: Page): Promise<void> {
    await act(async () => page.close());
    page.close = () => undefined;
    page.writing = null;
  }

  /**
   * Loads the page of a tab again and opens the story. What was on its way may still reach the server.
   *
   * @param tab - the tab
   */
  private async reload(tab: Tab): Promise<void> {
    const { page } = tab;
    page.dead = true;
    page.host.person.close();
    for (const request of this.requests) if (request.page === page) request.over = true;
    await this.leave(page);
    tab.page = this.load(page.person);
    continueTab(tab.page.host, page.host);
    await this.open(tab);
  }

  /**
   * Reads the list of moments in a page.
   *
   * @param page - the page
   */
  private async look(page: Page): Promise<void> {
    await act(async () => {
      page.listed = storedPoints(this.server);
      page.tell();
    });
  }

  /** Tells the tabs that another one changed what is kept. */
  private async tellTabs(): Promise<void> {
    await act(async () => void window.dispatchEvent(new Event("storage")));
  }
}
