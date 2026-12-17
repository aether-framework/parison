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
 * The comments of the fake host: the server's rules kept in memory, and the test's side to add those of others.
 *
 * @packageDocumentation
 */

import {
  COMMENT_MAX_IMAGES,
  COMMENT_MAX_LENGTH,
  type AttachedImage,
  type CommentEntry,
  type CommentImageRef,
  type CommentPerson,
  type CommentTextRequest,
  type CommentThreadData,
  type CommentThreadsData,
  type HostComments,
  type NewCommentRequest,
} from "../contracts/comments.ts";
import type { LiveCommentChange } from "../contracts/live.ts";
import type { FakeCommenter, FakeComments } from "../contracts/testing.ts";

/** A comment as the fake server keeps it. */
interface StoredComment {
  readonly id: string;
  readonly author: FakeCommenter;
  body: string;
  images: readonly CommentImageRef[];
  readonly createdAt: string;
  editedAt: string | null;
  deleted: boolean;
}

/** A thread as the fake server keeps it. */
interface StoredThread {
  readonly id: string;
  readonly document: string;
  readonly anchor: NewCommentRequest["anchor"];
  resolvedAt: string | null;
  resolvedBy: FakeCommenter | null;
  readonly comments: StoredComment[];
}

/** The action names a view's request is recorded with. */
type Action = FakeComments["requests"][number]["action"];

/**
 * The fake host's comments: what views see through the bridge, and the test's controls.
 */
export class MemoryComments implements HostComments {
  /** The threads by document. */
  private readonly documents = new Map<string, StoredThread[]>();
  /** The listeners by document. */
  private readonly listeners = new Map<string, Set<(change: LiveCommentChange | null) => void>>();
  /** The requests of views. */
  private readonly recorded: { readonly action: Action; readonly documentId: string }[] = [];
  /** The reason the next request fails with, or `null`. */
  private failure: string | null = null;
  /** Numbers ids and times. */
  private counter = 0;

  /** Returns the signed-in user. */
  private readonly user: () => FakeCommenter;
  /** Tells whether the user may write, from the role. */
  private readonly canComment: () => boolean;
  /** Tells whether the user deletes any comment. */
  private readonly isAdmin: () => boolean;

  /**
   * Creates the comments.
   *
   * @param user - the signed-in user
   * @param canComment - tells whether the user may write, from the role
   * @param isAdmin - tells whether the user deletes any comment
   */
  constructor(user: () => FakeCommenter, canComment: () => boolean, isAdmin: () => boolean) {
    this.user = user;
    this.canComment = canComment;
    this.isAdmin = isAdmin;
  }

  /**
   * Returns the test's side.
   *
   * @returns the controls
   */
  controls(): FakeComments {
    // eslint-disable-next-line @typescript-eslint/no-this-alias -- the controls close over the store
    const store = this;
    return {
      get requests() {
        return [...store.recorded];
      },
      threads: (documentId) => store.answer(documentId).threads,
      post: (documentId, author, comment) => {
        const thread = store.start(documentId, author, comment);
        store.announce(documentId, thread.id, "created", author);
        return store.view(thread);
      },
      resolveAs: (documentId, threadId, author, resolved) => {
        const thread = store.find(documentId, threadId);
        thread.resolvedAt = resolved ? store.now() : null;
        thread.resolvedBy = resolved ? author : null;
        store.announce(documentId, threadId, resolved ? "resolved" : "reopened", author);
      },
      removeAs: (documentId, threadId, commentId, author) => {
        store.drop(documentId, threadId, commentId);
        store.announce(documentId, threadId, "deleted", author);
      },
      failNext: (message) => {
        store.failure = message;
      },
    };
  }

  /**
   * Reads every thread of a document.
   *
   * @param _projectId - the project, which the fake host does not tell apart
   * @param documentId - the document
   * @returns the threads, open ones first
   */
  async list(_projectId: string, documentId: string): Promise<CommentThreadsData> {
    await Promise.resolve();
    return this.answer(documentId);
  }

