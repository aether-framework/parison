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
 * Comments on documents for module views: read a document's threads, live, and write, reply, resolve and reopen them,
 * each pinned to a place of the module's own anchor.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useMemo, useRef, useState } from "react";

import type {
  AttachedImage,
  CommentImageRef,
  CommentTextRequest,
  CommentThreadData,
  HostComments,
  StoredAnchor,
} from "../contracts/comments.ts";
import type { Permissions } from "../contracts/context.ts";
import type { LiveCommentChange } from "../contracts/live.ts";
import { useScopeProject } from "../contributions/extensions.ts";
import { useBridgeValue, useHostBridge } from "../host/bridge-helpers.ts";

/**
 * The anchor type a module reads and writes: the payload type its document type declares on the server, and the data
 * version its browser code speaks.
 *
 * @example
 * ```ts
 * const REGION: CommentAnchorType = { type: "core.map:comment-region", version: 1 };
 * ```
 *
 * @category Collaboration
 */
export interface CommentAnchorType {
  /** The payload type, `<module id>:<name>`, as the Java declaration names it. */
  readonly type: string;
  /** The data version, the payload type's current one on the server. */
  readonly version: number;
}

/**
 * A thread as a view reads it: the server's thread with its anchor typed.
 *
 * @typeParam A - the anchor's data
 * @category Collaboration
 */
export interface CommentThread<A> extends Omit<CommentThreadData, "anchor"> {
  /**
   * The anchor's data, when it is of the type and version the view asked for; `null` for a thread about the whole
   * document and for an anchor the view does not read, such as one in a newer version the module's server code wrote.
   */
  readonly anchor: A | null;
  /** The anchor as stored, or `null` for a thread about the whole document. */
  readonly storedAnchor: StoredAnchor | null;
}

/**
 * Where the comments are.
 *
 * - `loading`: the first read has not answered yet.
 * - `ready`: the threads are there and follow changes live.
 * - `failed`: the server could not be reached or refused; `reload` tries again.
 * - `unavailable`: the host keeps no comments, as in a live demo.
 *
 * @category Collaboration
 */
export type CommentsStatus = "loading" | "ready" | "failed" | "unavailable";

/**
 * What a new thread says and where it points.
 *
 * @category Collaboration
 */
export interface NewComment<A> {
  /** What the first comment says: 1 to 10,000 characters, not only white space. */
  readonly body: string;
  /**
   * Where it points, in the anchor type the view named; `null` or absent for the whole document.
   *
   * @defaultValue `null`
   */
  readonly anchor?: A | null;
  /**
   * The images it shows, at most 8: files the person sees, such as one `attach` added.
   *
   * @defaultValue none
   */
  readonly images?: readonly CommentImageRef[];
}

/**
 * A document's comments, as `useComments` returns them.
 *
 * @typeParam A - the anchor's data
 * @category Collaboration
 */
