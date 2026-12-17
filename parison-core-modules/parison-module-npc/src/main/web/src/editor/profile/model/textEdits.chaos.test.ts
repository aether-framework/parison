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
 * Drives the texts of a few characters with seeded random sequences against a model server that refuses, delays and
 * reorders writes, trashes and restores characters, renames their keys and lets other people write, and checks after
 * every step that no text the person typed is lost: it is either what the server holds, or it is still the person's
 * value in the editor. Esc drops only the edit it ends. Once everything settles and the person retries, the server
 * holds every text the person kept. A text someone else stored is never written over unless the person saw it when
 * they began to type, or asked to write again.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { TextEdits } from "./textEdits.ts";
import type { TextActions, TextSlot, WriteInput, WrittenText } from "./textEdits.ts";

/** The seeds of the long run. */
const SEEDS = 500;

/** The seeds of this run. */
const RUN = seedRange(1, SEEDS, 40);

/** Steps per sequence. */
const STEPS = 220;

/** The characters of the run. */
const OWNERS = ["c1", "c2", "c3"] as const;

/** The text slots. */
const SLOTS: readonly TextSlot[] = ["name", "description"];

/**
 * Makes a seeded source of numbers in [0, 1) (mulberry32).
 *
 * @param seed - the seed
 * @returns the source
 */
