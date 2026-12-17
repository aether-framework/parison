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
 * The parts every page on the welcome glass shares: the page on the glass background with its step count, its quiet way
 * out and its one filled action, the choice cards people answer with, and the display cards that show without asking.
 *
 * @packageDocumentation
 */

import { Button, buttonVariants, cn, ErrorMessage, PrismPane } from "@parison/ui";
import { Check } from "lucide-react";
import { useEffect, useId, useRef, useState, type FocusEvent, type FormEvent, type ReactElement, type ReactNode, type RefObject } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { pathLimitRefusal } from "@/api/folders";
import { GlassBackground } from "@/components/background/GlassBackground";
import { BrandMark } from "@/components/BrandMark";
import { MotionToggle, useMotion } from "@/components/illustration/motion";
import { PathLimitProblem } from "@/components/pathProblems";
import { LanguageMenu } from "@/components/LanguageMenu";
import { useDocumentTitle } from "@/lib/title";

/**
 * The properties of {@link WelcomeFrame}.
 */
export interface WelcomeFrameProps {
  /** What the page is about, such as the project's name; shown beside the mark. */
  readonly context?: string;
  /** The heading: the question of the step, in the person's words. */
  readonly title: string;
  /** One or two sentences under the heading, or nothing. */
  readonly intro?: ReactNode;
  /**
   * The step and how many there are, counted from 1; `null` for a page that is not a step. `grownFrom` is the count the
   * person saw before, when an answer just added steps: the marks of the new steps then settle in one after the other
   * instead of the row jumping.
   */
  readonly step?: { readonly index: number; readonly count: number; readonly grownFrom?: number } | null;
  /** A key that changes with every step, so the heading takes the focus when the step changes. */
  readonly stepKey?: string;
  /** Goes back one step; no back without it, and none while the filled action is under way. */
  readonly onBack?: () => void;
  /** Leaves the step for later, or takes the quiet way out a page offers; no such action without it. */
  readonly onLater?: () => void;
  /**
   * Where the quiet way out leads, when it leads to another page rather than doing something: the action is then a
   * link, which the browser can also open in a tab of its own. Used instead of {@link WelcomeFrameProps.onLater}.
   */
  readonly laterTo?: string;
  /** The words of that action; "Later" when absent. */
  readonly laterLabel?: string;
  /** The one filled action, which the form submits, or `null` for none. */
  readonly primary: { readonly label: string; readonly busy?: boolean; readonly disabled?: boolean } | null;
  /** What submitting does. */
  readonly onSubmit?: () => void;
  /** Why the last action failed, or `null`. */
  readonly failure?: unknown;
  /** Whether the step holds cards side by side and takes the wide pane. */
  readonly wide?: boolean;
  /** The step's content. */
  readonly children?: ReactNode;
  /**
   * What just happened before the page opened, told above the step's question, such as the modules a turn-on brought
   * along and the documents it created.
   *
   * @defaultValue nothing
   */
  readonly notice?: ReactNode;
}

/**
 * A welcome page: the same glass the person just signed in on, one pane with the step's question, its answers and
 * its actions.
 *
 * @remarks
 * The page is a form: Enter on a card chooses it, Enter in a field or on the filled action continues. The heading takes
 * the focus when the page opens and whenever the step changes, so a keyboard or screen reader user starts each step
 * at its question. "Later" and "Back" are
 * quiet; the filled action is the only one. The background and every scene on the page pause together from one
 * control.
 *
 * @param props - the words, the step, the actions and the content
 * @returns the page
 */