export interface CommentsView<A> {
  /** Where the comments are. */
  readonly status: CommentsStatus;
  /** The threads: open ones first, then resolved ones, each part in the order they were started. */
  readonly threads: readonly CommentThread<A>[];
  /** How many threads are open. */
  readonly open: number;
  /** How many threads are resolved. */
  readonly resolved: number;
  /** Whether the person may write, reply, resolve and reopen: the project role `COMMENTER` and above. */
  readonly canComment: boolean;
  /** The latest change someone else made, for a view that announces it; `null` before the first. */
  readonly lastChange: LiveCommentChange | null;
  /**
   * Starts a thread.
   *
   * @param comment - what it says, where it points and its images
   * @returns the new thread, already in `threads`
   * @throws Error if the server refuses, with its reason as the message
   */
  create(comment: NewComment<A>): Promise<CommentThread<A>>;
  /**
   * Replies to a thread.
   *
   * @param threadId - the thread
   * @param reply - what the reply says and its images
   * @returns the thread with the reply
   */
  reply(threadId: string, reply: CommentTextRequest): Promise<CommentThread<A>>;
  /**
   * Resolves a thread.
   *
   * @param threadId - the thread
   * @returns the resolved thread
   */
  resolve(threadId: string): Promise<CommentThread<A>>;
  /**
   * Reopens a resolved thread.
   *
   * @param threadId - the thread
   * @returns the open thread
   */
  reopen(threadId: string): Promise<CommentThread<A>>;
  /**
   * Changes one of the person's own comments.
   *
   * @param threadId - the comment's thread
   * @param commentId - the comment
   * @param text - the new text, and the images or absent to keep them
   * @returns the thread after the change
   */
  edit(threadId: string, commentId: string, text: CommentTextRequest): Promise<CommentThread<A>>;
  /**
   * Deletes a comment the person may delete.
   *
   * @param threadId - the comment's thread
   * @param commentId - the comment
   * @returns the thread after the deletion, or `null` when the thread is gone
   */
  remove(threadId: string, commentId: string): Promise<CommentThread<A> | null>;
  /**
   * Adds an image beside the document, such as a sketch or a picture of the view, for a comment to show.
   *
   * @param image - the image, PNG, JPEG, GIF or WebP
   * @param name - the file's name with its extension; a taken name gets a number
   * @returns the file, to pass in `images`
   */
  attach(image: Blob, name: string): Promise<AttachedImage>;
  /** Reads every thread again, as after `failed`. */
  reload(): void;
}

/** What the hook keeps. */
interface CommentsState {
  /** The project, the document and the read the state belongs to. */
  readonly key: string;
  /** Where the comments are. */
  readonly status: CommentsStatus;
  /** The threads by id, as the server answered them. */
  readonly threads: ReadonlyMap<string, CommentThreadData>;
  /** The latest change of someone else. */
  readonly lastChange: LiveCommentChange | null;
}

/**
 * The order of the reads and writes of one document's comments: every request that answers with threads gets a
 * number when it starts, and every thread remembers the number of the latest one that touched it, so an answer that
 * started before a later one is not taken over it.
 */
interface ReadOrder {
  /** The key of the document and read these numbers belong to. */
  readonly key: string;
  /** The last number given. */
  next: number;
  /** The number of the latest request that touched each thread. */
  readonly touched: Map<string, number>;
  /** The number of the latest read of every thread. */
  list: number;
}

/** The typed form of each thread the host answered with, by the anchor type it was typed for. */
const TYPED = new WeakMap<CommentThreadData, { readonly key: string; readonly typed: CommentThread<unknown> }>();

/** The state before the first read. */
const LOADING: CommentsState = Object.freeze({ key: "", status: "loading", threads: new Map(), lastChange: null });

/**
 * Orders threads as the server does: open ones first, then resolved ones, each part by when it was started.
 *
 * @param left - one thread
 * @param right - the other
 * @returns the order
 */
function threadOrder(left: CommentThreadData, right: CommentThreadData): number {
  if (left.resolved !== right.resolved) {
    return left.resolved ? 1 : -1;
  }
  const leftAt = left.comments[0]?.createdAt ?? "";
  const rightAt = right.comments[0]?.createdAt ?? "";
  return leftAt < rightAt ? -1 : leftAt > rightAt ? 1 : left.id < right.id ? -1 : left.id > right.id ? 1 : 0;
}

/**
 * Tells whether two permissions agree on commenting.
 *
 * @param left - one value
 * @param right - the other
 * @returns `true` when both allow or both refuse
 */
function sameComment(left: boolean, right: boolean): boolean {
  return left === right;
}

/**
 * Reads whether permissions allow commenting, for hosts that predate the field.
 *
 * @param permissions - the permissions
 * @returns `canComment`, else `canEdit`
 */
function commentsAllowed(permissions: Permissions): boolean {
  return permissions.canComment ?? permissions.canEdit;
}

