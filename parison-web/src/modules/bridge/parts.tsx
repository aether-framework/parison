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
 * Small pieces the module host's notices and states share, in the editor frame's compact glass look.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import type { LucideIcon } from "lucide-react";
import { useEffect, useRef, type ButtonHTMLAttributes, type ReactElement, type ReactNode } from "react";

/**
 * The properties of {@link StripButton}.
 */
export interface StripButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  /** Whether the button is the one that goes on, drawn filled. */
  readonly primary?: boolean;
}

/**
 * A compact button for notices and states, as tall as the editor's tabs.
 *
 * @param props - the button's properties and whether it is the primary one
 * @returns the button
 */
export function StripButton({ primary = false, className, type = "button", ...rest }: StripButtonProps): ReactElement {
  return (
    <button
      type={type}
      className={cn(
        "inline-flex h-7 shrink-0 items-center justify-center gap-1.5 rounded-[7px] px-2.5 text-ui font-medium whitespace-nowrap outline-none",
        "focus-visible:ring-2 focus-visible:ring-ring disabled:pointer-events-none disabled:opacity-50",
        primary
          ? "bg-primary text-primary-foreground hover:bg-primary/90"
          : "text-foreground hover:bg-glass-hover",
        className,
      )}
      {...rest}
    />
  );
}

/**
 * A polite live region for screen readers, mounted empty and filled after it is in the page.
 *
 * @remarks
 * Screen readers announce changes of a live region they already know, not the content a region is inserted with, so
 * the text is written in an effect after mounting. `null` keeps the text announced last, so a passing state such as
 * "Saving…" leaves the region alone; the same text again announces nothing.
 *
 * @param props - the text, or `null` to keep the last one
 * @returns the region
 */
export function LiveText({ text }: { text: string | null }): ReactElement {
  const region = useRef<HTMLSpanElement>(null);
  useEffect(() => {
    const element = region.current;
    if (element !== null && text !== null && element.textContent !== text) {
      element.textContent = text;
    }
  }, [text]);
  return <span ref={region} role="status" className="sr-only" />;
}

/**
 * The meaning of a notice strip, which sets its hue; see {@link NoticeStripProps.tone}.
 */
export type NoticeTone = "plain" | "attention" | "problem";

/** The wash and the hairline below each tone's strip; text on a wash stays the foreground color. */
const TONE_STRIP: Record<NoticeTone, string> = {
  plain: "border-border/70 bg-glass-hover",
  attention: "border-state-outdated/45 bg-state-outdated-wash",
  problem: "border-state-problem/45 bg-state-problem-wash",
};

/** The color of each tone's icon. */
const TONE_ICON: Record<NoticeTone, string> = {
  plain: "text-muted-foreground",
  attention: "text-state-outdated-text",
  problem: "text-state-problem-text",
};

/**
 * The properties of {@link NoticeStrip}.
 */
export interface NoticeStripProps {
  /** The icon before the message. */
  readonly icon: LucideIcon;
  /** The message. */
  readonly children: ReactNode;
  /** The buttons after the message. */
  readonly actions?: ReactNode;
  /**
   * What the strip means: `plain` is news that asks nothing and stays on the pane's glass; `attention` asks the person
   * to look or decide and takes the attention hue; `problem` says something did not work and takes the problem hue.
   */
  readonly tone?: NoticeTone;
  /** Whether the strip is announced as a status when it appears. */
  readonly live?: boolean;
  /** Extra classes. */
  readonly className?: string;
}

/**
 * A one-line notice across a pane, below its header: an icon, a sentence and its actions.
 *
 * @remarks
 * It wraps to a second line where the language needs it, keeping the actions together at the end; the icon stays
 * beside the message's first line. A live strip announces its message through a {@link LiveText} region filled after
 * the strip appeared.
 *
 * @param props - the icon, the message, the actions and the tone
 * @returns the strip
 */
export function NoticeStrip({ icon: Icon, children, actions, tone = "plain", live = false, className }: NoticeStripProps): ReactElement {
  const message = useRef<HTMLParagraphElement>(null);
  const region = useRef<HTMLSpanElement>(null);
  useEffect(() => {
    // The message's text, copied after every render: the region was mounted empty, so the copy is announced.
    const text = message.current?.textContent ?? "";
    if (live && region.current !== null && region.current.textContent !== text) {
      region.current.textContent = text;
    }
  });
  return (
    <div
      className={cn(
        "flex shrink-0 flex-wrap items-center gap-x-3 gap-y-1.5 border-b px-4 py-1.5 text-ui",
        TONE_STRIP[tone],
        className,
      )}
      data-tone={tone}
    >
      <div className="flex min-w-0 flex-1 basis-56 items-start gap-3">
        <Icon aria-hidden className={cn("mt-0.5 size-4 shrink-0", TONE_ICON[tone])} />
        <p ref={message} aria-hidden={live ? true : undefined} className="min-w-0 flex-1 text-pretty">
          {children}
        </p>
      </div>
      {live ? <span ref={region} role="status" className="sr-only" /> : null}
      {actions === undefined ? null : <div className="flex shrink-0 items-center gap-1">{actions}</div>}
    </div>
  );
}

/**
 * The properties of {@link PaneState}.
 */
export interface PaneStateProps {
  /** The icon above the heading. */
  readonly icon: LucideIcon;
  /** The heading. */
  readonly title: string;
  /** The explanation. */
  readonly children?: ReactNode;
  /** The buttons and links below. */
  readonly actions?: ReactNode;
  /** The technical detail, shown folded for those who need it. */
  readonly detail?: { readonly label: string; readonly text: string } | null;
}

/**
 * The state of a pane that cannot show what it should: a module that is unavailable, or a view that failed.
 *
 * @param props - the icon, the heading, the explanation, the actions and the detail
 * @returns the state
 */
export function PaneState({ icon: Icon, title, children, actions, detail }: PaneStateProps): ReactElement {
  return (
    <div className="flex flex-1 flex-col items-center justify-center px-5 py-10 sm:px-6">
      <div role="alert" className="flex w-full max-w-md flex-col gap-3">
        <span aria-hidden className="inline-flex size-8 items-center justify-center rounded-[9px] bg-glass-hover text-muted-foreground">
          <Icon className="size-4" />
        </span>
        <h2 className="text-base font-semibold text-balance">{title}</h2>
        {children === undefined ? null : <div className="flex flex-col gap-2 text-ui text-pretty text-muted-foreground">{children}</div>}
        {actions === undefined ? null : <div className="flex flex-wrap items-center gap-1.5 pt-1">{actions}</div>}
        {detail === undefined || detail === null ? null : (
          <details className="group border-t border-border/70 pt-3 text-caption text-muted-foreground">
            <summary className="w-fit cursor-pointer rounded-[5px] outline-none select-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring">
              {detail.label}
            </summary>
            <pre className="mt-2 max-h-48 overflow-auto rounded-[7px] bg-glass-hover p-2.5 font-mono text-caption leading-relaxed whitespace-pre-wrap text-foreground">
              {detail.text}
            </pre>
          </details>
        )}
      </div>
    </div>
  );
}