export function WelcomeFrame({
  context,
  title,
  intro,
  step = null,
  stepKey,
  onBack,
  onLater,
  laterTo,
  laterLabel,
  primary,
  onSubmit,
  failure = null,
  wide = false,
  children,
  notice = null,
}: WelcomeFrameProps): ReactElement {
  const { t } = useTranslation();
  const { paused, reducedMotion } = useMotion();
  const heading = useRef<HTMLHeadingElement>(null);
  const footer = useRef<HTMLElement>(null);
  useDocumentTitle(context === undefined ? [title] : [title, context]);
  useEffect(() => {
    heading.current?.focus();
  }, [stepKey]);
  const footerEnd = useRef<HTMLSpanElement>(null);
  const quiet = onLater !== undefined || laterTo !== undefined;
  const hasFooter = onBack !== undefined || quiet || primary !== null;
  useDock(footer, footerEnd, hasFooter);
  const submit = (event: FormEvent<HTMLFormElement>): void => {
    event.preventDefault();
    if (primary !== null && primary.busy !== true && primary.disabled !== true) {
      onSubmit?.();
    }
  };
  return (
    // Clipped rather than hidden: a hidden overflow would make the page its own scroll container and keep the actions
    // from docking to the bottom of the screen.
    <div className="relative isolate min-h-svh overflow-clip bg-background text-foreground">
      <GlassBackground paused={paused || reducedMotion} />
      <div aria-hidden className="pointer-events-none absolute inset-0 bg-background/30" />
      <header className="relative z-10 flex items-center justify-between gap-3 px-4 pt-4 sm:px-8 sm:pt-8">
        <div className="flex min-w-0 items-center gap-3">
          <BrandMark className="shrink-0 text-rail-muted" />
          {context === undefined ? null : <span className="truncate text-ui font-medium text-text-secondary">{context}</span>}
        </div>
        <PrismPane className="flex shrink-0 items-center gap-0.5 rounded-[14px] p-0.5">
          <MotionToggle />
          <LanguageMenu />
        </PrismPane>
      </header>
      <main className="relative flex flex-col items-center px-4 pt-8 pb-16 sm:px-10 sm:pt-12">
        <div className={cn("w-full", wide ? "max-w-[46rem]" : "max-w-[30rem]")}>
          <PrismPane as="section" stacked aria-labelledby="welcome-title" className="flex flex-col p-6 sm:p-9">
            <form onSubmit={submit} noValidate className="flex flex-col">
              {notice === null || notice === undefined ? null : <div className="mb-6">{notice}</div>}
              {step === null || step.count < 2 ? null : <StepCount index={step.index} count={step.count} grownFrom={step.grownFrom ?? step.count} />}
              <header className="mb-6 flex flex-col gap-2">
                <h1 ref={heading} id="welcome-title" tabIndex={-1} className="text-2xl leading-8 font-semibold tracking-[-0.015em] text-balance outline-none">
                  {title}
                </h1>
                {intro === undefined || intro === null ? null : <div className="max-w-prose text-sm leading-6 text-pretty text-muted-foreground">{intro}</div>}
              </header>
              {children}
              {failure === null ? null : (
                <div className="mt-5">
                  <FailureMessage error={failure} />
                </div>
              )}
              {!hasFooter ? null : (
              // On a phone the quiet actions share one row and the filled action takes the whole width under it, in
              // the order the focus takes; from the small breakpoint on, the inner row dissolves into one line. On a
              // phone the footer also docks to the bottom of the screen, edge to edge of the pane, above the home
              // indicator, so the way on is never a long scroll away; at the end of the pane it rests in its place.
              <footer
                ref={footer}
                className={cn(
                  "welcome-dock mt-8 flex flex-col gap-3 border-t border-foreground/10 pt-5 sm:flex-row sm:flex-wrap sm:items-center sm:gap-x-2",
                  "max-sm:sticky max-sm:bottom-0 max-sm:z-10 max-sm:-mx-6 max-sm:-mb-6 max-sm:px-6 max-sm:pt-4 max-sm:pb-[max(1.5rem,env(safe-area-inset-bottom))]",
                )}
              >
                {onBack === undefined && !quiet ? null : (
                  <div className="flex min-w-0 items-center gap-2 sm:contents">
                    {onBack === undefined ? null : (
                      <Button type="button" variant="tertiary" className="-ms-3" onClick={onBack} disabled={primary?.busy === true}>
                        {t("welcome.back")}
                      </Button>
                    )}
                    <span className="flex-1" />
                    {laterTo !== undefined ? (
                      <Link to={laterTo} className={buttonVariants({ variant: "tertiary", className: "-me-3 sm:me-0" })}>
                        {laterLabel ?? t("welcome.later")}
                      </Link>
                    ) : onLater === undefined ? null : (
                      <Button type="button" variant="tertiary" className="-me-3 sm:me-0" onClick={onLater} disabled={primary?.busy === true}>
                        {laterLabel ?? t("welcome.later")}
                      </Button>
                    )}
                  </div>
                )}
                {primary === null ? null : (
                  <Button
                    type="submit"
                    className="w-full sm:ms-auto sm:w-auto"
                    disabled={primary.disabled === true || primary.busy === true}
                    aria-busy={primary.busy === true ? true : undefined}
                  >
                    {primary.label}
                  </Button>
                )}
              </footer>
              )}
            </form>
            {/* The pane's foot, where the docked actions come to rest. */}
            {hasFooter ? <span ref={footerEnd} aria-hidden className="pointer-events-none absolute inset-x-0 bottom-0 h-px" /> : null}
          </PrismPane>
        </div>
      </main>
    </div>
  );
}