function prng(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** One character on the model server. */
interface ServerOwner {
  /** Whether it is outside the trash. */
  present: boolean;
  /** Whether its rows carry the trash mark. */
  retired: boolean;
  /** Its export key; renaming it never touches a text. */
  key: string;
  /** Its texts by slot. */
  readonly texts: Map<TextSlot, string>;
}

/** A call on its way to the model server. */
interface Call {
  /** Runs the call on the server and settles its promise. */
  readonly deliver: () => void;
}

/** The model server: the character text actions, with refusals, delays and other people. */
class ModelServer implements TextActions {
  /** The characters by id. */
  readonly owners = new Map<string, ServerOwner>();
  /** Calls not delivered yet. */
  readonly calls: Call[] = [];
  /** The chance that Translation refuses a write for no reason the editor knows. */
  refuseChance = 0.15;
  /** Called when a write of the person's is stored, with its owner, slot and text. */
  onStored: (owner: string, slot: TextSlot, text: string) => void = () => {
    // Nobody listens until a run sets this.
  };
  /** Called before a write of the person's replaces a text, with its owner, slot and the text that goes. */
  onReplace: (owner: string, slot: TextSlot, text: string) => void = () => {
    // Nobody listens until a run sets this.
  };
  /** The source of chance. */
  private readonly random: () => number;

  /**
   * Creates the server.
   *
   * @param random - the source of chance
   */
  constructor(random: () => number) {
    this.random = random;
    for (const owner of OWNERS) {
      this.owners.set(owner, { present: true, retired: false, key: owner, texts: new Map() });
    }
  }

  /**
   * Writes a text, once the call is delivered.
   *
   * @param input - the input
   * @returns the row as written
   */
  write(input: WriteInput): Promise<WrittenText> {
    return new Promise((resolve, reject) => {
      this.calls.push({
        deliver: () => {
          const owner = this.owners.get(input.character);
          if (owner === undefined || !owner.present) {
            reject(new Error(`There is no such character or archetype outside the trash, so nothing was changed. Your text: "${input.text}"`));
            return;
          }
          if (owner.retired && owner.texts.has(input.slot)) {
            reject(new Error(`The text is in the trash. Your text: "${input.text}"`));
            return;
          }
          const current = owner.texts.get(input.slot) ?? null;
          if (current !== null && input.base !== undefined && input.base !== current && input.text !== current) {
            reject(new Error(`Someone else changed the text. Your text: "${input.text}"`));
            return;
          }
          if (this.random() < this.refuseChance) {
            reject(new Error(`Translation refused the text. Your text: "${input.text}"`));
            return;
          }
          if (current !== null && current !== input.text) this.onReplace(input.character, input.slot, current);
          owner.texts.set(input.slot, input.text);
          this.onStored(input.character, input.slot, input.text);
          resolve({ key: `${owner.key}.${input.slot}`, text: input.text, linked: current === null });
        },
      });
    });
  }

  /**
   * Takes the trash mark from a character's rows, once the call is delivered.
   *
   * @param character - the character
   * @returns how many rows were marked
   */
  restoreTexts(character: string): Promise<{ readonly texts: number }> {
    return new Promise((resolve, reject) => {
      this.calls.push({
        deliver: () => {
          const owner = this.owners.get(character);
          if (owner === undefined || !owner.present) {
            reject(new Error("There is no such character or archetype outside the trash, so nothing was changed."));
            return;
          }
          const texts = owner.retired ? owner.texts.size : 0;
          owner.retired = false;
          resolve({ texts });
        },
      });
    });
  }

  /**
   * Delivers one waiting call, chosen at random, so answers come back in any order.
   *
   * @returns whether a call was delivered
   */
  deliverOne(): boolean {
    if (this.calls.length === 0) return false;
    const at = Math.floor(this.random() * this.calls.length);
    const [call] = this.calls.splice(at, 1);
    call?.deliver();
    return true;
  }
}

/**
 * Lets every settled promise run its continuations.
 */
async function drain(): Promise<void> {
  for (let round = 0; round < 6; round += 1) {
    await new Promise<void>((resolve) => setImmediate(resolve));
  }
}

/**
 * Returns the field key of the model.
 *
 * @param owner - the character
 * @param slot - the slot
 * @returns the key
 */
function keyOf(owner: string, slot: TextSlot): string {
  return `${owner}/${slot}`;
}

for (const seed of RUN) {
  test(`no typed text is lost while writes are refused, delayed and reordered, seed ${String(seed)} (${seedsTitle(RUN, SEEDS)})`, async () => {
    const random = prng(seed);
    const server = new ModelServer(random);
    const edits = new TextEdits(server);
    /** The person's own text per field that the server does not hold yet, or absent for none. */
    const mine = new Map<string, string>();
    /** The person's own text when the running edit of a field began. */
    const atBegin = new Map<string, string | undefined>();
    /** The text per field the person saw when they began to type or asked to write again, or their own last one. */
    const seen = new Map<string, string | null>();
    const trail: string[] = [];
    server.onReplace = (owner, slot, text) => {
      assert.equal(text, seen.get(keyOf(owner, slot)), `a text of ${keyOf(owner, slot)} the person never saw is written over after ${trail.slice(-12).join(" → ")}`);
    };
    server.onStored = (owner, slot, text) => {
      seen.set(keyOf(owner, slot), text);
      if (mine.get(keyOf(owner, slot)) === text && !edits.field(owner, slot).editing) mine.delete(keyOf(owner, slot));
    };
    const pick = <T>(list: readonly T[]): T => list[Math.floor(random() * list.length)] as T;
    const check = (): void => {
      for (const owner of OWNERS) {
        for (const slot of SLOTS) {
          const expected = mine.get(keyOf(owner, slot));
          if (expected === undefined) continue;
          const held = server.owners.get(owner)?.texts.get(slot);
          const field = edits.field(owner, slot);
          assert.ok(held === expected || field.draft === expected,
            `the typed text ${JSON.stringify(expected)} of ${keyOf(owner, slot)} is neither stored (${JSON.stringify(held)}) nor kept `
            + `(${JSON.stringify(field.draft)}) after ${trail.slice(-12).join(" → ")}`);
          if (held !== expected) assert.equal(edits.shown(owner, slot), expected, "a kept text is what the field shows");
        }
      }
    };
    for (let step = 0; step < STEPS; step += 1) {
      const owner = pick(OWNERS);
      const slot = pick(SLOTS);
      const key = keyOf(owner, slot);
      const field = edits.field(owner, slot);
      const roll = random();
      if (roll < 0.3) {
        if (!field.editing) {
          edits.begin(owner, slot);
          atBegin.set(key, mine.get(key));
        }
        if (field.draft === null) seen.set(key, field.stored);
        const text = `${pick(["Mira", "Tom", "Old Bert", "", "Ænne", "Mira"])}${String(Math.floor(random() * 4))}`;
        edits.type(owner, slot, text);
        mine.set(key, text);
        trail.push(`type ${key} ${text}`);
      } else if (roll < 0.45) {
        if (field.editing) {
          edits.commit(owner, slot);
          trail.push(`commit ${key}`);
          // A committed text equal to what the server already holds asks nothing more.
          if (server.owners.get(owner)?.texts.get(slot) === mine.get(key) && field.sending === null) mine.delete(key);
        }
      } else if (roll < 0.52) {
        if (field.editing) {
          edits.cancel(owner, slot);
          const before = atBegin.get(key);
          if (before === undefined) mine.delete(key);
          else mine.set(key, before);
          trail.push(`esc ${key}`);
        }
      } else if (roll < 0.72) {
        server.deliverOne();
        trail.push("deliver");
      } else if (roll < 0.76) {
        const target = server.owners.get(owner);
        if (target !== undefined && target.present) {
          target.present = false;
          target.retired = true;
          trail.push(`trash ${owner}`);
        }
      } else if (roll < 0.8) {
        const target = server.owners.get(owner);
        if (target !== undefined && !target.present) {
          target.present = true;
          trail.push(`platform-restore ${owner}`);
        }
      } else if (roll < 0.83) {
        const target = server.owners.get(owner);
        if (target !== undefined) target.key = `${owner}_${String(step)}`;
        trail.push(`rename ${owner}`);
      } else if (roll < 0.88) {
        const target = server.owners.get(owner);
        if (target !== undefined) {
          target.texts.set(slot, `Other ${String(step)}`);
          trail.push(`other-writes ${key}`);
        }
      } else if (roll < 0.94) {
        const held = server.owners.get(owner)?.texts.get(slot) ?? null;
        edits.stored(owner, slot, held);
        trail.push(`seen ${key}`);
      } else if (field.refusal !== null && field.sending === null) {
        if (!field.editing) seen.set(key, field.stored);
        edits.retry(owner, slot);
        trail.push(`retry ${key}`);
      }
      await drain();
      check();
    }
    // Quiesce: end every edit, bring everything back from the trash, stop refusing, and retry what was refused.
    server.refuseChance = 0;
    for (const owner of OWNERS) {
      for (const slot of SLOTS) {
        if (edits.field(owner, slot).editing) edits.commit(owner, slot);
      }
    }
    for (let round = 0; round < 40; round += 1) {
      for (const owner of server.owners.values()) owner.present = true;
      while (server.deliverOne()) await drain();
      await drain();
      for (const owner of OWNERS) {
        for (const slot of SLOTS) {
          const held = server.owners.get(owner)?.texts.get(slot) ?? null;
          edits.stored(owner, slot, held);
          const field = edits.field(owner, slot);
          if (field.refusal !== null && field.sending === null) {
            seen.set(keyOf(owner, slot), field.stored);
            edits.retry(owner, slot);
          }
        }
      }
      check();
    }
    for (const owner of OWNERS) {
      for (const slot of SLOTS) {
        const expected = mine.get(keyOf(owner, slot));
        const held = server.owners.get(owner)?.texts.get(slot);
        if (expected !== undefined) assert.equal(held, expected, `${keyOf(owner, slot)} reaches the server once retried`);
        assert.equal(edits.field(owner, slot).draft, null, `${keyOf(owner, slot)} keeps no draft once stored`);
      }
    }
  });
}
