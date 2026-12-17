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

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { SaveState } from "@parison/module-sdk";

import { en } from "../../i18n/locales/en/index.ts";
import { saveDisplay, tabMark } from "./saveState.ts";

describe("saveDisplay", () => {
  it("maps every state and reason", () => {
    const cases: [SaveState, string, string | null, string][] = [
      [{ status: "saved" }, "saved", "savedHint", "calm"],
      [{ status: "pending" }, "pending", "pendingHint", "unsaved"],
      [{ status: "saving" }, "saving", "savingHint", "busy"],
      [{ status: "review" }, "review", "reviewHint", "attention"],
      [{ status: "failed", message: "x", retryable: true }, "failed", "failedRetryingHint", "problem"],
      [{ status: "failed", message: "x", retryable: false }, "failed", "failedHint", "problem"],
      [{ status: "signedOut" }, "signedOut", "signedOutHint", "attention"],
      [{ status: "readOnly", reason: "role", message: null }, "readOnly", "roleHint", "muted"],
      [{ status: "readOnly", reason: "moduleUpdated", message: null }, "moduleUpdated", "moduleUpdatedHint", "attention"],
      [{ status: "readOnly", reason: "gone", message: null }, "gone", "goneHint", "attention"],
      [{ status: "readOnly", reason: "otherTab", message: null }, "otherTab", "otherTabHint", "muted"],
      [{ status: "readOnly", reason: "moduleUnavailable", message: "fix 2" }, "moduleUnavailable", "moduleUnavailableHint", "problem"],
    ];
    for (const [state, label, hint, tone] of cases) {
      const display = saveDisplay(state);
      assert.equal(display.label, label, JSON.stringify(state));
      assert.equal(display.hint, hint, JSON.stringify(state));
      assert.equal(display.tone, tone, JSON.stringify(state));
      assert.ok(label in en.save, `en.save has ${label}`);
      assert.ok(hint === null || hint in en.save, `en.save has ${String(hint)}`);
    }
  });

  it("makes a failed save a problem with its reason and a retry, never a quiet state", () => {
    for (const retryable of [true, false]) {
      const display = saveDisplay({ status: "failed", message: "Server down", retryable });
      assert.equal(display.tone, "problem");
      assert.equal(display.message, "Server down");
      assert.equal(display.retry, true, "saving again is offered also while the store retries by itself");
    }
    assert.equal(saveDisplay({ status: "saved" }).retry, false);
    assert.equal(saveDisplay({ status: "pending" }).retry, false);
  });

  it("carries the store's message for failures and unavailable modules", () => {
    assert.equal(saveDisplay({ status: "readOnly", reason: "moduleUnavailable", message: "fix 2 failed" }).message, "fix 2 failed");
    assert.equal(saveDisplay({ status: "saved" }).message, null);
  });

  it("offers a reload only after a module update", () => {
    assert.equal(saveDisplay({ status: "readOnly", reason: "moduleUpdated", message: null }).reload, true);
    assert.equal(saveDisplay({ status: "readOnly", reason: "gone", message: null }).reload, false);
  });

  it("says offline for every state that going online would change, and keeps read-only and review states", () => {
    const offline = { offline: true };
    const editable: SaveState[] = [
      { status: "saved" },
      { status: "pending" },
      { status: "saving" },
      { status: "failed", message: "Network", retryable: true },
    ];
    for (const state of editable) {
      const display = saveDisplay(state, offline);
      assert.equal(display.label, "offline", JSON.stringify(state));
      assert.equal(display.tone, "offline");
      assert.equal(display.retry, false, "saving again cannot work offline");
    }
    assert.ok("offline" in en.save && "offlineHint" in en.save);
    assert.equal(saveDisplay({ status: "readOnly", reason: "role", message: null }, offline).label, "readOnly");
    assert.equal(saveDisplay({ status: "review" }, offline).label, "review");
    assert.equal(saveDisplay({ status: "signedOut" }, offline).label, "signedOut");
  });

  it("shows unknown states and reasons the way the contract asks", () => {
    const later = { status: "syncing" } as unknown as SaveState;
    assert.equal(saveDisplay(later).label, "saving");
    const reason = { status: "readOnly", reason: "archived", message: null } as unknown as SaveState;
    assert.equal(saveDisplay(reason).label, "moduleUnavailable");
  });
});

describe("tabMark", () => {
  it("marks a failed save as a problem, before unsaved changes", () => {
    assert.equal(tabMark({ status: "failed", message: "x", retryable: true }, true), "problem");
    assert.equal(tabMark({ status: "pending" }, true), "unsaved");
    assert.equal(tabMark({ status: "saving" }, true), "unsaved");
    assert.equal(tabMark({ status: "saved" }, false), null);
  });
});
