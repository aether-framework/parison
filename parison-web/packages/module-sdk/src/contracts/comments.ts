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
 * The shapes of comments on documents: threads with replies, open or resolved, each about the whole document or
 * pinned to a place the document's module defines.
 *
 * @packageDocumentation
 */

import type { AgentReference } from "./agents.ts";
import type { LiveCommentChange } from "./live.ts";

/**
 * The longest text of a comment, in characters.
 *
 * @category Collaboration
 */
export const COMMENT_MAX_LENGTH = 10_000;

/**
 * The most images one comment shows.
 *
 * @category Collaboration
 */
export const COMMENT_MAX_IMAGES = 8;

/**
 * An anchor as the server stores it: the payload of the type the document's module declares.
 *
 * @example
 * ```ts
 * const anchor: StoredAnchor = { $payload: "core.map:comment-region", version: 1, data: { marks: [] } };
 * ```
 *
 * @category Collaboration
 */
export interface StoredAnchor {
  /** The payload type, `<module id>:<name>`. */
  readonly $payload: string;
  /** The data version the data is in. */
  readonly version: number;
  /** The module's data. */
  readonly data: unknown;
}

/**
 * Someone who wrote or resolved a comment.
 *
 * @category Collaboration
 */
export interface CommentPerson {
  /** The login name. */
  readonly username: string;
  /** The name other users see. */
  readonly displayName: string;
  /** The person's place among the project's members, which picks their color; `null` for someone who left. */
  readonly colorIndex: number | null;
  /**
   * The agent that wrote the comment for the person; absent when the person wrote it. Name the author with
   * `actorName`, which shows everyone "Aiko (via Claude)", or "Claude (for Aiko)" when the agent appears as its own
   * participant.
   */
  readonly agent?: AgentReference;
}

/**
 * A file a new or changed comment shows.
 *
 * @category Collaboration
 */
export interface CommentImageRef {
  /** The file id. */
  readonly asset: string;
  /**
   * The revision to pin, from 1.
   *
   * @defaultValue the file's current revision
   */
  readonly revision?: number;
}

/**
 * An image a comment shows, as the person reading it sees it.
 *
 * @category Collaboration
 */
export interface CommentImage {
  /** The file id. */
  readonly asset: string;
  /** The pinned revision, or `null` to show the current one. */
  readonly revision: number | null;
  /** Whether the person sees the file; when not, the other fields are `null`. */
  readonly available: boolean;
  /** The file's name. */
  readonly name: string | null;
  /** What the shown revision is, such as `image/png`. */
  readonly mediaType: string | null;
  /** Its width in pixels. */
  readonly width: number | null;
  /** Its height in pixels. */
  readonly height: number | null;
  /** The path that hands out the shown revision's bytes. */
  readonly content: string | null;
}

/**
 * One comment of a thread.
 *
 * @category Collaboration
 */
export interface CommentEntry {
  /** The comment id. */
  readonly id: string;
  /** Who wrote it; `null` once the account is gone. */
  readonly author: CommentPerson | null;
  /** What it says, as plain text; empty for a first comment deleted while replies remain. */
  readonly body: string;
  /** The images it shows. */
  readonly images: readonly CommentImage[];
  /** When it was written, as an ISO 8601 instant. */
  readonly createdAt: string;
  /** When its author last changed it, or `null`. */
  readonly editedAt: string | null;
  /** Whether it is a first comment deleted while replies remain. */
  readonly deleted: boolean;
  /** Whether the person reading wrote it, and so may change it. */
  readonly own: boolean;
  /** Whether the person reading may delete it. */
  readonly canDelete: boolean;
}

/**
 * A thread as the server answers it.
 *
 * @category Collaboration
 */
export interface CommentThreadData {
  /** The thread id, the id of its first comment. */
  readonly id: string;
  /** The document id. */
  readonly document: string;
  /** Where it points, or `null` for the whole document. */
  readonly anchor: StoredAnchor | null;
  /** Whether it is resolved. */
  readonly resolved: boolean;
  /** When it was resolved, or `null`. */
  readonly resolvedAt: string | null;
  /** Who resolved it, or `null`. */
  readonly resolvedBy: CommentPerson | null;
  /** The first comment, then the replies, oldest first. */
  readonly comments: readonly CommentEntry[];
}