/**
 * Remembers the step count a flow showed last, so the frame can let steps an answer just added settle in.
 *
 * @remarks
 * A flow whose answers add steps (choosing a module that works in languages, or Change on a row of the preview) passes
 * the result as `step.grownFrom` to {@link WelcomeFrame}. It survives the frame being drawn anew for the next step,
 * which is when a step added from the preview shows.
 *
 * @example
 * ```tsx
 * const grownFrom = useGrownFrom(count);
 * return <WelcomeFrame step={{ index, count, grownFrom }} … />;
 * ```
 *
 * @param count - the count the flow shows now
 * @returns the count shown before when it was smaller, otherwise `count`
 */
export function useGrownFrom(count: number): number {
  const [shown, setShown] = useState({ count, from: count });
  let current = shown;
  if (shown.count !== count) {
    current = { count, from: count > shown.count ? shown.count : count };
    setShown(current);
  }
  // Once the new marks have settled, a frame drawn anew for the next step shows them as they are.
  useEffect(() => {
    if (current.from === current.count) {
      return;
    }
    const settled = window.setTimeout(() => setShown((last) => ({ count: last.count, from: last.count })), GROW_SETTLE_MS);
    return () => window.clearTimeout(settled);
  }, [current.from, current.count]);
  return current.from;
}

/** How long the marks of added steps take to settle in, after which they count as seen. */
const GROW_SETTLE_MS = 1200;

/** The screens on which the actions of a welcome page dock to the bottom: below the small breakpoint. */
const DOCKED_QUERY = "(max-width: 39.99rem)";

/** The room kept between focused content and the docked actions, in pixels. */
const DOCK_GAP = 12;

/**
 * Looks after the actions while they dock to the bottom of a phone's screen.
 *
 * @remarks
 * Two things follow the dock. The page's scroll padding at the bottom is the footer's height, so the browser scrolls a
 * focused field or card above the actions rather than under them. And the footer carries `data-docked` only while it
 * floats over the content (the mark just after it, at the pane's foot, is below the screen), so it takes its glass
 * there and stays the pane's own plain foot once the person has scrolled to the end.
 *
 * @param footer - the page's footer, or a ref that holds nothing on a page without actions
 * @param end - the mark just after the footer, at the foot of the pane
 * @param present - whether the page has a footer, so the dock is looked after again when one appears
 */
