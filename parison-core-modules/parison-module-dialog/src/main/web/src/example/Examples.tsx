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
 * The example conversations a person can copy into an empty conversation.
 *
 * @packageDocumentation
 */

import { actionRef, useAction, useLanguage } from "@parison/module-sdk";
import { Button, StateIcon, useDescribeError } from "@parison/ui";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";

/** The examples, by the name the server knows them by. */
export const EXAMPLES = ["greeting", "quest", "hub"] as const;

/** The name of one example. */
export type ExampleName = (typeof EXAMPLES)[number];

/** What the copy action takes. */
export interface CopyExample {
  /** The id of the conversation the example goes into. */
  readonly dialog: string;
  /** The example's name. */
  readonly example: ExampleName;
  /** The language its words are written in. */
  readonly language: string;
}

/** What the copy action answers: the ids of the steps it added. */
export interface CopiedExample {
  /** The ids, in the order they were added. */
  readonly nodes: readonly string[];
}

/** The server's action that copies an example with its words. */
export const COPY_EXAMPLE = actionRef<CopyExample, CopiedExample>("core.dialog.copy_example", 1);

/** Where a copy stands: on its way, made, not made, or perhaps made. */
type Copying =
  | { readonly example: ExampleName; readonly state: "running" | "done" }
  | { readonly example: ExampleName; readonly state: "failed" | "unsure"; readonly reason: string };

/**
 * Tells whether a failed copy may have been stored: the server did not answer, or its answer says nothing either way.
 *
 * @param error - why the copy failed
 * @returns `true` if the copy may be there
 */
export function maybeStored(error: unknown): boolean {
  const status = typeof error === "object" && error !== null && "status" in error && typeof error.status === "number" ? error.status : null;
  return status === null || status === 408 || status >= 502;
}

/** The properties of {@link Examples}. */
export interface ExamplesProps {
  /** The id of the conversation the examples go into. */
  readonly dialog: string;
  /**
   * Hears that an example was copied, and says so in place of the list, which goes away once the conversation has
   * steps; without it the list says so itself.
   *
   * @param title - the example's title in the person's language
   * @param nodes - the ids of the copied steps, in stored order
   */
  readonly onCopied?: (title: string, nodes: readonly string[]) => void;
}

/**
 * Lists the examples, each with one button that copies it into the conversation. Nothing is added before the person
 * copies; the steps and their words arrive together or not at all.
 *
 * @param props - the conversation
 * @returns the list
 */
export function Examples({ dialog, onCopied }: ExamplesProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const describe = useDescribeError();
  const { run } = useAction(COPY_EXAMPLE);
  const title = useId();
  const [copying, setCopying] = useState<Copying | null>(null);
  const copy = (example: ExampleName): void => {
    if (copying?.state === "running") return;
    setCopying({ example, state: "running" });
    run({ dialog, example, language }).then(
      (copied) => {
        setCopying({ example, state: "done" });
        onCopied?.(t(`example.${example}`), copied.nodes);
      },
      (error: unknown) => setCopying({ example, state: maybeStored(error) ? "unsure" : "failed", reason: describe(error) }),
    );
  };
  return (
    <section aria-labelledby={title} className="mt-8 flex max-w-2xl flex-col gap-3 border-t border-border pt-6">
      <div className="flex flex-col gap-1">
        <h2 id={title} className="text-ui font-medium text-foreground">
          {t("example.title")}
        </h2>
        <p className="text-ui max-w-prose text-pretty text-text-secondary">{t("example.hint")}</p>
      </div>
      <ul className="flex flex-col divide-y divide-border">
        {EXAMPLES.map((example) => {
          const name = t(`example.${example}`);
          const running = copying?.example === example && copying.state === "running";
          return (
            <li key={example} className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 py-3">
              <div className="flex min-w-0 max-w-prose flex-col gap-0.5">
                <span className="text-ui font-medium text-foreground">{name}</span>
                <span className="text-ui text-pretty text-text-secondary">{t(`example.${example}What`)}</span>
              </div>
              <Button
                variant="secondary"
                size="sm"
                aria-label={t("example.copyNamed", { title: name })}
                aria-disabled={copying?.state === "running" ? true : undefined}
                onClick={() => copy(example)}
              >
                {running ? t("example.copying") : t("example.copy")}
              </Button>
            </li>
          );
        })}
      </ul>
      <div role="status" className="text-ui text-pretty text-foreground">
        {copying?.state === "done" && onCopied === undefined ? <p>{t("example.done", { title: t(`example.${copying.example}`) })}</p> : null}
        {copying?.state === "failed" || copying?.state === "unsure" ? (
          <p className="flex items-start gap-2">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            <span>{t(copying.state === "failed" ? "example.failed" : "example.unsure", { title: t(`example.${copying.example}`), reason: copying.reason })}</span>
          </p>
        ) : null}
      </div>
    </section>
  );
}