/**
 * The threads of a document as the server answers them.
 *
 * @category Collaboration
 */
export interface CommentThreadsData {
  /** The document id. */
  readonly document: string;
  /** How many threads are open. */
  readonly open: number;
  /** How many are resolved. */
  readonly resolved: number;
  /** The threads, open ones first, each part oldest first. */
  readonly threads: readonly CommentThreadData[];
}

/**
 * The body that starts a thread.
 *
 * @category Collaboration
 */
export interface NewCommentRequest {
  /** What the first comment says. */
  readonly body: string;
  /** Where it points, or `null` for the whole document. */
  readonly anchor?: StoredAnchor | null;
  /** The images it shows. */
  readonly images?: readonly CommentImageRef[];
}

/**
 * The body of a reply or of a change.
 *
 * @category Collaboration
 */
export interface CommentTextRequest {
  /** What the comment says. */
  readonly body: string;
  /** The images; on a change, absent keeps them as they are. */
  readonly images?: readonly CommentImageRef[];
}

/**
 * A file added for a comment.
 *
 * @category Collaboration
 */
export interface AttachedImage {
  /** The file id, to show it in a comment. */
  readonly asset: string;
  /** The name the file got, numbered when the one asked for was taken. */
  readonly name: string;
}

/**
 * The comments of the project's documents, as the host offers them; `useComments` is the way modules use it.
 *
 * @remarks
 * Every method rejects when the server cannot be reached or refuses; the error's message says why.
 *
 * @category Collaboration
 */
export interface HostComments {
  /**
   * Reads every thread of a document.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param signal - aborts the request
   * @returns the threads
   */
  list(projectId: string, documentId: string, signal?: AbortSignal): Promise<CommentThreadsData>;
  /**
   * Reads one thread.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param threadId - the thread
   * @param signal - aborts the request
   * @returns the thread, or `null` when it is gone
   */
  thread(projectId: string, documentId: string, threadId: string, signal?: AbortSignal): Promise<CommentThreadData | null>;
  /**
   * Starts a thread.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param request - the first comment
   * @returns the new thread
   */
  create(projectId: string, documentId: string, request: NewCommentRequest): Promise<CommentThreadData>;
  /**
   * Replies to a thread.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param threadId - the thread
   * @param request - the reply
   * @returns the thread with the reply
   */
  reply(projectId: string, documentId: string, threadId: string, request: CommentTextRequest): Promise<CommentThreadData>;
  /**
   * Resolves or reopens a thread.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param threadId - the thread
   * @param resolved - `true` to resolve it, `false` to reopen it
   * @returns the thread in its new state
   */
  setResolved(projectId: string, documentId: string, threadId: string, resolved: boolean): Promise<CommentThreadData>;
  /**
   * Changes the person's own comment.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param threadId - the comment's thread
   * @param commentId - the comment
   * @param request - the new text and images
   * @returns the thread after the change
   */
  edit(projectId: string, documentId: string, threadId: string, commentId: string, request: CommentTextRequest): Promise<CommentThreadData>;
  /**
   * Deletes a comment.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param threadId - the comment's thread
   * @param commentId - the comment
   * @returns the thread after the deletion, or `null` when it is gone
   */
  remove(projectId: string, documentId: string, threadId: string, commentId: string): Promise<CommentThreadData | null>;
  /**
   * Adds an image beside the document for a comment to show.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param file - the image, PNG, JPEG, GIF or WebP
   * @param name - the file's name with its extension
   * @returns the new file
   */
  attach(projectId: string, documentId: string, file: Blob, name: string): Promise<AttachedImage>;
  /**
   * Listens for changes of a document's comments made anywhere, the person's own included.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param listener - called with each change, and with `null` when changes may have been missed
   * @returns a function that stops listening
   */
  subscribe(projectId: string, documentId: string, listener: (change: LiveCommentChange | null) => void): () => void;
}