function useDock(footer: RefObject<HTMLElement | null>, end: RefObject<HTMLElement | null>, present: boolean): void {
  useEffect(() => {
    const element = footer.current;
    if (!present || element === null || typeof window.matchMedia !== "function") {
      return;
    }
    const root = document.documentElement;
    const query = window.matchMedia(DOCKED_QUERY);
    const apply = (): void => {
      root.style.scrollPaddingBottom = query.matches ? `${element.offsetHeight + DOCK_GAP}px` : "";
    };
    apply();
    const resizes = typeof ResizeObserver === "function" ? new ResizeObserver(apply) : null;
    resizes?.observe(element);
    query.addEventListener("change", apply);
    const mark = end.current;
    const floats =
      mark === null || typeof IntersectionObserver !== "function"
        ? null
        : new IntersectionObserver(([entry]) => {
            const below = entry !== undefined && !entry.isIntersecting && entry.rootBounds !== null && entry.boundingClientRect.top >= entry.rootBounds.bottom;
            element.toggleAttribute("data-docked", below);
          });
    if (mark !== null) {
      floats?.observe(mark);
    }
    return () => {
      resizes?.disconnect();
      floats?.disconnect();
      query.removeEventListener("change", apply);
      root.style.scrollPaddingBottom = "";
    };
  }, [footer, end, present]);
}

/**
 * Brings a whole card into view when the keyboard moves onto it.
 *
 * @remarks
 * The card's native choice is visually hidden in its corner, so the browser alone would scroll only that corner into
 * view and leave the card half off a phone's screen. The card scrolls as far as needed and no further, keeping its
 * scroll margin and the page's scroll padding (the docked actions) clear; at once when the person asked for reduced
 * motion.
 *
 * @param event - the focus arriving on the card's choice
 */
function revealCard(event: FocusEvent<HTMLInputElement>): void {
  const input = event.currentTarget;
  const card = input.closest("label");
  let byKeyboard = true;
  try {
    byKeyboard = input.matches(":focus-visible");
  } catch {
    // A browser that cannot tell how the focus came counts it as the keyboard's.
  }
  if (card === null || !byKeyboard || typeof card.scrollIntoView !== "function") {
    return;
  }
  const reduced = typeof window.matchMedia === "function" && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  card.scrollIntoView({ block: "nearest", inline: "nearest", behavior: reduced ? "auto" : "smooth" });
}

/**
 * The count of the steps: where the person is and how many are left, in words and as a row of marks.
 *
 * @remarks
 * The marks have a fixed width, so a step added by an answer lengthens the row instead of squeezing the marks already
 * there; the mark of a new step grows in from its start, a little after the one before it, and appears at once under
 * reduced motion.
 *
 * @param props - the step, from 1, the count, and the count the person saw before (the count itself when nothing grew)
 * @returns the count
 */
function StepCount({ index, count, grownFrom }: { readonly index: number; readonly count: number; readonly grownFrom: number }): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="mb-5 flex items-center gap-3">
      <p className="text-caption font-medium text-text-secondary tabular-nums">{t("welcome.step", { index, count })}</p>
      <span aria-hidden className="flex min-w-0 flex-1 gap-1 overflow-hidden">
        {Array.from({ length: count }, (_, position) => (
          <span
            key={position}
            style={position >= grownFrom ? { transitionDelay: `${(position - grownFrom) * 90}ms` } : undefined}
            className={cn(
              "h-1 w-10 min-w-3 shrink rounded-full transition-[background-color,scale,opacity] duration-300 ease-out motion-reduce:transition-none",
              "origin-left rtl:origin-right",
              position >= grownFrom && "starting:scale-x-0 starting:opacity-0",
              position < index ? "bg-foreground/55" : "bg-foreground/12",
            )}
          />
        ))}
      </span>
    </div>
  );
}

/**
 * The properties of {@link ChoiceCard}.
 */
