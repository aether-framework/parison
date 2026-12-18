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
 * A translator limited to some languages types into a real translation table while the project's rules change under
 * her: seeded runs of the table's own document type and operations against the SDK's store and fake server.
 *
 * @remarks
 * Mira types the way the Work view writes: keystroke by keystroke as one draft per text, a text another conflict
 * locks held as her version, a held text edited in place. She starts typing only where the view lets her (the
 * language is not read-only for her), but the server's rule changes first and the browser learns it a step later, so
 * she keeps typing into a language she just lost. Her colleague Ada changes the same texts, saves fail, pages reload
 * and backups are restored, and Mira decides held texts as the notes offer it (use the saved one, try mine again).
 *
 * After every step: nothing Mira typed is gone without her own step taking it away, unless it was stored first; her
 * typing is never put into a text's draft mark or basis, and her table keeps its rules; a refused text never names Mira
 * as the one who changed its place; and once the browser knows the rule, the view's
 * question "may she change this language?" gives the server's answer, through the table type's scope mirror. At the
 * end the rules are lifted and everyone comes to rest with the same content.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";
import { isDeepStrictEqual } from "node:util";

import { mayChange } from "@parison/module-sdk";
import type { DocumentHandle, EffectiveAccessView } from "@parison/module-sdk";
import { BACKUP_KEY_PREFIX, createDocumentStoreRegistry } from "@parison/module-sdk/host";
import type { DocumentStore, DocumentStoreRegistry, HostBridge } from "@parison/module-sdk/host";
import { createFakeHost, DOCUMENT_TIMING, fakeHostBridge, patience, seedRange } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";

import { random } from "../../chaos.test-support.ts";
import type { Random } from "../../chaos.test-support.ts";
import { parseTable, setText, textOf, validateTable } from "../../table.ts";
import type { TranslationTable } from "../../table.ts";
import { MODULE_ID, TABLE } from "../document.ts";
import { cellTextConflict, holdCellText } from "../holdText.ts";
import { LANGUAGE_SCOPE } from "./scopes.ts";

/** The project. */
const PROJECT = "project-1";

/** The document. */
const DOCUMENT = "d1";

/** The table's languages; English is the source. */
const LANGUAGES = ["en", "de", "ja"] as const;

/**
 * Makes a valid entry id from a number.
 *
 * @param n - the number
 * @returns the id
 */