  /**
   * Reads one thread.
   *
   * @param _projectId - the project, which the fake host does not tell apart
   * @param documentId - the document
   * @param threadId - the thread
   * @returns the thread, or `null` when it is gone
   */
  async thread(_projectId: string, documentId: string, threadId: string): Promise<CommentThreadData | null> {
    await Promise.resolve();
    const thread = (this.documents.get(documentId) ?? []).find((each) => each.id === threadId);
    return thread === undefined ? null : this.view(thread);
  }

  /**
   * Starts a thread as the signed-in user.
   *
   * @param _projectId - the project, which the fake host does not tell apart
   * @param documentId - the document
   * @param request - the first comment
   * @returns the new thread
   */
  async create(_projectId: string, documentId: string, request: NewCommentRequest): Promise<CommentThreadData> {
    this.check("create", documentId, request.body, request.images);
    const thread = this.start(documentId, this.user(), request);
    this.announce(documentId, thread.id, "created", this.user());
    return Promise.resolve(this.view(thread));
  }

  /**
   * Replies to a thread as the signed-in user.
   *
   * @param _projectId - the project, which the fake host does not tell apart
   * @param documentId - the document
   * @param threadId - the thread
   * @param request - the reply
   * @returns the thread with the reply
   */
  async reply(_projectId: string, documentId: string, threadId: string, request: CommentTextRequest): Promise<CommentThreadData> {
    this.check("reply", documentId, request.body, request.images);
    const thread = this.find(documentId, threadId);
    thread.comments.push(this.comment(this.user(), request.body, request.images ?? []));
    this.announce(documentId, threadId, "replied", this.user());
    return Promise.resolve(this.view(thread));
  }

  /**
   * Resolves or reopens a thread.
   *
   * @param _projectId - the project, which the fake host does not tell apart
   * @param documentId - the document
   * @param threadId - the thread
   * @param resolved - `true` to resolve, `false` to reopen
   * @returns the thread in its new state
   */
  async setResolved(_projectId: string, documentId: string, threadId: string, resolved: boolean): Promise<CommentThreadData> {
    this.check(resolved ? "resolve" : "reopen", documentId, null, undefined);
    const thread = this.find(documentId, threadId);
    if ((thread.resolvedAt !== null) !== resolved) {
      thread.resolvedAt = resolved ? this.now() : null;
      thread.resolvedBy = resolved ? this.user() : null;
      this.announce(documentId, threadId, resolved ? "resolved" : "reopened", this.user());
    }
    return Promise.resolve(this.view(thread));
  }

  /**
   * Changes one of the signed-in user's comments.
   *
   * @param _projectId - the project, which the fake host does not tell apart
   * @param documentId - the document
   * @param threadId - the thread
   * @param commentId - the comment
   * @param request - the new text and images
   * @returns the thread after the change
   */
  async edit(_projectId: string, documentId: string, threadId: string, commentId: string, request: CommentTextRequest): Promise<CommentThreadData> {
    this.check("edit", documentId, request.body, request.images);
    const thread = this.find(documentId, threadId);
    const comment = thread.comments.find((each) => each.id === commentId);
    if (comment === undefined || comment.deleted) {
      throw new Error("The thread has no such comment");
    }
    if (comment.author.username !== this.user().username) {
      throw new Error("Only the author changes a comment");
    }
    comment.body = request.body;
    comment.images = request.images ?? comment.images;
    comment.editedAt = this.now();
    this.announce(documentId, threadId, "edited", this.user());
    return Promise.resolve(this.view(thread));
  }

  /**
   * Deletes a comment, as the server does.
   *
   * @param _projectId - the project, which the fake host does not tell apart
   * @param documentId - the document
   * @param threadId - the thread
   * @param commentId - the comment
   * @returns the thread after the deletion, or `null` when it is gone
   */
  async remove(_projectId: string, documentId: string, threadId: string, commentId: string): Promise<CommentThreadData | null> {
    this.check("remove", documentId, null, undefined);
    const thread = this.find(documentId, threadId);
    const comment = thread.comments.find((each) => each.id === commentId && !each.deleted);
    if (comment === undefined) {
      throw new Error("The thread has no such comment");
    }
    if (comment.author.username !== this.user().username && !this.isAdmin()) {
      throw new Error("Only the author, an owner or an administrator deletes a comment");
    }
    const gone = this.drop(documentId, threadId, commentId);
    this.announce(documentId, threadId, "deleted", this.user());
    return Promise.resolve(gone ? null : this.view(thread));
  }

