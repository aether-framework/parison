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
 * How Parison shows loading and failures.
 *
 * @packageDocumentation
 */

import { CircleAlert, LoaderCircle } from "lucide-react";
import { useEffect, useMemo, useState, type ReactElement } from "react";

import { Button } from "../controls/button.tsx";
import { cn } from "../lib/cn.ts";
import { useUiT } from "../lib/messages.ts";

/** How long a load may take before it is announced, so quick loads do not flicker. */
const LOADING_DELAY_MS = 180;

/**
 * The fields of a refusal of the server, as the shell's API errors and RFC 9457 problem documents carry them.
 */
interface Refusal {
  /** The HTTP status; `0` when the server could not be reached. */
  readonly status: number;
  /** The sentence that explains this refusal, if there is one. */
  readonly detail?: unknown;
  /** The short title of the kind of refusal, if there is one. */
  readonly title?: unknown;
}

/**
 * Tells whether a value carries a numeric `status`, so it is described as a refusal of the server.
 *
 * @param error - the value
 * @returns whether it is an object with a numeric `status`
 */
function isRefusal(error: unknown): error is Refusal {
  return typeof error === "object" && error !== null && typeof (error as { status?: unknown }).status === "number";
}

/**
 * Returns a text field if it is a non-empty string.
 *
 * @param value - the field
 * @returns the text, or `null`
 */
function text(value: unknown): string | null {
  return typeof value === "string" && value !== "" ? value : null;
}

/**
 * The translated sentences {@link describeError} falls back on.
 */
export interface ErrorSentences {
  /** The sentence for a server that cannot be reached. */
  readonly unreachable: string;
  /** The sentence for a failure that explains nothing the user can read. */
  readonly failed: string;
  /** Returns the sentence for a refusal of the server that explains nothing, given its HTTP status. */
  readonly failedStatus: (status: number) => string;
}

/**
 * Turns a failure into a sentence for the user.
 *
 * @remarks
 * A refusal of the server carries its own explanation, which says what to change: an error with a numeric `status`
 * gives its `detail`, else its `title`; with status `0` (unreachable) the `unreachable` sentence, and without either
 * text the `failedStatus` sentence with the status filled in. The check is by shape, not by class, so the shell's API
 * errors, a module's own errors and plain problem documents are all described the same way.
 *
 * Any other `Error` with a message gives that message: code that throws an `Error`, or its own subclass of it, writes
 * a sentence for the user, translated. The errors the browser and the language throw themselves (`TypeError`,
 * `RangeError`, `SyntaxError`, `ReferenceError`, `EvalError`, `URIError` and `DOMException`) carry a programmer's
 * English, and anything that is not an `Error` carries no sentence at all; both give the `failed` sentence.
 *
 * @example
 * ```ts
 * describeError({ status: 409, title: "Conflict", detail: "The key is taken." }, sentences); // "The key is taken."
 * describeError({ status: 0 }, sentences); // sentences.unreachable
 * describeError({ status: 500 }, sentences); // "The server could not do this (HTTP 500). …"
 * describeError(new Error(t("tableFull")), sentences); // the module's sentence
 * describeError(new TypeError("Failed to fetch"), sentences); // sentences.failed
 * ```
 *
 * @param error - what failed
 * @param sentences - the translated fallback sentences; {@link useDescribeError} supplies the kit's
 * @returns the sentence
 */
export function describeError(error: unknown, sentences: ErrorSentences): string {
  if (isRefusal(error)) {
    if (error.status === 0) {
      return sentences.unreachable;
    }
    const explanation = text(error.detail) ?? text(error.title);
    return explanation ?? sentences.failedStatus(error.status);
  }
  if (error instanceof Error && !isBuiltInError(error)) {
    return text(error.message) ?? sentences.failed;
  }
  return sentences.failed;
}

/** The error classes of the language whose messages are written for programmers. */
const BUILT_IN_ERRORS: readonly (abstract new (...parameters: never[]) => Error)[] = [
  TypeError,
  RangeError,
  SyntaxError,
  ReferenceError,
  EvalError,
  URIError,
];

/**
 * Tells whether an error was thrown by the browser or the language rather than written for the user.
 *
 * @param error - the error
 * @returns whether it is a `TypeError`, `RangeError`, `SyntaxError`, `ReferenceError`, `EvalError`, `URIError` or
 *          `DOMException`
 */
function isBuiltInError(error: Error): boolean {
  return BUILT_IN_ERRORS.some((type) => error instanceof type) || (typeof DOMException !== "undefined" && error instanceof DOMException);
}