function id(n: number): string {
  return `01900000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/** The strings. */
const ENTRIES = [id(1), id(2), id(3), id(4)];

/**
 * The content every run starts with: the last string has its source text only, so the first text of a language is
 * a whole new text object, which a refusal must hold whole.
 */
const INITIAL: TranslationTable = {
  sourceLocale: "en",
  locales: [...LANGUAGES],
  entries: ENTRIES.map((entry, index) => ({
    id: entry,
    key: `menu.k${String(index + 1)}`,
    texts: Object.fromEntries(
      (index === ENTRIES.length - 1 ? ["en"] : LANGUAGES).map((language) => [language, { text: `s${String(index + 1)}${language}` }]),
    ),
  })),
};

/** The rules Mira works under in turn: the languages she may change; `all` is no rule at all. */
const RULES: readonly (readonly string[] | "all")[] = [["ja"], ["ja", "de"], [], "all", ["de"]];

/**
 * One person's browser.
 */
interface Client {
  readonly name: string;
  readonly host: FakeHost;
  readonly bridge: HostBridge;
  registry: DocumentStoreRegistry;
  store: DocumentStore;
}

/** What Mira is typing into: a text, and what the field holds. */
interface Typing {
  readonly entry: string;
  readonly locale: string;
  readonly token: string;
  letters: string;
}

/**
 * A run: Mira (index 0) and Ada (index 1), the steps so far and the tokens.
 */
interface Run {
  readonly seed: number;
  readonly random: Random;
  readonly clients: readonly Client[];
  readonly log: string[];
  readonly released: Set<string>;
  readonly delivered: Set<string>;
  /** Every value Mira typed. */
  readonly typed: Set<string>;
  tokens: number;
  /** The rule the server applies. */
  rule: number;
  /** The rule Mira's browser knows; it learns the server's a step later. */
  known: number;
  typing: Typing | null;
}

/** The pattern of a typed value: a token and the letters typed after it, such as `t12abc`. */
const TOKEN = /^t\d+[a-z]*$/;

/**
 * Collects the typed values in a value.
 *
 * @param value - any JSON value
 * @param into - the set to add to
 * @returns `into`
 */
function tokensIn(value: unknown, into: Set<string> = new Set()): Set<string> {
  if (typeof value === "string") {
    if (TOKEN.test(value)) {
      into.add(value);
    }
  } else if (Array.isArray(value)) {
    value.forEach((element) => tokensIn(element, into));
  } else if (typeof value === "object" && value !== null) {
    Object.values(value).forEach((element) => tokensIn(element, into));
  }
  return into;
}

/**
 * Returns a client's handle.
 *
 * @param client - the client
 * @returns the handle
 */
function handleOf(client: Client): DocumentHandle<TranslationTable> {
  return client.store.getSnapshot().handle as DocumentHandle<TranslationTable>;
}

/**
 * Collects the values a person sees: in the content and in the held values of conflicts.
 *
 * @param client - the client
 * @returns the values
 */
function seenBy(client: Client): Set<string> {
  const handle = handleOf(client);
  const tokens = tokensIn(handle.content);
  handle.conflicts.forEach((conflict) => tokensIn(conflict.mine, tokens));
  return tokens;
}

/**
 * Collects the values a person still has: those they see and those in their backups.
 *
 * @param client - the client
 * @returns the values
 */
function keptBy(client: Client): Set<string> {
  const tokens = seenBy(client);
  const storage = client.host.storage;
  for (let index = 0; storage !== null && index < storage.length; index++) {
    const key = storage.key(index) ?? "";
    if (key.startsWith(BACKUP_KEY_PREFIX) && key.includes(`:${client.name}:`)) {
      tokensIn(JSON.parse(storage.getItem(key) ?? "null"), tokens);
    }
  }
  return tokens;
}

/**
 * Opens the document for a client, as a page load does.
 *
 * @param client - the client
 */
function openStore(client: Client): void {
  client.registry = createDocumentStoreRegistry(client.bridge);
  const read = client.host.server.get(DOCUMENT);
  assert.ok(read !== null);
  client.store = client.registry.open(PROJECT, read, TABLE as never);
  client.store.attachView();
}

/**
 * Returns the effective access a rule gives Mira.
 *
 * @param rule - the rule's number
 * @returns the access, or `null` for no rule
 */
function accessOf(rule: number): EffectiveAccessView | null {
  const languages = RULES[rule % RULES.length] ?? "all";
  return languages === "all" ? null : { role: "EDITOR", modules: { [MODULE_ID]: { access: "CHANGE", scopes: { [LANGUAGE_SCOPE]: [...languages] } } } };
}

/**
 * Tells whether the server's current rule refuses Mira a language.
 *
 * @param run - the run
 * @param language - the language
 * @returns `true` when a change of its texts is refused
 */
function serverRefuses(run: Run, language: string): boolean {
  const rule = RULES[run.rule % RULES.length] ?? "all";
  return rule !== "all" && !rule.includes(language);
}

/**
 * Applies the current rule on the server, as the module's scope resolver and the write guard do: a leaf under a
 * language's text touches that language.
 *
 * @param run - the run
 */
function applyRule(run: Run): void {
  const server = (run.clients[0] as Client).host.server;
  const rule = RULES[run.rule % RULES.length] ?? "all";
  server.restrict(
    DOCUMENT,
    rule === "all"
      ? null
      : (path, by) => {
          const language = /\/texts\/([^/]+)/.exec(path)?.[1];
          return by.username === "mira" && language !== undefined && serverRefuses(run, language);
        },
  );
}

/**
 * Asks what the view asks before it lets Mira type into a language: the document can be edited, and the language is
 * allowed by the rule her browser knows, through the scopes the table type names for the place.
 *
 * @param run - the run
 * @param entry - the string
 * @param language - the language
 * @returns `true` when the view shows the text editable
 */
function viewAllows(run: Run, entry: string, language: string): boolean {
  const mira = run.clients[0] as Client;
  const handle = handleOf(mira);
  const access = mira.bridge.effectiveAccess?.(PROJECT) ?? { role: "EDITOR", modules: {} };
  const scopes = mira.store.scopesAt?.(["entries", { id: entry }, "texts", language, "text"]);
  assert.deepEqual(scopes, { [LANGUAGE_SCOPE]: [language] }, "the table type names the language of a text as its scope");
  return mayChange(access, handle.canEdit, MODULE_ID, scopes ?? null);
}

/**
 * Starts a run.
 *
 * @param seed - the seed
 * @returns the run
 */
function start(seed: number): Run {
  const first = createFakeHost({ user: { username: "mira", displayName: "Mira" } });
  first.server.add({ id: DOCUMENT, module: MODULE_ID, type: "table", name: "Menu", content: INITIAL });
  const clients = [first, createFakeHost({ peer: first, user: { username: "ada", displayName: "Ada" } })].map((host): Client => {
    const bridge = fakeHostBridge(host);
    const client = { name: bridge.currentUser().username, host, bridge } as Client;
    openStore(client);
    return client;
  });
  const run: Run = {
    seed,
    random: random(seed),
    clients,
    log: [],
    released: new Set(),
    delivered: new Set(),
    typed: new Set(),
    tokens: 0,
    rule: 0,
    known: 0,
    typing: null,
  };
  applyRule(run);
  first.setEffectiveAccess(accessOf(run.known));
  return run;
}

/**
 * Fails with the seed, the steps and the state.
 *
 * @param run - the run
 * @param message - what is wrong
 */
function fail(run: Run, message: string): never {
  const server = (run.clients[0] as Client).host.server.get(DOCUMENT)?.content as TranslationTable | undefined;
  const texts = (table: TranslationTable | undefined): string =>
    JSON.stringify(table?.entries.map((entry) => LANGUAGES.map((language) => textOf(entry, language) ?? "-").join("/")));
  const state = [
    `server: ${texts(server)}`,
    ...run.clients.map(
      (client) =>
        `${client.name}: ${texts(handleOf(client).content)} held ${JSON.stringify(handleOf(client).conflicts.map((conflict) => [conflict.place, conflict.mine, conflict.refused === true]))}`
        + `, ${handleOf(client).saveState.status}, backup ${client.store.getSnapshot().backup === null ? "none" : "offered"}`
        + (isDeepStrictEqual(JSON.parse(JSON.stringify(handleOf(client).content)), JSON.parse(JSON.stringify(server ?? null))) ? "" : `\n    content ${JSON.stringify(handleOf(client).content)}\n    server ${JSON.stringify(server)}`),
    ),
  ].join("\n");
  assert.fail(`${message}\nseed ${String(run.seed)}, step ${String(run.log.length)}\n${run.log.map((line, index) => `${String(index + 1)}. ${line}`).join("\n")}\n${state}`);
}

/**
 * Runs a person's own step and releases the values it took out of what they see.
 *
 * @param run - the run
 * @param client - who acts
 * @param action - the step
 */
function own(run: Run, client: Client, action: () => void): void {
  const before = seenBy(client);
  action();
  const after = seenBy(client);
  for (const token of before) {
    if (!after.has(token)) {
      run.released.add(token);
    }
  }
}

/**
 * Remembers every value a stored save carried: once stored, a value may be replaced by others' later changes.
 *
 * @param run - the run
 */
function noteDelivered(run: Run): void {
  const server = (run.clients[0] as Client).host.server;
  for (const save of server.saves) {
    if (save.problem === null) {
      tokensIn(save.content, run.delivered);
    }
  }
  tokensIn(server.get(DOCUMENT)?.content, run.delivered);
}

/**
 * Writes Mira's text the way the Work view's field does on every keystroke: into her held version where a conflict
 * holds the text itself (never into a conflict of its draft mark or basis), else as a draft of the text, and as her held
 * version where another conflict locks the string.
 *
 * @param client - Mira
 * @param entry - the string
 * @param locale - the language
 * @param text - the field's text
 * @returns what happened, for the log
 */
function writeLikeTheField(client: Client, entry: string, locale: string, text: string): string {
  const handle = handleOf(client);
  const held = cellTextConflict(handle.conflicts, entry, locale);
  if (held !== undefined) {
    held.setMine(held.path.length >= 5 ? text : { ...(held.mine as object), text });
    return `held ${held.refused === true ? "refused" : "conflict"} edited`;
  }
  const outcome = handle.change((table) => setText(table, entry, locale, text, { draft: true }), { coalesce: `text ${entry} ${locale}` });
  if (outcome === "locked") {
    return `locked, ${holdCellText(handleOf(client), handle.content.entries.find((each) => each.id === entry) ?? { id: entry, key: "", texts: {} }, locale, text)}`;
  }
  return outcome;
}

/**
 * Takes one random step.
 *
 * @param run - the run
 * @returns a promise that settles when the step is done
 */
async function step(run: Run): Promise<void> {
  const mira = run.clients[0] as Client;
  const ada = run.clients[1] as Client;
  const clock = mira.host.clock;
  const say = (who: Client, line: string): void => {
    run.log.push(`${who.name}: ${line}`);
  };
  const roll = run.random.below(20);
  if (roll < 8) {
    // A keystroke. A new text is begun only where the view shows it editable; typing on goes on until the view
    // learns that the language is read-only now.
    let typing = run.typing;
    if (typing !== null && !viewAllows(run, typing.entry, typing.locale)) {
      say(mira, `the field of ${typing.locale} turns read-only; typing stops`);
      run.typing = null;
      return;
    }
    if (typing === null || run.random.below(6) === 0) {
      const entry = run.random.pick(ENTRIES);
      const locale = run.random.pick(LANGUAGES);
      if (!viewAllows(run, entry, locale)) {
        say(mira, `would type into ${locale}, but it is read-only for her`);
        run.typing = null;
        return;
      }
      typing = { entry, locale, token: `t${String(++run.tokens)}`, letters: "" };
      run.typing = typing;
    } else {
      typing.letters += String.fromCharCode(97 + run.random.below(26));
    }
    const text = typing.token + typing.letters;
    const current = typing;
    let result = "";
    own(run, mira, () => {
      result = writeLikeTheField(mira, current.entry, current.locale, text);
    });
    run.typed.add(text);
    say(mira, `types ${current.entry.slice(-1)}.${current.locale} = ${text} -> ${result}`);
  } else if (roll < 10) {
    say(mira, "save");
    await handleOf(mira).flush();
  } else if (roll === 10) {
    say(mira, "time passes");
    await clock.advance([DOCUMENT_TIMING.quietMs, DOCUMENT_TIMING.maxDelayMs, DOCUMENT_TIMING.retryMaxMs][run.random.below(3)] as number);
  } else if (roll === 11) {
    run.rule = run.known + 1 + run.random.below(RULES.length - 1);
    applyRule(run);
    say(mira, `the server's rule changes: she may change ${JSON.stringify(RULES[run.rule % RULES.length])}; her browser does not know yet`);
  } else if (roll === 12) {
    run.known = run.rule;
    mira.host.setEffectiveAccess(accessOf(run.known));
    say(mira, "her browser learns the rule");
  } else if (roll === 13) {
    const handle = handleOf(mira);
    const conflict = handle.conflicts[run.random.below(Math.max(1, handle.conflicts.length))];
    if (conflict === undefined) {
      say(mira, "nothing held to decide");
    } else if (run.random.below(2) === 0) {
      say(mira, `uses the saved one at ${conflict.place}${conflict.refused === true ? " (refused)" : ""}`);
      own(run, mira, () => conflict.takeTheirs());
      run.typing = null;
    } else {
      say(mira, `tries hers again at ${conflict.place}${conflict.refused === true ? " (refused)" : ""}`);
      own(run, mira, () => conflict.keepMine());
    }
  } else if (roll < 16) {
    const entry = run.random.pick(ENTRIES);
    const locale = run.random.pick(LANGUAGES);
    // Now and then she clears a translation, so its next text is a whole new text object again.
    const text = locale !== "en" && run.random.below(4) === 0 ? "" : `ada${String(++run.tokens)}`;
    const outcome = handleOf(ada).change((table) => setText(table, entry, locale, text));
    await handleOf(ada).flush();
    say(ada, `writes ${entry.slice(-1)}.${locale} = ${text} -> ${outcome}, saved`);
  } else if (roll === 16) {
    say(mira, "the next save fails on the network");
    mira.host.server.failNext("save", { problem: "network" });
  } else if (roll === 17) {
    say(mira, `restores the backup: ${mira.store.getSnapshot().backup === null ? "none" : "offered"}`);
    await mira.store.restoreBackup();
  } else if (roll === 18) {
    say(mira, "re-reads");
    await mira.store.refresh();
  } else {
    say(mira, "reloads without saving");
    run.typing = null;
    await mira.registry.close(DOCUMENT, { save: false });
    openStore(mira);
    await clock.advance(DOCUMENT_TIMING.leaseMs);
  }
  await clock.advance(0);
  noteDelivered(run);
}

