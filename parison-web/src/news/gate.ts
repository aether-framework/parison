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
 * The gate after the onboarding's: whether a person who lands on a project's start sees the page of what's new
 * first.
 *
 * @packageDocumentation
 */

import { useEffect, useState } from "react";

import { getNews, markReleasesSeen } from "../api/releases.ts";
import type { News } from "../api/types.ts";
import { invalidate, useResource, whenResourcesClear } from "../data/resource.ts";

/**
 * The cache key of a person's news in a project.
 *
 * @param projectId - the project
 * @returns the key
 */
export function newsKey(projectId: string): string {
  return `/api/v1/projects/${projectId}/news`;
}

/**
 * The projects whose entry in this page's life was already decided; the page of news opens at most once per entry.
 * It belongs to the person signed in, so it is forgotten with the cache whenever another person signs in.
 */
const decided = new Set<string>();

whenResourcesClear(() => {
  decided.clear();
});

/** How long the gate waits for the news before it lets the person in, in milliseconds. */
export const NEWS_WAIT_MS = 10_000;

/**
 * Records that the entry into a project was decided, so the page of news does not open again until the page reloads.
 *
 * @param projectId - the project
 */
export function decideEntry(projectId: string): void {
  decided.add(projectId);
}

/**
 * Forgets every decided entry; for tests, and after signing out, though emptying the cache does it as well.
 */
export function forgetEntries(): void {
  decided.clear();
}

/**
 * Where the gate sends a person: wait while it cannot tell, show the page of news first, or let them into the frame.
 */
export type NewsGate = "wait" | "show" | "enter";

/**
 * What the news gate needs to know about the moment.
 */
export interface NewsMoment {
  /** The project in the address, or `undefined` outside a project. */
  readonly projectId: string | undefined;
  /** Whether the person is signed in, past the onboarding gate and on an address the gate guards. */
  readonly active: boolean;
  /** Whether the address is the project's start, not a document or a place. */
  readonly atStart: boolean;
  /** Whether work is open: a document held open, or an update waiting for the reload that saves it. */
  readonly openWork: boolean;
}

/**
 * Decides whether a person entering a project sees the page of news first.
 *
 * @remarks
 * The page opens once per entry into a project, only when the person lands on its start with no work open, and only
 * when the server says so (a highlight concerns them and their switch is on). The first decision counts: a person
 * who entered on a document and goes to the start later is not stopped, the start page's line tells them instead.
 * The gate waits only for the news of that first entry, and for at most {@link NEWS_WAIT_MS}; when the news cannot
 * be read in that time, the person enters and the start page's line tells them later.
 *
 * @param moment - where the person is and what is open
 * @returns the decision
 */
export function useNewsGate(moment: NewsMoment): NewsGate {
  const { projectId, active, atStart, openWork } = moment;
  const open = active && projectId !== undefined && !decided.has(projectId) && atStart && !openWork;
  if (active && projectId !== undefined && !open) {
    decided.add(projectId);
  }
  const news = useResource<News>(open && projectId !== undefined ? newsKey(projectId) : null, () => getNews(projectId ?? ""));
  // The project whose news took too long; a slow server never holds the person out of their project.
  const [late, setLate] = useState<string | null>(null);
  const waiting = open && projectId !== undefined && news.status === "loading";
  useEffect(() => {
    if (!waiting || projectId === undefined) {
      return undefined;
    }
    const timer = setTimeout(() => setLate(projectId), NEWS_WAIT_MS);
    return () => clearTimeout(timer);
  }, [waiting, projectId]);
  if (!open || projectId === undefined) {
    return "enter";
  }
  if (news.status === "loading") {
    if (late === projectId) {
      decided.add(projectId);
      return "enter";
    }
    return "wait";
  }
  if (news.status === "error" || !news.data.page || news.data.highlights.length === 0) {
    decided.add(projectId);
    return "enter";
  }
  return "show";
}

/**
 * Records that a person heard a project's news, on every device, and refreshes what the start page says about it.
 *
 * @remarks
 * Nothing is sent when nobody's news is open. The page of news records only the highlights on its cards, so the quiet
 * entries keep their line on the start page; the changelog records everything that concerns the person in the
 * project. A failure is not shown: the person read the page either way, and the page opens only once per entry.
 *
 * @param projectId - the project the news was read in
 * @param news - the news that was shown
 * @param shown - whether the page of news or the changelog showed it
 * @returns when it was recorded, or could not be
 */
export async function markNewsSeen(projectId: string, news: Pick<News, "owners">, shown: "page" | "changelog"): Promise<void> {
  decided.add(projectId);
  if (news.owners.length === 0) {
    return;
  }
  try {
    await markReleasesSeen(projectId, news.owners, shown === "page");
  } catch {
    // The page is not shown again in this page's life; the next visit asks the server again.
  }
  invalidate(newsKey(projectId));
}