  /**
   * Takes a comment out of its thread, and the thread out of the document with its last comment.
   *
   * @param documentId - the document
   * @param threadId - the thread
   * @param commentId - the comment
   * @returns whether the thread is gone
   */
  private drop(documentId: string, threadId: string, commentId: string): boolean {
    const thread = this.find(documentId, threadId);
    const index = thread.comments.findIndex((each) => each.id === commentId && !each.deleted);
    const comment = thread.comments[index];
    if (comment === undefined) {
      throw new Error("The thread has no such comment");
    }
    let gone: boolean;
    if (index === 0) {
      gone = thread.comments.length === 1;
      comment.deleted = true;
      comment.body = "";
      comment.images = [];
    } else {
      thread.comments.splice(index, 1);
      gone = thread.comments[0]?.deleted === true && thread.comments.length === 1;
    }
    if (gone) {
      const list = this.documents.get(documentId) ?? [];
      list.splice(list.indexOf(thread), 1);
    }
    return gone;
  }

  /**
   * Pretends to add an image beside the document.
   *
   * @param _projectId - the project, which the fake host does not tell apart
   * @param documentId - the document
   * @param file - the image
   * @param name - its name
   * @returns a made-up file
   */
  async attach(_projectId: string, documentId: string, file: Blob, name: string): Promise<AttachedImage> {
    this.check("attach", documentId, null, undefined);
    if (!file.type.startsWith("image/")) {
      throw new Error(`A comment takes images, and ${name} is none`);
    }
    this.counter += 1;
    return Promise.resolve(Object.freeze({ asset: `image-${String(this.counter)}`, name }));
  }

  /**
   * Listens for changes of a document's comments.
   *
   * @param _projectId - the project, which the fake host does not tell apart
   * @param documentId - the document
   * @param listener - called with each change, after the request that made it
   * @returns a function that stops listening
   */
  subscribe(_projectId: string, documentId: string, listener: (change: LiveCommentChange | null) => void): () => void {
    let set = this.listeners.get(documentId);
    if (set === undefined) {
      set = new Set();
      this.listeners.set(documentId, set);
    }
    const wrapped = (change: LiveCommentChange | null): void => listener(change);
    set.add(wrapped);
    return () => {
      set.delete(wrapped);
    };
  }

  /**
   * Records a request and applies the server's checks.
   *
   * @param action - what the view asked for
   * @param documentId - the document
   * @param body - the text it sends, or `null`
   * @param images - the images it sends
   * @throws Error the way the server refuses
   */
  private check(action: Action, documentId: string, body: string | null, images: readonly CommentImageRef[] | undefined): void {
    this.recorded.push(Object.freeze({ action, documentId }));
    if (this.failure !== null) {
      const message = this.failure;
      this.failure = null;
      throw new Error(message);
    }
    if (!this.canComment()) {
      throw new Error("The project role is below COMMENTER");
    }
    if (body !== null && (body.trim() === "" || body.length > COMMENT_MAX_LENGTH)) {
      throw new Error(`A comment says 1 to ${String(COMMENT_MAX_LENGTH)} characters`);
    }
    if ((images?.length ?? 0) > COMMENT_MAX_IMAGES) {
      throw new Error(`A comment shows at most ${String(COMMENT_MAX_IMAGES)} images`);
    }
  }