export interface ChoiceCardProps {
  /** Whether several cards of the group may be chosen (a box) or one (a round choice). */
  readonly multiple: boolean;
  /** The name of the group, for a round choice. */
  readonly name?: string;
  /** Whether the card is chosen. */
  readonly checked: boolean;
  /**
   * Changes the choice.
   *
   * @param checked - whether it is chosen now
   */
  readonly onChange: (checked: boolean) => void;
  /** The card's words, which are its accessible name. */
  readonly label: string;
  /** One line under the words, or nothing. */
  readonly description?: string | undefined;
  /** A picture above the words, or nothing. */
  readonly picture?: ReactNode;
  /** Something after the words, such as the language's own name. */
  readonly aside?: ReactNode;
  /** Takes the focus being on the card. */
  readonly onFocus?: () => void;
  /** Takes the focus leaving the card. */
  readonly onBlur?: () => void;
  /**
   * Takes the pointer resting on the card, `true`, and leaving it, `false`.
   *
   * @param over - whether the pointer is over the card
   */
  readonly onHover?: (over: boolean) => void;
  /** The language of the words, when it is not the page's. */
  readonly lang?: string;
}

/**
 * A choice as a card: the whole card is the target, its words name it, and a picture may show what the words alone
 * leave open.
 *
 * @remarks
 * The card is a native box or round choice under a label, so the keyboard, forms and assistive technology treat it
 * as one; the picture is decoration. A chosen card carries the cobalt edge and a check, never a fill, so the page keeps
 * its one filled action.
 *
 * @param props - the choice, its words and its picture
 * @returns the card
 */
