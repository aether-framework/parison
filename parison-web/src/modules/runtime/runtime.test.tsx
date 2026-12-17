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

import { BACKUP_KEY_PREFIX, type DocumentRead, type DocumentStore } from "@parison/module-sdk/host";
import { afterEach, describe, expect, it, vi } from "vitest";

import i18next from "@/i18n/i18n";
import { toastStore } from "@parison/ui/shell";
import { clearResources } from "@/data/resource";
import {
  closeDocument,
  findDocument,
  flushDocuments,
  moduleRuntime,
  openDocument,
  reloadForUpdate,
  resumeDocuments,
  signOutDocuments,
} from "@/modules/runtime/runtime";
import { tellNotSaved } from "@/modules/view/saveNotice";
import { forgetTexts, keepText, keepTextFor, keptText } from "@/session/keptText";

/**
 * Builds a read of a document.
 *
 * @param id - the document id
 * @param version - its version
 * @returns the read
 */
function seed(id: string, version = 1): DocumentRead {
  return {
    summary: {
      id, module: "acme.maps", type: "map", name: "N", version, dataVersion: 1,
      updatedAt: "2026-11-26T09:00:00Z", updatedBy: null, progress: [], work: [],
    },
    content: { title: "a" },
  };
}

/**
 * Waits.
 *
 * @param ms - how long
 * @returns a promise that settles after it
 */