/**
 * Returns the comments of a document: its threads, live, and the actions on them.
 *
 * @remarks
 * Every document carries comments. A thread is about the whole document or, with an anchor, about a place in it,
 * stored as the payload type the document's type declares on the server
 * (`DocumentSpec.comments(CommentAnchor)`). Name that type and the data version the view speaks in `options.anchor`:
 * threads whose anchor has that type and version carry it in `anchor`; any other anchor stays in `storedAnchor` only,
 * so a view never misreads data written for another version.
 *
 * The threads are read when the component mounts and follow every change live: the hook hears which thread changed
 * and reads that thread again, and reads all of them again after a reconnect. The person's own changes show at once.
 * Whoever sees the document reads its comments; `canComment` tells whether the person may write. The actions reject
 * with the server's reason as the message, for example when the module is turned off in the project.
 *
 * @example
 * ```tsx
 * interface Entry { readonly key: string }
 * const ENTRY: CommentAnchorType = { type: "acme.dialogue:line", version: 1 };
 *
 * function LineComments({ documentId, line }: { documentId: string; line: string }): ReactElement {
 *   const comments = useComments<Entry>(documentId, { anchor: ENTRY });
 *   const here = comments.threads.filter((thread) => thread.anchor?.key === line && !thread.resolved);
 *   return (
 *     <>
 *       {here.map((thread) => <p key={thread.id}>{thread.comments[0]?.body}</p>)}
 *       {comments.canComment ? (
 *         <Button onClick={() => void comments.create({ body: "Too long for the box.", anchor: { key: line } })}>Comment</Button>
 *       ) : null}
 *     </>
 *   );
 * }
 * ```
 *
 * @typeParam A - the anchor's data
 * @param documentId - the document
 * @param options - the anchor type the view reads and writes
 * @returns the comments
 * @throws Error if the component works in no project
 * @category Collaboration
 */