/**
 * Checks what must hold after every step.
 *
 * @param run - the run
 */
function check(run: Run): void {
  const mira = run.clients[0] as Client;
  const kept = keptBy(mira);
  for (const token of run.typed) {
    if (!run.released.has(token) && !run.delivered.has(token) && !kept.has(token)) {
      fail(run, `${token}, typed by Mira, was never stored and is neither in what she sees nor in a backup`);
    }
  }
  for (const conflict of handleOf(mira).conflicts) {
    if (conflict.refused === true && conflict.by !== null && conflict.by.username === "mira") {
      fail(run, `Mira's refused text at ${conflict.place} names Mira as the one who changed it`);
    }
    // Typing goes into the text, never into the draft mark or the basis held beside it.
    const leaf = conflict.path[4];
    if (conflict.path.length === 5 && leaf !== "text" && tokensIn(conflict.mine).size > 0) {
      fail(run, `Mira's typing was put into the ${String(leaf)} of ${conflict.place}`);
    }
  }
  const problems = validateTable(handleOf(mira).content, (problem) => `${problem.rule} ${String(problem.value)}`);
  if (problems.length > 0) {
    fail(run, `Mira's table broke its rules: ${problems.map((problem) => problem.message).join("; ")}`);
  }
  if (run.known === run.rule) {
    for (const language of LANGUAGES) {
      const shown = viewAllows(run, ENTRIES[0] as string, language);
      if (handleOf(mira).canEdit && shown === serverRefuses(run, language)) {
        fail(run, `the view shows ${language} ${shown ? "editable" : "read-only"}, but the server ${shown ? "refuses" : "accepts"} it`);
      }
    }
  }
}