export function ChoiceCard({ multiple, name, checked, onChange, label, description, picture, aside, onFocus, onBlur, onHover, lang }: ChoiceCardProps): ReactElement {
  return (
    <label
      onPointerEnter={onHover === undefined ? undefined : () => onHover(true)}
      onPointerLeave={onHover === undefined ? undefined : () => onHover(false)}
      className={cn(
        "group relative flex scroll-m-4 cursor-pointer flex-col gap-3 rounded-[14px] border p-3.5 transition-[border-color,background-color] duration-200 motion-reduce:transition-none",
        "has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-ring has-[:focus-visible]:ring-offset-2 has-[:focus-visible]:ring-offset-transparent",
        checked ? "border-primary bg-primary/[0.07]" : "border-foreground/12 bg-background/35 hover:border-foreground/25 hover:bg-background/50",
      )}
    >
      <input
        type={multiple ? "checkbox" : "radio"}
        name={name}
        checked={checked}
        onChange={(event) => onChange(event.target.checked)}
        onKeyDown={(event) => {
          // Enter on a card chooses it, as Space does; a person who presses it to choose never skips their answer.
          if (event.key === "Enter") {
            event.preventDefault();
            onChange(multiple ? !checked : true);
          }
        }}
        onFocus={(event) => {
          revealCard(event);
          onFocus?.();
        }}
        onBlur={onBlur}
        className="peer sr-only"
      />
      {picture === undefined || picture === null ? null : <span className="flex h-32 items-center justify-center overflow-hidden [&>*]:h-full [&>*]:w-auto">{picture}</span>}
      <span className="flex items-start gap-3">
        <span className="flex min-w-0 flex-1 flex-col gap-0.5">
          <span lang={lang} className="text-sm leading-5 font-semibold text-pretty">
            {label}
          </span>
          {description === undefined ? null : <span className="text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{description}</span>}
          {aside}
        </span>
        <span
          aria-hidden
          className={cn(
            "mt-0.5 inline-flex size-5 shrink-0 items-center justify-center border transition-colors duration-200 motion-reduce:transition-none",
            multiple ? "rounded-[6px]" : "rounded-full",
            checked ? "border-primary text-primary" : "border-foreground/25 text-transparent",
          )}
        >
          <Check className="size-3.5" strokeWidth={3} />
        </span>
      </span>
    </label>
  );
}

/**
 * A group of choice cards under a heading, such as the activities of one module.
 *
 * @param props - the heading, its mark, a line under it, whether the cards sit side by side, and the cards
 * @returns the group
 */
export function ChoiceGroup({
  heading,
  mark,
  hint,
  columns = true,
  children,
}: {
  readonly heading?: string | undefined;
  readonly mark?: ReactNode;
  readonly hint?: string | undefined;
  readonly columns?: boolean;
  readonly children?: ReactNode;
}): ReactElement {
  return (
    // Without a heading of its own, the group is named by the step's question.
    <fieldset aria-labelledby={heading === undefined ? "welcome-title" : undefined} className="flex min-w-0 flex-col gap-3">
      {heading === undefined ? null : (
        <legend className="mb-3 flex text-pretty items-center gap-2 text-ui font-medium text-text-secondary">
          {mark}
          {heading}
        </legend>
      )}
      {hint === undefined ? null : <p className="-mt-1.5 mb-1 text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{hint}</p>}
      <div className={cn("grid gap-3", columns && "sm:grid-cols-2")}>{children}</div>
    </fieldset>
  );
}

/**
 * The properties of {@link DisplayCard}.
 */
export interface DisplayCardProps {
  /** The line above the title that says whose news it is: a mark and a name. */
  readonly owner: ReactNode;
  /** The card's title, a heading of the page. */
  readonly title: string;
  /** The language of the title, when it is not the page's. */
  readonly titleLang?: string | undefined;
  /** The sentence under the title. */
  readonly text: string;
  /** The language of the sentence, when it is not the page's. */
  readonly textLang?: string | undefined;
  /** A picture above the words, a screenshot or an illustration; nothing for none. */
  readonly picture?: ReactNode;
  /** The card's actions under the words, such as "Show me" and documentation links. */
  readonly actions?: ReactNode;
  /** Takes the card getting the pointer or the focus, so its scene may play. */
  readonly onActive?: () => void;
  /** Takes the card losing the pointer and the focus. */
  readonly onInactive?: () => void;
}

/**
 * A card that shows something rather than asking: the same edge, ground and picture box as a {@link ChoiceCard}, with
 * a title, a sentence and its own actions instead of a choice.
 *
 * @remarks
 * The card is an `article` named by its title and is never a target as a whole, so its actions stay separate links and
 * buttons for the keyboard. Getting the pointer or the focus anywhere inside counts as being active, which a page
 * uses to let one card's scene play.
 *
 * @param props - the owner line, the words, the picture and the actions
 * @returns the card
 */
export function DisplayCard({ owner, title, titleLang, text, textLang, picture, actions, onActive, onInactive }: DisplayCardProps): ReactElement {
  const id = useId();
  return (
    <article
      aria-labelledby={id}
      onPointerEnter={onActive}
      onPointerLeave={onInactive}
      onFocus={onActive}
      onBlur={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget as Node | null)) {
          onInactive?.();
        }
      }}
      className="flex min-w-0 flex-col gap-3 rounded-[14px] border border-foreground/12 bg-background/35 p-3.5"
    >
      {picture === undefined || picture === null ? null : picture}
      <div className="flex min-w-0 flex-col gap-1">
        <p className="flex min-w-0 items-center gap-2 text-caption font-medium text-text-secondary">{owner}</p>
        <h2 id={id} lang={titleLang} className="text-sm leading-5 font-semibold text-pretty">
          {title}
        </h2>
        <p lang={textLang} className="text-[0.8125rem] leading-5 text-pretty text-muted-foreground">
          {text}
        </p>
      </div>
      {actions === undefined || actions === null ? null : <div className="mt-auto flex flex-col items-start gap-1.5">{actions}</div>}
    </article>
  );
}

/**
 * Says why a step failed: a refusal beyond the limits on exported paths with its places in the reader's language,
 * anything else as the kit's error message.
 *
 * @param props - what the step failed with
 * @returns the message
 */
function FailureMessage({ error }: { readonly error: unknown }): ReactElement {
  const refusal = pathLimitRefusal(error);
  return refusal === null ? <ErrorMessage error={error} /> : <PathLimitProblem refusal={refusal} />;
}
