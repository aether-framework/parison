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
 * The comments of documents as the shell hands them to module views: the server's comment endpoints, and the live
 * channel's announcements of changes.
 *
 * @packageDocumentation
 */

import type { AttachedImage, CommentThreadData, CommentThreadsData, HostComments, LiveCommentChange, LiveHost } from "@parison/module-sdk/host";

import { ApiError, request as sendRequest, uploadForm } from "../../api/client.ts";

/**
 * Returns the path of a document's comments.
 *
 * @param projectId - the project
 * @param documentId - the document
 * @returns the path
 */
function commentsPath(projectId: string, documentId: string): string {
  return `/api/v1/projects/${encodeURIComponent(projectId)}/documents/${encodeURIComponent(documentId)}/comments`;
}

/**
 * Makes the comments of the shell, over the server's endpoints, announced by a live channel.
 *
 * @example
 * ```ts
 * const comments = createShellComments(() => live);
 * const threads = await comments.list(projectId, documentId);
 * ```
 *
 * @param live - returns the live channel, or `null` when there is none; then changes are not announced
 * @param allow - throws when the person who comments is not at the browser; everything is allowed without it
 * @returns the comments
 */
export function createShellComments(live: () => LiveHost | null, allow: () => void = () => undefined): HostComments {
  const request: typeof sendRequest = async (...sent) => {
    allow();
    return sendRequest(...sent);
  };
  return {
    list: (projectId, documentId, signal) => request<CommentThreadsData>("GET", `${commentsPath(projectId, documentId)}?state=all`, undefined, signal),
    thread: async (projectId, documentId, threadId, signal) => {
      try {
        return await request<CommentThreadData>("GET", `${commentsPath(projectId, documentId)}/${encodeURIComponent(threadId)}`, undefined, signal);
      } catch (error) {
        if (error instanceof ApiError && error.status === 404) {
          return null;
        }
        throw error;
      }
    },
    create: (projectId, documentId, body) => request<CommentThreadData>("POST", commentsPath(projectId, documentId), body),
    reply: (projectId, documentId, threadId, body) =>
      request<CommentThreadData>("POST", `${commentsPath(projectId, documentId)}/${encodeURIComponent(threadId)}/replies`, body),
    setResolved: (projectId, documentId, threadId, resolved) =>
      request<CommentThreadData>("POST", `${commentsPath(projectId, documentId)}/${encodeURIComponent(threadId)}/${resolved ? "resolve" : "reopen"}`),
    edit: (projectId, documentId, threadId, commentId, body) =>
      request<CommentThreadData>(
        "PATCH",
        `${commentsPath(projectId, documentId)}/${encodeURIComponent(threadId)}/comments/${encodeURIComponent(commentId)}`,
        body,
      ),
    remove: async (projectId, documentId, threadId, commentId) => {
      const answer = await request<CommentThreadData | undefined>(
        "DELETE",
        `${commentsPath(projectId, documentId)}/${encodeURIComponent(threadId)}/comments/${encodeURIComponent(commentId)}`,
      );
      return answer ?? null;
    },
    attach: async (projectId, documentId, file, name): Promise<AttachedImage> => {
      allow();
      const form = new FormData();
      form.append("file", file, name);
      form.append("name", name);
      const added = await uploadForm<{ readonly id: string; readonly name: string }>(`${commentsPath(projectId, documentId)}/attachments`, form);
      return Object.freeze({ asset: added.id, name: added.name });
    },
    subscribe: (projectId, documentId, listener: (change: LiveCommentChange | null) => void) => {
      const channel = live();
      if (channel === null || typeof channel.subscribeComments !== "function") {
        return () => undefined;
      }
      return channel.subscribeComments(projectId, documentId, listener);
    },
  };
}