/**
 * Lifts every rule and lets everything come to rest: Mira tries every held text again; then both hold the server's
 * content, nothing unsaved, and every value she typed and did not take away herself is stored or was stored.
 *
 * @param run - the run
 * @returns a promise that settles when the run is checked
 */
async function rest(run: Run): Promise<void> {
  const mira = run.clients[0] as Client;
  const clock = mira.host.clock;
  run.rule = RULES.indexOf("all");
  run.known = run.rule;
  applyRule(run);
  mira.host.setEffectiveAccess(null);
  for (let round = 0; round < 30; round++) {
    run.log.push(`rest ${String(round + 1)}`);
    for (const client of run.clients) {
      const conflict = handleOf(client).conflicts[0];
      if (conflict !== undefined) {
        run.log[run.log.length - 1] += `, ${client.name} keeps hers at ${conflict.place}`;
        own(run, client, () => conflict.keepMine());
      }
      if (handleOf(client).conflicts.length === 0 && client.store.getSnapshot().backup !== null) {
        run.log[run.log.length - 1] += `, ${client.name} restores`;
        await client.store.restoreBackup();
      }
      await handleOf(client).flush();
      await client.store.refresh();
    }
    await clock.advance(DOCUMENT_TIMING.retryMaxMs);
    noteDelivered(run);
    check(run);
    // The table type reads stored content through its parser, which drops earlier sources no basis names any more.
    const server = parseTable(mira.host.server.get(DOCUMENT)?.content);
    if (
      run.clients.every(
        (client) =>
          handleOf(client).conflicts.length === 0
          && handleOf(client).saveState.status === "saved"
          && client.store.getSnapshot().backup === null
          && isDeepStrictEqual(JSON.parse(JSON.stringify(handleOf(client).content)), JSON.parse(JSON.stringify(server))),
      )
    ) {
      return;
    }
  }
  fail(run, `no rest after 30 rounds: ${run.clients.map((client) => `${client.name} ${handleOf(client).saveState.status}, ${String(handleOf(client).conflicts.length)} held`).join("; ")}`);
}