/**
 * Returns a function that turns a failure into a sentence in the interface language, with the kit's fallback
 * sentences.
 *
 * @remarks
 * The same rules as {@link describeError}, which it calls; use it to describe a failure outside the kit's
 * {@link ErrorMessage}, for example in a toast.
 *
 * @example
 * ```tsx
 * const describe = useDescribeError();
 * toast({ kind: "error", message: describe(failure) });
 * ```
 *
 * @returns the function; stable while the interface language stays the same
 */
export function useDescribeError(): (error: unknown) => string {
  const t = useUiT();
  return useMemo(() => {
    const sentences: ErrorSentences = {
      unreachable: t("unreachable"),
      failed: t("failed"),
      failedStatus: (status) => t("failedStatus", { status }),
    };
    return (error: unknown) => describeError(error, sentences);
  }, [t]);
}

/**
 * The properties of {@link Loading}.
 */
export interface LoadingProps {
  /**
   * Whether the line fills the pane it stands in and sits in its middle, where the content will appear.
   *
   * @defaultValue false
   */
  readonly pane?: boolean;
}

/**
 * Shows that something is loading, after a short delay so that quick loads do not flicker.
 *
 * @remarks
 * A turning circle, which stands still when the user asks for reduced motion, and the word for loading. It is a
 * status, so screen readers hear it once. It stays invisible for the first 180 ms but keeps its space, so nothing
 * moves when it appears.
 *
 * @example
 * ```tsx
 * <Suspense fallback={<Loading pane />}>…</Suspense>
 * ```
 *
 * @param props - whether the line fills its pane
 * @returns the loading line, invisible during the delay
 */
export function Loading({ pane = false }: LoadingProps): ReactElement {
  const t = useUiT();
  const [visible, setVisible] = useState(false);
  useEffect(() => {
    const timer = window.setTimeout(() => setVisible(true), LOADING_DELAY_MS);
    return () => window.clearTimeout(timer);
  }, []);
  return (
    <div role="status" className={cn(pane && "flex flex-1 items-center justify-center p-8")}>
      <span className={`text-caption flex items-center gap-2 text-text-secondary${visible ? "" : " invisible"}`}>
        <LoaderCircle aria-hidden className="size-3.5 shrink-0 animate-spin motion-reduce:animate-none" />
        {t("loading")}
      </span>
    </div>
  );
}

/**
 * The properties of {@link ErrorMessage} and {@link PaneError}.
 */
export interface ErrorMessageProps {
  /** What failed; described with {@link describeError} in the interface language. */
  readonly error: unknown;
  /**
   * Tries again; without it there is no retry button.
   *
   * @defaultValue no retry
   */
  readonly onRetry?: () => void;
}

/**
 * Shows a failure, with a way to try again if one is given.
 *
 * @remarks
 * Sized for the compact editor frame: interface text, the frame's small radius and a small retry button. It is an
 * alert, so screen readers announce it at once.
 *
 * @example
 * ```tsx
 * {failure === null ? null : <ErrorMessage error={failure} onRetry={load} />}
 * ```
 *
 * @param props - the failure and the retry action
 * @returns the message
 */
export function ErrorMessage({ error, onRetry }: ErrorMessageProps): ReactElement {
  const t = useUiT();
  const describe = useDescribeError();
  return (
    <div
      role="alert"
      className="text-ui flex flex-wrap items-center gap-x-3 gap-y-2 rounded-[10px] border border-state-problem/40 bg-state-problem-wash px-3 py-2.5"
    >
      <CircleAlert aria-hidden className="size-4 shrink-0 text-state-problem-text" />
      <span className="min-w-0 flex-1 text-state-problem-text">{describe(error)}</span>
      {onRetry === undefined ? null : (
        <Button type="button" variant="secondary" size="sm" onClick={onRetry} className="h-7 rounded-[7px] px-2.5 text-ui font-medium">
          {t("retry")}
        </Button>
      )}
    </div>
  );
}

/**
 * Shows inside a pane what failed, with a way to try again, set where the content would have been.
 *
 * @remarks
 * An {@link ErrorMessage} at most 32 rem wide, near the top of the pane.
 *
 * @param props - the failure and the retry action
 * @returns the message
 */
export function PaneError({ error, onRetry }: ErrorMessageProps): ReactElement {
  return (
    <div className="flex flex-1 items-start justify-center p-6 sm:pt-12">
      <div className="w-full max-w-lg">
        <ErrorMessage error={error} onRetry={onRetry} />
      </div>
    </div>
  );
}
