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
 * The problem lists against the real server: the REST reads, and what tells the lists to read again.
 *
 * @packageDocumentation
 */

import type { ListedProblem, ListedProblemFix, ProblemSeverity } from "@parison/module-sdk";
import type { HostClock, LiveHost } from "@parison/module-sdk/host";
import { isLegalAgreementRequired } from "@parison/module-sdk/host";
import i18next from "i18next";

import { ApiError, request } from "@/api/client";

import { messageIn } from "./language.ts";
import { createProblemStore, GoneError, type ProblemAnswer, type ProblemRequests, type ProblemStore } from "./store.ts";

/** A problem as the server sends it. */
interface ServerProblem {
  readonly source: string;
  readonly code: string;
  readonly severity: string;
  readonly message: string;
  readonly translations?: Readonly<Record<string, string>> | null;
  readonly documentId: string;
  readonly documentName: string;
  readonly part?: string | null;
  readonly path: string;
  readonly fixes?: readonly { readonly title: string; readonly action: string; readonly input?: string | null }[];
  readonly documentVersion: number;
  readonly computedAt?: string | null;
}

/** A list as the server sends it. */
interface ServerListing {
  readonly problems: readonly ServerProblem[];
  readonly checking: boolean;
}

/**
 * Returns the path of a list.
 *
 * @param projectId - the project
 * @param documentId - one document, or `null` for the whole project
 * @returns the path
 */
export function problemsPath(projectId: string, documentId: string | null): string {
  const project = `/api/v1/projects/${encodeURIComponent(projectId)}`;
  return documentId === null ? `${project}/problems` : `${project}/documents/${encodeURIComponent(documentId)}/problems`;
}

/**
 * Reads a severity, taking anything unknown as the mildest.
 *
 * @param severity - the server's word
 * @returns the severity
 */
function severityOf(severity: string): ProblemSeverity {
  return severity === "error" || severity === "warning" ? severity : "info";
}

/**
 * Reads a fix's input, which the server sends as JSON text.
 *
 * @param input - the text, or nothing
 * @returns the input, or `null` when there is none or it does not parse
 */
function inputOf(input: string | null | undefined): unknown {
  if (input === null || input === undefined) {
    return null;
  }
  try {
    return JSON.parse(input) as unknown;
  } catch {
    return null;
  }
}

/**
 * Turns the server's problem into the shape views read, its message in the person's language when its check
 * translated it.
 *
 * @param problem - the server's problem
 * @param language - the tag of the language the person chose; the shell's current language by default
 * @returns the problem
 */
export function listedProblem(problem: ServerProblem, language: string = i18next.language): ListedProblem {
  const fixes: ListedProblemFix[] = (problem.fixes ?? []).map((fix) => Object.freeze({ title: fix.title, action: fix.action, input: inputOf(fix.input) }));
  return Object.freeze({
    source: problem.source,
    code: problem.code,
    severity: severityOf(problem.severity),
    message: messageIn(problem.message, problem.translations, language),
    documentId: problem.documentId,
    documentName: problem.documentName,
    part: problem.part ?? null,
    path: problem.path,
    fixes: Object.freeze(fixes),
    documentVersion: problem.documentVersion,
    computedAt: problem.computedAt ?? null,
  });
}

/**
 * The reads against the server: a document or project that is not there for the person reads as gone. One refused until
 * the person agrees to the server's legal documents is not gone, only failed, and is read again once they agreed.
 */
export const SERVER_PROBLEMS: ProblemRequests = {
  async read(projectId, documentId, signal) {
    try {
      const listing = await request<ServerListing>("GET", problemsPath(projectId, documentId), undefined, signal);
      return { problems: listing.problems.map((problem) => listedProblem(problem)), checking: listing.checking } satisfies ProblemAnswer;
    } catch (error) {
      if (error instanceof ApiError && (error.status === 404 || error.status === 403 || error.status === 410) && !isLegalAgreementRequired(error.status, error.type)) {
        throw new GoneError();
      }
      throw error;
    }
  },
};

/**
 * Makes the problem lists of a new user's bridge against the server.
 *
 * @param clock - the timers for reading again while checks run
 * @returns the lists
 */
export function createShellProblems(clock?: Pick<HostClock, "schedule">): ProblemStore {
  return createProblemStore({ requests: SERVER_PROBLEMS, ...(clock === undefined ? {} : { clock }) });
}

/**
 * Reads every followed list again when the person switches the shell's language, so each message reads in the new
 * language.
 *
 * @param lists - the lists
 * @param i18n - where language switches are heard; the shell's i18next instance
 * @returns a function that stops following
 */
export function refreshProblemsOnLanguage(
  lists: Pick<ProblemStore, "refreshAll">,
  i18n: Pick<typeof i18next, "on" | "off"> = i18next,
): () => void {
  const switched = (): void => lists.refreshAll();
  i18n.on("languageChanged", switched);
  return () => i18n.off("languageChanged", switched);
}

/**
 * Reads every followed list again whenever the live channel is back after it was down, and when the window comes
 * back to the front: stores of documents not open here, and folders that now hide documents, are told by nothing else.
 *
 * @param live - the live channel
 * @param lists - the lists
 * @param target - where focus is heard; the window in a browser
 * @returns a function that stops following
 */
export function refreshProblemsWhenBack(
  live: Pick<LiveHost, "status" | "subscribeStatus">,
  lists: Pick<ProblemStore, "refreshAll">,
  target: Pick<EventTarget, "addEventListener" | "removeEventListener"> | null = typeof window === "undefined" ? null : window,
): () => void {
  let online = live.status() === "online";
  let everOnline = online;
  const stopLive = live.subscribeStatus(() => {
    const now = live.status() === "online";
    if (now && !online && everOnline) {
      lists.refreshAll();
    }
    everOnline ||= now;
    online = now;
  });
  const focused = (): void => lists.refreshAll();
  target?.addEventListener("focus", focused);
  return () => {
    stopLive();
    target?.removeEventListener("focus", focused);
  };
}