describe("a translator limited to some languages, while the rules change mid-edit", () => {
  /** The seeds: 1 to 60 in the long run, the first 20 of them in the gate. */
  const SEEDS = seedRange(1, 60, 20);
  /** The steps of each run. */
  const STEPS = 120;

  for (const seed of SEEDS) {
    test(`seed ${String(seed)}: nothing she typed vanishes, refusals never name her, the view agrees with the server, everyone ends alike`, { timeout: patience(30_000) }, async () => {
      const run = start(seed);
      await (run.clients[0] as Client).host.clock.advance(0);
      for (let count = 0; count < STEPS; count++) {
        await step(run);
        check(run);
      }
      await rest(run);
    });
  }

  test("the sweep reaches what it is about: typing on after the rule changed, refused saves and held refused texts", { timeout: patience(60_000) }, async () => {
    let refusals = 0;
    let held = 0;
    let typedIntoLost = 0;
    let newTextsHeld = 0;
    for (let seed = 1; seed <= 6; seed++) {
      const run = start(seed);
      for (let count = 0; count < STEPS; count++) {
        const typing = run.typing;
        await step(run);
        if (typing !== null && run.typing === typing && serverRefuses(run, typing.locale) && run.known !== run.rule) {
          typedIntoLost++;
        }
        held += handleOf(run.clients[0] as Client).conflicts.some((conflict) => conflict.refused === true) ? 1 : 0;
        newTextsHeld += handleOf(run.clients[0] as Client).conflicts.some((conflict) => conflict.refused === true && conflict.path.length === 4 && conflict.theirs === undefined) ? 1 : 0;
      }
      refusals += (run.clients[0] as Client).host.server.saves.filter((save) => save.problem === "write-refused").length;
    }
    assert.ok(typedIntoLost >= 3, `she typed into a language she had just lost only ${String(typedIntoLost)} times in six runs`);
    assert.ok(refusals >= 3, `only ${String(refusals)} refused saves in six runs`);
    assert.ok(held >= 10, `refused texts were held after only ${String(held)} steps in six runs`);
    assert.ok(newTextsHeld >= 3, `a refused new text was held whole after only ${String(newTextsHeld)} steps in six runs`);
  });

  test("the first text of a language, refused, is held whole: nothing partial is stored and the save never breaks", { timeout: patience(10_000) }, async () => {
    const run = start(0);
    const mira = run.clients[0] as Client;
    const clock = mira.host.clock;
    const entry = ENTRIES[3] as string;
    run.rule = 0; // only Japanese
    applyRule(run);
    writeLikeTheField(mira, entry, "de", "t1");
    writeLikeTheField(mira, entry, "de", "t1x");
    await clock.advance(DOCUMENT_TIMING.quietMs);
    await clock.advance(DOCUMENT_TIMING.quietMs);
    const stored = parseTable(mira.host.server.get(DOCUMENT)?.content);
    assert.deepEqual(Object.keys(stored.entries[3]?.texts ?? {}), ["en"], "no German text object, empty or not, was stored");
    const handle = handleOf(mira);
    assert.notEqual(handle.saveState.status, "failed");
    const held = handle.conflicts.filter((conflict) => conflict.refused === true);
    assert.equal(held.length, 1);
    assert.deepEqual(held[0]?.path, ["entries", { id: entry }, "texts", "de"]);
    assert.equal((held[0]?.mine as { text?: string }).text, "t1x");
    // Typing on goes into the held text.
    writeLikeTheField(mira, entry, "de", "t1xy");
    assert.equal((handleOf(mira).conflicts[0]?.mine as { text?: string }).text, "t1xy");
    // German is hers again: "Try mine again" stores the whole text.
    run.rule = 3;
    applyRule(run);
    handleOf(mira).conflicts[0]?.keepMine();
    await handleOf(mira).flush();
    await clock.advance(DOCUMENT_TIMING.quietMs);
    assert.equal(textOf(parseTable(mira.host.server.get(DOCUMENT)?.content).entries[3] as never, "de"), "t1xy");
  });

  test("a text typed on after the rule took its language away is held as refused, kept across a reload, and stored once she may again", { timeout: patience(10_000) }, async () => {
    const run = start(0);
    const mira = run.clients[0] as Client;
    const clock = mira.host.clock;
    const entry = ENTRIES[0] as string;
    // No rule yet: German is hers, and she starts typing.
    run.rule = 3; // no rule
    run.known = 3;
    applyRule(run);
    mira.host.setEffectiveAccess(null);
    assert.equal(viewAllows(run, entry, "de"), true);
    writeLikeTheField(mira, entry, "de", "t1");
    // The server takes German away; the browser does not know yet, and she types on.
    run.rule = 0;
    applyRule(run);
    writeLikeTheField(mira, entry, "de", "t1x");
    await clock.advance(DOCUMENT_TIMING.quietMs);
    await clock.advance(DOCUMENT_TIMING.quietMs);
    const stored = mira.host.server.get(DOCUMENT)?.content as TranslationTable;
    assert.equal(textOf(stored.entries[0] as never, "de"), "s1de", "nothing of hers was stored in German");
    const refused = handleOf(mira).conflicts.filter((conflict) => conflict.refused === true);
    assert.ok(refused.some((conflict) => conflict.mine === "t1x"), "her text is held as refused");
    // Now the browser learns it: German shows read-only.
    run.known = 0;
    mira.host.setEffectiveAccess(accessOf(0));
    assert.equal(viewAllows(run, entry, "de"), false);
    assert.equal(viewAllows(run, entry, "ja"), true);
    // A reload keeps it.
    await mira.registry.close(DOCUMENT, { save: false });
    openStore(mira);
    await clock.advance(DOCUMENT_TIMING.leaseMs);
    await mira.store.restoreBackup();
    await clock.advance(DOCUMENT_TIMING.quietMs);
    assert.ok(handleOf(mira).conflicts.some((conflict) => conflict.refused === true && conflict.mine === "t1x"));
    // German is hers again: "Try mine again" stores it.
    run.rule = 3;
    run.known = 3;
    applyRule(run);
    mira.host.setEffectiveAccess(null);
    for (const conflict of handleOf(mira).conflicts) {
      conflict.keepMine();
    }
    await handleOf(mira).flush();
    await clock.advance(DOCUMENT_TIMING.quietMs);
    const after = mira.host.server.get(DOCUMENT)?.content as TranslationTable;
    assert.equal(textOf(after.entries[0] as never, "de"), "t1x");
  });
});