  /**
   * Starts a thread.
   *
   * @param documentId - the document
   * @param author - who writes it
   * @param request - what it says
   * @returns the stored thread
   */
  private start(documentId: string, author: FakeCommenter, request: NewCommentRequest): StoredThread {
    const first = this.comment(author, request.body, request.images ?? []);
    const thread: StoredThread = { id: first.id, document: documentId, anchor: request.anchor ?? null, resolvedAt: null, resolvedBy: null, comments: [first] };
    const list = this.documents.get(documentId) ?? [];
    list.push(thread);
    this.documents.set(documentId, list);
    return thread;
  }

  /**
   * Makes a comment.
   *
   * @param author - who writes it
   * @param body - what it says
   * @param images - its images
   * @returns the comment
   */
  private comment(author: FakeCommenter, body: string, images: readonly CommentImageRef[]): StoredComment {
    return { id: this.nextId(), author, body, images: [...images], createdAt: this.now(), editedAt: null, deleted: false };
  }

  /**
   * Finds a thread.
   *
   * @param documentId - the document
   * @param threadId - the thread
   * @returns the thread
   * @throws Error if there is none
   */
  private find(documentId: string, threadId: string): StoredThread {
    const thread = (this.documents.get(documentId) ?? []).find((each) => each.id === threadId);
    if (thread === undefined) {
      throw new Error("The document has no such thread");
    }
    return thread;
  }

  /**
   * Tells the listeners of a document.
   *
   * @param documentId - the document
   * @param thread - the thread
   * @param change - what happened
   * @param by - who did it
   */
  private announce(documentId: string, thread: string, change: string, by: FakeCommenter): void {
    const announced: LiveCommentChange = Object.freeze({ thread, change, by: Object.freeze({ id: by.username, username: by.username, displayName: by.displayName }) });
    for (const listener of [...(this.listeners.get(documentId) ?? [])]) {
      queueMicrotask(() => listener(announced));
    }
  }

  /**
   * Answers the list of a document.
   *
   * @param documentId - the document
   * @returns the threads, open ones first
   */
  private answer(documentId: string): CommentThreadsData {
    const threads = (this.documents.get(documentId) ?? []).map((thread) => this.view(thread));
    const ordered = [...threads.filter((thread) => !thread.resolved), ...threads.filter((thread) => thread.resolved)];
    const open = threads.filter((thread) => !thread.resolved).length;
    return Object.freeze({ document: documentId, open, resolved: threads.length - open, threads: Object.freeze(ordered) });
  }

  /**
   * Describes a thread for the signed-in user.
   *
   * @param thread - the stored thread
   * @returns the view
   */
  private view(thread: StoredThread): CommentThreadData {
    const me = this.user().username;
    const person = (who: FakeCommenter): CommentPerson => Object.freeze({ username: who.username, displayName: who.displayName, colorIndex: null });
    const comments: CommentEntry[] = thread.comments.map((comment) =>
      Object.freeze({
        id: comment.id,
        author: person(comment.author),
        body: comment.body,
        images: Object.freeze(
          comment.images.map((image) =>
            Object.freeze({ asset: image.asset, revision: image.revision ?? null, available: true, name: image.asset, mediaType: "image/png", width: 1, height: 1, content: null }),
          ),
        ),
        createdAt: comment.createdAt,
        editedAt: comment.editedAt,
        deleted: comment.deleted,
        own: comment.author.username === me && !comment.deleted,
        canDelete: !comment.deleted && (comment.author.username === me || this.isAdmin()),
      }),
    );
    return Object.freeze({
      id: thread.id,
      document: thread.document,
      anchor: thread.anchor ?? null,
      resolved: thread.resolvedAt !== null,
      resolvedAt: thread.resolvedAt,
      resolvedBy: thread.resolvedBy === null ? null : person(thread.resolvedBy),
      comments: Object.freeze(comments),
    });
  }

  /**
   * Returns a new id.
   *
   * @returns the id
   */
  private nextId(): string {
    this.counter += 1;
    return `comment-${String(this.counter).padStart(6, "0")}`;
  }

  /**
   * Returns a time that grows with every call.
   *
   * @returns an ISO 8601 instant
   */
  private now(): string {
    this.counter += 1;
    return new Date(Date.UTC(2026, 10, 1) + this.counter * 1000).toISOString();
  }
}