export function useComments<A = unknown>(documentId: string, options?: { readonly anchor?: CommentAnchorType }): CommentsView<A> {
  const bridge = useHostBridge("useComments");
  const projectId = useScopeProject("useComments");
  const host: HostComments | null = useMemo(() => (typeof bridge.comments === "function" ? bridge.comments() : null), [bridge]);
  const anchorType = options?.anchor;
  const anchorKey = anchorType === undefined ? "" : `${anchorType.type}@${String(anchorType.version)}`;
  const [stored, setState] = useState<CommentsState>(LOADING);
  const [generation, setGeneration] = useState(0);
  const key = `${projectId}\u0000${documentId}\u0000${String(generation)}`;
  // What another document or an earlier read left reads as loading, until this read answers.
  const state = stored.key === key ? stored : LOADING;

  const subscribePermissions = useCallback((listener: () => void) => bridge.subscribePermissions(projectId, listener), [bridge, projectId]);
  const readComment = useCallback(() => commentsAllowed(bridge.permissions(projectId)), [bridge, projectId]);
  const canComment = useBridgeValue(subscribePermissions, readComment, sameComment);

  // The numbers that keep late answers from overwriting newer ones; a new document or read starts afresh.
  const order = useRef<ReadOrder>({ key: "", next: 0, touched: new Map(), list: 0 });
  const stamp = useCallback((forKey: string, threadId: string): number | null => {
    const now = order.current;
    if (now.key !== forKey) {
      return null;
    }
    now.next += 1;
    now.touched.set(threadId, now.next);
    return now.next;
  }, []);
  const upsert = useCallback((forKey: string, thread: CommentThreadData) => {
    setState((current) => {
      // An answer for another document, or an earlier read of this one, is not this view's any more.
      if (current.key !== forKey) {
        return current;
      }
      const threads = new Map(current.threads);
      threads.set(thread.id, thread);
      return { ...current, threads };
    });
  }, []);
  const drop = useCallback((forKey: string, threadId: string) => {
    setState((current) => {
      if (current.key !== forKey || !current.threads.has(threadId)) {
        return current;
      }
      const threads = new Map(current.threads);
      threads.delete(threadId);
      return { ...current, threads };
    });
  }, []);
  /** Takes the answer of a local write: it is the newest state of its thread. */
  const took = useCallback(
    (forKey: string, thread: CommentThreadData) => {
      if (stamp(forKey, thread.id) !== null) {
        upsert(forKey, thread);
      }
    },
    [stamp, upsert],
  );
  /**
   * Takes the answer of a write to a known thread, numbered when the write was sent: a read of the thread that
   * started later knows more, so the answer is taken only while no later request touched the thread.
   */
  const tookSent = useCallback(
    (forKey: string, sent: number | null, threadId: string, thread: CommentThreadData | null) => {
      if (sent === null || order.current.key !== forKey || order.current.touched.get(threadId) !== sent) {
        return;
      }
      if (thread === null) {
        drop(forKey, threadId);
      } else {
        upsert(forKey, thread);
      }
    },
    [upsert, drop],
  );

  useEffect(() => {
    if (host === null) {
      return undefined;
    }
    const controller = new AbortController();
    let alive = true;
    order.current = { key, next: 0, touched: new Map(), list: 0 };
    // Whether something could not be read, so the threads may lack a change until the list is read again.
    let behind = false;
    const readAll = (): void => {
      const now = order.current;
      now.next += 1;
      const issued = now.next;
      now.list = issued;
      host.list(projectId, documentId, controller.signal).then(
        (answer) => {
          if (!alive || order.current !== now || now.list !== issued) {
            return;
          }
          behind = false;
          setState((current) => {
            const threads = new Map(answer.threads.map((thread) => [thread.id, thread]));
            // Threads a later request touched keep what that request said, which is newer than this list.
            for (const [threadId, at] of now.touched) {
              if (at > issued) {
                const kept = current.key === key ? current.threads.get(threadId) : undefined;
                if (kept === undefined) {
                  threads.delete(threadId);
                } else {
                  threads.set(threadId, kept);
                }
              }
            }
            return { key, status: "ready", threads, lastChange: current.key === key ? current.lastChange : null };
          });
        },
        () => {
          if (alive) {
            behind = true;
            setState((current) => (current.key === key && current.status === "ready" ? current : { key, status: "failed", threads: new Map(), lastChange: null }));
          }
        },
      );
    };
    readAll();
    const stop = host.subscribe(projectId, documentId, (change) => {
      if (!alive) {
        return;
      }
      const others = change !== null && change.by.username !== bridge.currentUser().username;
      if (change === null || change.change === "imported") {
        readAll();
      } else {
        const issued = stamp(key, change.thread);
        host.thread(projectId, documentId, change.thread, controller.signal).then(
          (thread) => {
            if (!alive || issued === null || order.current.touched.get(change.thread) !== issued) {
              return;
            }
            if (thread === null) {
              drop(key, change.thread);
            } else {
              upsert(key, thread);
              if (others && change.change === "created") {
                // A new thread is told of once its text is here, so it is said once, with what it says.
                setState((current) => (current.key === key ? { ...current, lastChange: change } : current));
              }
            }
          },
          () => {
            behind = true;
          },
        );
      }
      if (others && change.change !== "created") {
        setState((current) => ({ ...current, lastChange: change }));
      }
    });
    // The shell reports the window as active as well once the server lets the person through again, so a list it
    // refused meanwhile comes back without being asked for.
    const stopActivity = bridge.subscribeActivity((activity) => {
      if (alive && behind && activity === "focus") {
        readAll();
      }
    });
    return () => {
      alive = false;
      controller.abort();
      stop();
      stopActivity();
    };
  }, [host, projectId, documentId, generation, upsert, drop, stamp, bridge, key]);

  const typed = useCallback(
    (thread: CommentThreadData): CommentThread<A> => {
      // One typed thread per answer and anchor type, so a thread that did not change keeps its identity and memoized
      // views skip it.
      const known = TYPED.get(thread);
      if (known !== undefined && known.key === anchorKey) {
        return known.typed as CommentThread<A>;
      }
      const stored = thread.anchor;
      const reads = stored !== null && anchorType !== undefined && stored.$payload === anchorType.type && stored.version === anchorType.version;
      const made: CommentThread<A> = Object.freeze({ ...thread, anchor: reads ? (stored.data as A) : null, storedAnchor: stored });
      TYPED.set(thread, { key: anchorKey, typed: made });
      return made;
    },
    // The key stands for the anchor type's two fields.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [anchorKey],
  );

  const threads = useMemo(() => [...state.threads.values()].sort(threadOrder).map(typed), [state.threads, typed]);
  const open = threads.filter((thread) => !thread.resolved).length;

  const require = useCallback((): HostComments => {
    if (host === null) {
      throw new Error("The host keeps no comments");
    }
    return host;
  }, [host]);

  const create = useCallback(
    async (comment: NewComment<A>): Promise<CommentThread<A>> => {
      const anchor = comment.anchor === undefined || comment.anchor === null
        ? null
        : anchorType === undefined
          ? (() => {
              throw new Error("useComments: name the anchor type in options.anchor to write an anchor");
            })()
          : { $payload: anchorType.type, version: anchorType.version, data: comment.anchor };
      const at = key;
      const thread = await require().create(projectId, documentId, { body: comment.body, anchor, ...(comment.images === undefined ? {} : { images: comment.images }) });
      took(at, thread);
      return typed(thread);
    },
    // The key stands for the anchor type's two fields.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [require, projectId, documentId, key, took, typed, anchorKey],
  );
  const reply = useCallback(
    async (threadId: string, text: CommentTextRequest) => {
      const at = key;
      const sent = stamp(at, threadId);
      const thread = await require().reply(projectId, documentId, threadId, text);
      tookSent(at, sent, threadId, thread);
      return typed(thread);
    },
    [require, projectId, documentId, key, stamp, tookSent, typed],
  );
  const setResolved = useCallback(
    async (threadId: string, resolved: boolean) => {
      const at = key;
      const sent = stamp(at, threadId);
      const thread = await require().setResolved(projectId, documentId, threadId, resolved);
      tookSent(at, sent, threadId, thread);
      return typed(thread);
    },
    [require, projectId, documentId, key, stamp, tookSent, typed],
  );
  const edit = useCallback(
    async (threadId: string, commentId: string, text: CommentTextRequest) => {
      const at = key;
      const sent = stamp(at, threadId);
      const thread = await require().edit(projectId, documentId, threadId, commentId, text);
      tookSent(at, sent, threadId, thread);
      return typed(thread);
    },
    [require, projectId, documentId, key, stamp, tookSent, typed],
  );
  const remove = useCallback(
    async (threadId: string, commentId: string) => {
      const at = key;
      const sent = stamp(at, threadId);
      const thread = await require().remove(projectId, documentId, threadId, commentId);
      tookSent(at, sent, threadId, thread);
      return thread === null ? null : typed(thread);
    },
    [require, projectId, documentId, key, stamp, tookSent, typed],
  );
  const attach = useCallback((image: Blob, name: string) => require().attach(projectId, documentId, image, name), [require, projectId, documentId]);
  const reload = useCallback(() => setGeneration((value) => value + 1), []);

  return useMemo(
    () => ({
      status: host === null ? "unavailable" : state.status,
      threads,
      open,
      resolved: threads.length - open,
      canComment: host !== null && canComment,
      lastChange: state.lastChange,
      create,
      reply,
      resolve: (threadId: string) => setResolved(threadId, true),
      reopen: (threadId: string) => setResolved(threadId, false),
      edit,
      remove,
      attach,
      reload,
    }),
    [host, state.status, state.lastChange, threads, open, canComment, create, reply, setResolved, edit, remove, attach, reload],
  );
}