function wait(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

/**
 * Waits until a condition holds, for at most five seconds.
 *
 * @param condition - the condition
 * @param what - what is waited for, for the failure message
 */
async function until(condition: () => boolean, what: string): Promise<void> {
  for (let attempt = 0; attempt < 100; attempt++) {
    if (condition()) {
      return;
    }
    await wait(50);
  }
  throw new Error(`Timed out waiting for ${what}`);
}

/** Answers a request of the test. */
type Handler = (url: string, init: RequestInit) => Promise<Response>;

/**
 * Answers as a server that is down.
 *
 * @returns a `503`
 */
async function serverDown(): Promise<Response> {
  return new Response(null, { status: 503 });
}

/** Answers the requests of the test. */
let handler: Handler = serverDown;
vi.stubGlobal("fetch", (url: string, init: RequestInit) => handler(url, init));

/**
 * Signs a user in to the runtime as an editor of the project `p1`.
 *
 * @param username - the user
 */
function signIn(username: string): void {
  moduleRuntime().bridge.setUser({ username, displayName: username, administrator: false });
  moduleRuntime().bridge.setRole("p1", "EDITOR");
}

/**
 * Opens a document and waits until this tab owns it.
 *
 * @param id - the document id
 * @returns the store
 */
async function owned(id: string): Promise<DocumentStore> {
  const store = openDocument("p1", seed(id), null);
  await until(() => store.getSnapshot().ownership === "owner" && store.getSnapshot().handle.canEdit, `${id} to be editable`);
  return store;
}

/**
 * Lists the backup keys of a user.
 *
 * @param username - the user
 * @returns the keys
 */
function backupsOf(username: string): string[] {
  return Object.keys(localStorage).filter((key) => key.startsWith(`${BACKUP_KEY_PREFIX}:${username}:`));
}

/**
 * Answers the confirm question the shell shows now.
 *
 * @param confirmed - the answer
 * @returns the question that was answered
 */
async function answer(confirmed: boolean): Promise<{ title: string; description?: string }> {
  await until(() => moduleRuntime().bridge.pendingConfirm() !== null, "the question");
  const pending = moduleRuntime().bridge.pendingConfirm();
  if (pending === null) {
    throw new Error("no question");
  }
  pending.resolve(confirmed);
  return pending.request;
}

afterEach(() => {
  handler = serverDown;
});

describe("the runtime's strings", () => {
  it("explains a request that never reached the server in the interface language", async () => {
    handler = () => Promise.reject(new TypeError("Failed to fetch"));
    const result = await moduleRuntime().bridge.readDocument("p1", "d", null);
    expect(result.kind === "problem" ? result.message : null).toBe(i18next.t("moduleView.network"));
    expect(i18next.t("moduleView.network")).not.toBe("moduleView.network");
  });
});

describe("closing and opening again", () => {
  it("keeps a document that is opened again while its close is still saving open and editable", async () => {
    signIn("ada");
    const store = await owned("race-1");
    let release: (() => void) | null = null;
    let version = 1;
    handler = async (_url, init) => {
      if (init.method === "PUT") {
        if (release === null) {
          // The close's save waits until the document was opened again.
          await new Promise<void>((resolve) => {
            release = resolve;
          });
        }
        const body = JSON.parse(String(init.body)) as { content: unknown };
        version += 1;
        return Response.json({ ...seed("race-1", version), content: body.content });
      }
      return new Response(null, { status: 304 });
    };
    const open = vi.spyOn(moduleRuntime().registry, "open");
    store.getSnapshot().handle.change(() => ({ title: "b" }));
    const closing = closeDocument("race-1");
    await until(() => release !== null, "the save of the close");
    const reopened = openDocument("p1", seed("race-1"), null);
    expect(open).toHaveBeenCalledTimes(1);
    (release as (() => void) | null)?.();
    await closing;
    expect(findDocument("race-1")).toBe(reopened);
    reopened.getSnapshot().handle.change(() => ({ title: "c" }));
    expect(reopened.getSnapshot().handle.content).toEqual({ title: "c" });
    const saves = version;
    flushDocuments();
    await wait(100);
    expect(version, "the shell still holds the reopened document, so saving all saves it at once").toBe(saves + 1);
    await closeDocument("race-1");
  });
});

describe("reloading for an update", () => {
  it("backs every change up as left for an update, so it is restored without asking after the reload", () => {
    const backupAll = vi.spyOn(moduleRuntime().registry, "backupAll");
    const reload = vi.fn();
    vi.stubGlobal("location", { ...window.location, reload });
    try {
      reloadForUpdate();
    } finally {
      vi.unstubAllGlobals();
      vi.stubGlobal("fetch", (url: string, init: RequestInit) => handler(url, init));
    }
    expect(backupAll).toHaveBeenCalledWith("moduleUpdated");
    expect(reload).toHaveBeenCalledTimes(1);
    backupAll.mockRestore();
  });
});

describe("signing out", () => {
  it("asks before it drops changes that could not be saved, and keeps them when the user stays", async () => {
    signIn("bob");
    const store = await owned("logout-1");
    handler = async (_url, init) => (init.method === "PUT" ? new Response("{}", { status: 500 }) : new Response(null, { status: 304 }));
    store.getSnapshot().handle.change(() => ({ title: "precious" }));
    await until(() => backupsOf("bob").length > 0, "the backup");
    const signOut = vi.fn(async () => undefined);
    const outcome = signOutDocuments("bob", signOut);
    const question = await answer(false);
    expect(await outcome).toBe(false);
    expect(question.description).toBe(i18next.t("save.signOutText", { count: 1 }));
    expect(signOut).not.toHaveBeenCalled();
    expect(backupsOf("bob").length).toBeGreaterThan(0);
    expect(findDocument("logout-1")).toBe(store);
    expect(store.getSnapshot().handle.content).toEqual({ title: "precious" });

    let signedOut = false;
    let savesAfterSignOut = 0;
    handler = async (_url, init) => {
      if (init.method === "PUT") {
        savesAfterSignOut += signedOut ? 1 : 0;
        return new Response("{}", { status: 500 });
      }
      return new Response(null, { status: 304 });
    };
    const confirmed = signOutDocuments("bob", async () => {
      await signOut();
      signedOut = true;
    });
    await answer(true);
    expect(await confirmed).toBe(true);
    expect(signOut).toHaveBeenCalledTimes(1);
    expect(savesAfterSignOut, "the stores close without a save that could only fail").toBe(0);
    expect(backupsOf("bob")).toEqual([]);
    expect(findDocument("logout-1")).toBeNull();
  });

  it("asks about strokes and edits of live models the server never answered, and removes them of that person only", async () => {
    signIn("jan");
    const keys = ["outbox.v1:jan:map-1:page:1", "outbox.v1:jan:map-1:page:2", "held.v1:jan:map-2", "inflight.v1:jan:map-1"].map((key) => `parison.live.${key}`);
    const others = "parison.live.outbox.v1:mallory:map-1:page:1";
    [...keys, others].forEach((key) => localStorage.setItem(key, "{}"));
    const kept = signOutDocuments("jan", async () => undefined);
    expect((await answer(false)).description).toBe(i18next.t("save.signOutText", { count: 2 }));
    expect(await kept).toBe(false);
    expect(keys.filter((key) => localStorage.getItem(key) === null)).toEqual([]);
    const confirmed = signOutDocuments("jan", async () => undefined);
    await answer(true);
    expect(await confirmed).toBe(true);
    expect(keys.filter((key) => localStorage.getItem(key) !== null)).toEqual([]);
    expect(localStorage.getItem(others)).toBe("{}");
    localStorage.removeItem(others);
  });

  it("removes the saved values of the signing-out person only", async () => {
    signIn("ida");
    localStorage.setItem("parison.parts.saved.v2:ida:doc-1", "[]");
    localStorage.setItem("parison.parts.saved.v2:mallory:doc-1", "[]");
    expect(await signOutDocuments("ida", vi.fn(async () => undefined))).toBe(true);
    expect(localStorage.getItem("parison.parts.saved.v2:ida:doc-1")).toBeNull();
    expect(localStorage.getItem("parison.parts.saved.v2:mallory:doc-1")).toBe("[]");
  });

  it("removes which conflicts were decided, of the signing-out person only", async () => {
    signIn("ida");
    localStorage.setItem("parison.parts.decided.v1:ida:doc-1", "[]");
    localStorage.setItem("parison.parts.decided.v1:mallory:doc-1", "[]");
    expect(await signOutDocuments("ida", vi.fn(async () => undefined))).toBe(true);
    expect(localStorage.getItem("parison.parts.decided.v1:ida:doc-1")).toBeNull();
    expect(localStorage.getItem("parison.parts.decided.v1:mallory:doc-1")).toBe("[]");
  });

  it("counts the backups of parts and discards them with the others, of the signing-out person only", async () => {
    signIn("ida");
    localStorage.setItem("parison.parts.v2:ida:deleted-board:tab-1:notes/0", "{}");
    localStorage.setItem("parison.parts.v2:mallory:board:tab-1:notes/0", "{}");
    await owned("logout-parts");
    const outcome = signOutDocuments("ida", vi.fn(async () => undefined));
    const question = await answer(true);
    expect(question.description).toBe(i18next.t("save.signOutText", { count: 1 }));
    expect(await outcome).toBe(true);
    expect(localStorage.getItem("parison.parts.v2:ida:deleted-board:tab-1:notes/0")).toBeNull();
    expect(localStorage.getItem("parison.parts.v2:mallory:board:tab-1:notes/0")).toBe("{}");
  });

  it("signs out without asking when everything is saved, and leaves other users' backups alone", async () => {
    signIn("eve");
    localStorage.setItem(`${BACKUP_KEY_PREFIX}:mallory:doc-9`, "{}");
    await owned("logout-3");
    const signOut = vi.fn(async () => undefined);
    expect(await signOutDocuments("eve", signOut)).toBe(true);
    expect(moduleRuntime().bridge.pendingConfirm()).toBeNull();
    expect(signOut).toHaveBeenCalledTimes(1);
    expect(findDocument("logout-3")).toBeNull();
    expect(localStorage.getItem(`${BACKUP_KEY_PREFIX}:mallory:doc-9`)).toBe("{}");
  });

  it("asks about texts that were typed and not saved, keeps them when the user stays, and then removes them", async () => {
    signIn("gil");
    keepTextFor("gil");
    keepText("legal-draft/terms/1", "typed");
    const signOut = vi.fn(async () => undefined);
    const outcome = signOutDocuments("gil", signOut);
    const question = await answer(false);
    expect(question.description).toBe(i18next.t("save.signOutTexts", { count: 1 }));
    expect(await outcome).toBe(false);
    expect(signOut).not.toHaveBeenCalled();
    expect(keptText("legal-draft/terms/1")).toBe("typed");

    const failed = signOutDocuments("gil", async () => {
      throw new Error("network");
    });
    failed.catch(() => undefined);
    await answer(true);
    await expect(failed).rejects.toThrow("network");
    expect(keptText("legal-draft/terms/1"), "still signed in, the text is still there").toBe("typed");

    const confirmed = signOutDocuments("gil", signOut);
    await answer(true);
    expect(await confirmed).toBe(true);
    expect(keptText("legal-draft/terms/1")).toBeNull();
  });

  it("keeps the texts of somebody whose session ran out, and shows them to nobody else", async () => {
    signIn("hal");
    keepTextFor("hal");
    keepText("legal-draft/terms/1", "typed");
    await resumeDocuments("hal");
    expect(keptText("legal-draft/terms/1")).toBe("typed");
    keepTextFor("ida");
    expect(await signOutDocuments("ida", async () => undefined)).toBe(true);
    keepTextFor("hal");
    expect(keptText("legal-draft/terms/1")).toBe("typed");
    forgetTexts();
  });

  it("keeps every store open and editable when the server refuses the logout", async () => {
    signIn("cy");
    const store = await owned("logout-2");
    await expect(signOutDocuments("cy", async () => {
      throw new Error("network");
    })).rejects.toThrow("network");
    store.getSnapshot().handle.change(() => ({ title: "kept" }));
    expect(store.getSnapshot().handle.content).toEqual({ title: "kept" });
    expect(findDocument("logout-2")).toBe(store);
    await closeDocument("logout-2");
  });

  it("answers the questions still waiting with false once signed out", async () => {
    signIn("dan");
    const waiting = moduleRuntime().bridge.confirm({ title: "Remove?", confirmLabel: "Remove" });
    expect(await signOutDocuments("dan", async () => undefined)).toBe(true);
    expect(await waiting).toBe(false);
  });
});

describe("the notice that a document was not saved", () => {
  /**
   * Opens a document whose first save fails, and raises the notice.
   *
   * @param id - the document id
   * @returns the store
   */
  async function failedDocument(id: string): Promise<DocumentStore> {
    toastStore.clear();
    signIn("nia");
    const store = await owned(id);
    handler = async (_url, init) => new Response(init.method === "PUT" ? "{}" : null, { status: init.method === "PUT" ? 500 : 304 });
    store.getSnapshot().handle.change(() => ({ title: "b" }));
    await store.getSnapshot().handle.flush();
    expect(store.getSnapshot().handle.saveState.status).toBe("failed");
    tellNotSaved(store, `${id} was not saved`);
    return store;
  }

  /**
   * Lets every save from now on succeed.
   *
   * @param id - the document id
   * @param during - runs while a save is under way
   */
  function saving(id: string, during: () => void = () => undefined): void {
    let version = 1;
    handler = async (_url, init) => {
      if (init.method !== "PUT") {
        return new Response(null, { status: 304 });
      }
      const body = JSON.parse(String(init.body)) as { content: unknown };
      during();
      version += 1;
      return Response.json({ ...seed(id, version), content: body.content });
    };
  }

  /**
   * Lists the notices that show.
   *
   * @returns their messages
   */
  function notices(): string[] {
    return toastStore.getSnapshot().map((toast) => toast.message);
  }

  it("goes once a later save stored everything, and leaves other notices alone", async () => {
    const store = await failedDocument("notice-1");
    toastStore.show({ message: "other" });
    await store.getSnapshot().handle.flush();
    expect(notices(), "the second try fails too").toEqual(["notice-1 was not saved", "other"]);
    saving("notice-1");
    await store.getSnapshot().handle.flush();
    expect(notices()).toEqual(["other"]);
    await closeDocument("notice-1");
  });

  it("stays while a change made during the save is not stored yet", async () => {
    const store = await failedDocument("notice-2");
    const seen: string[][] = [];
    let typed = false;
    saving("notice-2", () => {
      if (!typed) {
        typed = true;
        store.getSnapshot().handle.change(() => ({ title: "c" }));
      }
    });
    const stop = store.subscribe(() => {
      if (store.getSnapshot().handle.dirty) seen.push(notices());
    });
    await store.getSnapshot().handle.flush();
    await until(() => !store.getSnapshot().handle.dirty, "the second change to be stored");
    stop();
    expect(seen.length).toBeGreaterThan(0);
    expect(seen.every((shown) => shown.includes("notice-2 was not saved"))).toBe(true);
    expect(notices()).toEqual([]);
    await closeDocument("notice-2");
  });

  it("speaks of one document: another one's save does not take it away, and a new failure replaces it", async () => {
    const one = await failedDocument("notice-3");
    const other = await owned("notice-4");
    saving("notice-4");
    other.getSnapshot().handle.change(() => ({ title: "x" }));
    await other.getSnapshot().handle.flush();
    expect(other.getSnapshot().handle.dirty).toBe(false);
    expect(notices()).toEqual(["notice-3 was not saved"]);
    tellNotSaved(one, "notice-3 was not saved, again");
    expect(notices()).toEqual(["notice-3 was not saved, again"]);
    saving("notice-3");
    await one.getSnapshot().handle.flush();
    expect(notices()).toEqual([]);
    await closeDocument("notice-3");
    await closeDocument("notice-4");
  });
});

describe("notices when the person changes", () => {
  it("empties the notices, undo included, when another user signs in", async () => {
    signIn("kai");
    const undo = vi.fn();
    toastStore.show({ message: "Removed", action: { label: "Undo", run: undo } });
    await resumeDocuments("lea");
    expect(toastStore.getSnapshot(), "lea never sees what kai did").toEqual([]);
    expect(undo).not.toHaveBeenCalled();
  });

  it("empties the notices whenever the cache of the person empties, as on sign-out or a 401", () => {
    toastStore.show({ message: "Removed", action: { label: "Undo", run: () => undefined } });
    clearResources();
    expect(toastStore.getSnapshot()).toEqual([]);
  });
});

describe("another user signing in", () => {
  it("closes the previous user's stores with their backups and hands out a new bridge", async () => {
    signIn("fay");
    const store = await owned("switch-1");
    handler = async (_url, init) => (init.method === "PUT" ? new Response("{}", { status: 500 }) : new Response(null, { status: 304 }));
    store.getSnapshot().handle.change(() => ({ title: "fay's" }));
    const previous = moduleRuntime().bridge;
    await resumeDocuments("gus");
    expect(moduleRuntime().bridge).not.toBe(previous);
    expect(findDocument("switch-1")).toBeNull();
    expect(backupsOf("fay").length).toBeGreaterThan(0);
    expect(backupsOf("gus")).toEqual([]);
    expect(moduleRuntime().bridge.hasMessages("parison.documents")).toBe(true);
  });
});
