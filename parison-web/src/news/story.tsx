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
 * A release told as a story: the pictures, clips and frames of its sections, which one moves at a time, and the
 * sections, grid and lists the changelog lays a release out in.
 *
 * @packageDocumentation
 */

import { buttonVariants, cn } from "@parison/ui";
import { ArrowRight, ChevronDown, Maximize2, Pause, Play, X } from "lucide-react";
import { Dialog } from "radix-ui";
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  useSyncExternalStore,
  type ReactElement,
  type ReactNode,
} from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { pickClip, pickScreenshot } from "@/api/releases";
import type { ReleaseArea, ReleaseEntry, ReleaseScreenshot } from "@/api/types";
import { DemoPicture, type DemoResolver } from "@/components/demo/DemoPicture";
import { Illustration } from "@/components/illustration/Illustration";
import { useMotion } from "@/components/illustration/motion";
import { shownText, type GridGroup, type KindGroup } from "@/news/news";
import { DocumentationLinks, KindLabel, useTheme } from "@/news/parts";

/** The share of a moving picture that must be in view before it plays. */
const IN_VIEW = 0.6;

/**
 * Which moving picture plays on a page of stories: the first one in view, one at a time, as the page's motion and the
 * person's wishes allow.
 */
interface Playback {
  /** The key of the picture that plays, or `null`. */
  readonly playing: string | null;
  /** Whether pictures wait for the person to press play: less motion asked for, or a connection that saves data. */
  readonly waits: boolean;
  /** Whether the page's motion is paused. */
  readonly paused: boolean;
  /** Tells the page that a moving picture is in its box, and returns how to forget it. */
  readonly watch: (key: string, element: Element) => () => void;
  /** Plays one picture because the person asked for it, or pauses everything with `null`. */
  readonly choose: (key: string | null) => void;
}

/** The playback of the page; without a {@link StoryPlayback} around it, nothing moves. */
const PlaybackContext = createContext<Playback>({
  playing: null,
  waits: true,
  paused: true,
  watch: () => () => undefined,
  choose: () => undefined,
});

/**
 * Tells whether the browser asks to save data, or its connection is slow: then clips show their poster and play only
 * when asked.
 *
 * @returns `true` on a connection that saves data or is slower than 4G
 */
export function useSavesData(): boolean {
  return useSyncExternalStore(subscribeConnection, savesData, () => false);
}

/** The connection as browsers that support the Network Information API describe it. */
interface Connection extends EventTarget {
  /** Whether the person asked to save data. */
  readonly saveData?: boolean;
  /** The effective type of the connection, such as `4g` or `3g`. */
  readonly effectiveType?: string;
}

/**
 * Returns the connection, where the browser describes it.
 *
 * @returns the connection, or `undefined`
 */
function connection(): Connection | undefined {
  return (navigator as Navigator & { readonly connection?: Connection }).connection;
}

/**
 * Reads whether the connection saves data.
 *
 * @returns `true` when it asks to save data or is slower than 4G
 */
function savesData(): boolean {
  const current = connection();
  return current?.saveData === true || ["slow-2g", "2g", "3g"].includes(current?.effectiveType ?? "4g");
}

/**
 * Follows changes of the connection.
 *
 * @param notify - called on every change
 * @returns how to stop following
 */
function subscribeConnection(notify: () => void): () => void {
  const current = connection();
  current?.addEventListener("change", notify);
  return () => current?.removeEventListener("change", notify);
}

/**
 * Lets the moving pictures of a page take turns: the first one at least 60 % in view plays, and none other.
 *
 * @remarks
 * With the page's motion paused nothing plays; with less motion asked for or a connection that saves data, a picture
 * plays only after the person pressed its play button, and only that one. Pictures report their box with
 * {@link usePlaying}; the order on the page decides which goes first.
 *
 * @param props - the page
 * @returns the provider
 */
export function StoryPlayback({ children }: { readonly children?: ReactNode }): ReactElement {
  const { paused: pausedEverywhere, reducedMotion } = useMotion();
  // A pause pressed on one picture holds for this page only; the page's motion switch elsewhere stays as it was.
  const [stopped, setStopped] = useState(false);
  const paused = pausedEverywhere || stopped;
  const saves = useSavesData();
  const waits = reducedMotion || saves;
  const [inView, setInView] = useState<ReadonlyMap<string, Element>>(new Map());
  const [asked, setAsked] = useState<string | null>(null);
  const elements = useRef(new Map<Element, string>());
  const observer = useRef<IntersectionObserver | null>(null);

  const observe = useCallback((): IntersectionObserver | null => {
    if (observer.current === null && typeof IntersectionObserver !== "undefined") {
      observer.current = new IntersectionObserver((records) => {
        setInView((current) => {
          const next = new Map(current);
          for (const record of records) {
            const key = elements.current.get(record.target);
            if (key === undefined) {
              continue;
            }
            if (record.intersectionRatio >= IN_VIEW) {
              next.set(key, record.target);
            } else {
              next.delete(key);
            }
          }
          return next;
        });
      }, { threshold: [0, IN_VIEW, 1] });
    }
    return observer.current;
  }, []);

  useEffect(() => () => observer.current?.disconnect(), []);

  const watch = useCallback((key: string, element: Element) => {
    elements.current.set(element, key);
    observe()?.observe(element);
    return () => {
      elements.current.delete(element);
      observer.current?.unobserve(element);
      setInView((current) => {
        if (!current.has(key)) {
          return current;
        }
        const next = new Map(current);
        next.delete(key);
        return next;
      });
    };
  }, [observe]);

  const choose = useCallback((key: string | null) => {
    setAsked(key);
    setStopped(key === null);
  }, []);

  const playing = useMemo(() => {
    if (paused) {
      return null;
    }
    if (waits) {
      return asked !== null && inView.has(asked) ? asked : null;
    }
    if (asked !== null && inView.has(asked)) {
      return asked;
    }
    const ordered = [...inView.entries()].sort(([, first], [, second]) =>
      first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING ? -1 : 1);
    return ordered[0]?.[0] ?? null;
  }, [paused, waits, asked, inView]);

  const value = useMemo(() => ({ playing, waits, paused, watch, choose }), [playing, waits, paused, watch, choose]);
  return <PlaybackContext value={value}>{children}</PlaybackContext>;
}

/**
 * Reports a moving picture's box to the page and tells whether it plays.
 *
 * @param key - the picture's key, unique on the page
 * @param moves - whether the picture moves at all; a still one is never reported
 * @returns the ref for the box, whether it plays, whether the page waits for a press, and how to ask
 */
export function usePlaying(key: string, moves: boolean): {
  readonly ref: (element: Element | null) => void;
  readonly playing: boolean;
  readonly waits: boolean;
  readonly paused: boolean;
  readonly choose: (key: string | null) => void;
} {
  const { playing, waits, paused, watch, choose } = useContext(PlaybackContext);
  const forget = useRef<(() => void) | null>(null);
  const ref = useCallback((element: Element | null) => {
    forget.current?.();
    forget.current = element === null || !moves ? null : watch(key, element);
  }, [key, moves, watch]);
  return { ref, playing: moves && playing === key, waits, paused, choose };
}

/**
 * The play and pause control on a moving picture: it pauses everything that moves on the page, and plays this
 * picture again.
 *
 * @param props - whether the picture plays, its name, how to ask, and the size to name before playing
 * @returns the control
 */
function PlayControl({ playing, name, onChoose, size }: {
  readonly playing: boolean;
  readonly name: string;
  readonly onChoose: (play: boolean) => void;
  readonly size?: string;
}): ReactElement {
  const { t } = useTranslation();
  const Icon = playing ? Pause : Play;
  const words = playing ? t("news.story.pause") : size === undefined ? t("news.story.play") : t("news.story.playSize", { size });
  return (
    <button
      type="button"
      aria-label={t("news.story.controlAbout", { words, name })}
      onClick={() => onChoose(!playing)}
      className="glass-pane-strong absolute start-3 bottom-3 inline-flex h-8 items-center gap-1.5 rounded-full px-3 text-caption font-medium text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
    >
      <Icon aria-hidden className="size-3.5" />
      {words}
    </button>
  );
}

/**
 * A screenshot in the person's language and theme, in its 16:10 box, which opens at its full size on a press; or
 * nothing when it has no variant to show.
 *
 * @param props - the screenshot, extra classes, and whether it opens larger
 * @returns the picture, or `null`
 */
export function StoryShot({ screenshot, className, enlarge = true }: {
  readonly screenshot: ReleaseScreenshot | undefined;
  readonly className?: string;
  readonly enlarge?: boolean;
}): ReactElement | null {
  const { t, i18n } = useTranslation();
  const theme = useTheme();
  const [open, setOpen] = useState(false);
  const variant = pickScreenshot(screenshot, i18n.language, theme);
  if (variant === null || screenshot === undefined) {
    return null;
  }
  const alt = shownText(screenshot.alt, i18n.language);
  const image = (
    <img
      src={variant.url}
      alt={alt.text}
      lang={alt.lang}
      width={screenshot.width}
      height={screenshot.height}
      loading="lazy"
      decoding="async"
      className={cn("block aspect-[16/10] h-auto w-full bg-foreground/[0.04] object-cover", className)}
    />
  );
  if (!enlarge) {
    return image;
  }
  return (
    <Dialog.Root open={open} onOpenChange={setOpen}>
      <Dialog.Trigger
        aria-label={t("news.story.enlarge", { name: alt.text })}
        className="group/shot relative block w-full cursor-zoom-in outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset"
      >
        {image}
        <span aria-hidden className="glass-pane-strong absolute end-3 top-3 inline-flex size-8 items-center justify-center rounded-full text-foreground opacity-0 transition-opacity duration-150 group-hover/shot:opacity-100 group-focus-visible/shot:opacity-100 motion-reduce:transition-none">
          <Maximize2 className="size-3.5" />
        </span>
      </Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-50 bg-black/70" />
        <Dialog.Content
          className="fixed inset-0 z-50 flex cursor-zoom-out items-center justify-center p-6 outline-none"
          aria-describedby={undefined}
          // The content covers the whole window, so a click beside the picture lands here, not on the overlay: it
          // closes the picture as a click on the backdrop does; a click on the picture itself keeps it open.
          onClick={(event) => {
            if (event.target === event.currentTarget) {
              setOpen(false);
            }
          }}
        >
          <Dialog.Title className="sr-only">{alt.text}</Dialog.Title>
          <img
            src={variant.url}
            alt={alt.text}
            lang={alt.lang}
            width={screenshot.width}
            height={screenshot.height}
            className="block max-h-full w-auto max-w-full cursor-default rounded-[10px] border border-white/15 object-contain"
          />
          <Dialog.Close
            aria-label={t("news.story.close")}
            className="glass-pane-strong absolute end-4 top-4 inline-flex size-9 items-center justify-center rounded-full text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
          >
            <X aria-hidden className="size-4" />
          </Dialog.Close>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

/**
 * A clip: its poster until it plays, muted and in a loop while it is the page's playing picture, with its control,
 * its facts and its transcript.
 *
 * @param props - the entry with its clip, and the key it plays under
 * @returns the clip, or `null` when it has no variant to show
 */
function StoryClip({ entry, mediaKey }: { readonly entry: ReleaseEntry; readonly mediaKey: string }): ReactElement | null {
  const { t, i18n } = useTranslation();
  const theme = useTheme();
  const clip = entry.clip;
  const variant = pickClip(clip, i18n.language, theme);
  const { ref, playing, waits, choose } = usePlaying(mediaKey, variant !== null);
  const video = useRef<HTMLVideoElement | null>(null);
  // The poster loads only once the clip comes near the view, so a long page with folded releases loads none early.
  const [near, setNear] = useState(() => typeof IntersectionObserver === "undefined");
  const [box, setBox] = useState<Element | null>(null);
  const boxRef = useCallback((element: Element | null) => {
    ref(element);
    setBox(element);
  }, [ref]);
  useEffect(() => {
    if (box === null || near) {
      return undefined;
    }
    const observer = new IntersectionObserver((records) => {
      if (records.some((record) => record.isIntersecting)) {
        setNear(true);
        observer.disconnect();
      }
    }, { rootMargin: "600px" });
    observer.observe(box);
    return () => observer.disconnect();
  }, [box, near]);

  useEffect(() => {
    const element = video.current;
    if (element === null) {
      return;
    }
    if (playing) {
      element.preload = "auto";
      void element.play().catch(() => undefined);
    } else {
      element.pause();
    }
  }, [playing, variant?.url]);

  if (clip === undefined || variant === null) {
    return null;
  }
  const alt = shownText(clip.alt, i18n.language);
  const transcript = shownText(clip.transcript, i18n.language);
  const seconds = Math.max(1, Math.round(variant.durationMillis / 1000));
  const size = waits ? new Intl.NumberFormat(i18n.language, { style: "unit", unit: "megabyte", maximumFractionDigits: 1 }).format(variant.size / 1_000_000) : undefined;
  return (
    <figure className="flex min-w-0 flex-col gap-2">
      <div ref={boxRef} className="relative overflow-hidden rounded-[10px] border border-foreground/10 bg-foreground/[0.04]">
        <video
          ref={video}
          src={variant.url}
          poster={near ? variant.poster : undefined}
          muted
          loop
          playsInline
          preload="none"
          width={clip.width}
          height={clip.height}
          aria-label={alt.text}
          aria-description={transcript.text}
          lang={alt.lang}
          className="block aspect-[16/10] h-auto w-full object-cover"
        />
        <PlayControl playing={playing} name={alt.text} size={size} onChoose={(play) => choose(play ? mediaKey : null)} />
      </div>
      <figcaption className="flex flex-wrap items-baseline gap-x-3 gap-y-1 text-caption text-text-secondary">
        <span>{t("news.story.clipFacts", { count: seconds })}</span>
        <details className="group/transcript">
          <summary className="inline-flex cursor-pointer list-none items-center gap-1 rounded-[4px] text-foreground underline decoration-foreground/30 underline-offset-4 outline-none hover:decoration-foreground focus-visible:ring-2 focus-visible:ring-ring [&::-webkit-details-marker]:hidden">
            {t("news.story.transcript")}
            <ChevronDown aria-hidden className="size-3 transition-transform duration-200 group-open/transcript:rotate-180 motion-reduce:transition-none" />
          </summary>
          <p lang={transcript.lang} className="mt-1.5 max-w-prose text-ui text-pretty text-text-secondary">
            {transcript.text}
          </p>
        </details>
      </figcaption>
    </figure>
  );
}

/**
 * Frames: the step shown large, and the numbered steps beside each other, which the person moves through with a
 * press or the arrow keys; nothing moves on its own.
 *
 * @param props - the entry with its frames
 * @returns the frames, or `null` when a step has no variant to show
 */
function StoryFrames({ entry }: { readonly entry: ReleaseEntry }): ReactElement | null {
  const { t, i18n } = useTranslation();
  const [current, setCurrent] = useState(0);
  const steps = useRef<(HTMLButtonElement | null)[]>([]);
  const frames = entry.frames;
  if (frames === undefined || frames.frames.length === 0) {
    return null;
  }
  const count = frames.frames.length;
  const shown = frames.frames[Math.min(current, count - 1)];
  if (shown === undefined) {
    return null;
  }
  const go = (index: number): void => {
    const next = (index + count) % count;
    setCurrent(next);
    steps.current[next]?.focus();
  };
  return (
    <figure className="flex min-w-0 flex-col gap-3">
      <div className="overflow-hidden rounded-[10px] border border-foreground/10">
        <StoryShot screenshot={shown.screenshot} />
      </div>
      <ol aria-label={t("news.story.steps")} className="flex flex-wrap gap-x-2 gap-y-1.5">
        {frames.frames.map((frame, index) => {
          const caption = shownText(frame.caption, i18n.language);
          const active = index === current;
          return (
            <li key={frame.screenshot.name} className="min-w-0">
              <button
                ref={(element) => {
                  steps.current[index] = element;
                }}
                type="button"
                tabIndex={active ? 0 : -1}
                aria-current={active ? "step" : undefined}
                onClick={() => setCurrent(index)}
                onKeyDown={(event) => {
                  const step = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[event.key];
                  if (step !== undefined) {
                    event.preventDefault();
                    // In a right-to-left page the steps run from the right, so the side arrows swap.
                    const mirrored = document.documentElement.dir === "rtl" && (event.key === "ArrowLeft" || event.key === "ArrowRight");
                    go(current + (mirrored ? -step : step));
                  } else if (event.key === "Home" || event.key === "End") {
                    event.preventDefault();
                    go(event.key === "Home" ? 0 : count - 1);
                  }
                }}
                className={cn(
                  "flex min-h-8 items-center gap-2 rounded-[8px] px-2.5 py-1 text-start text-ui outline-none focus-visible:ring-2 focus-visible:ring-ring",
                  active ? "bg-primary/[0.08] font-medium text-foreground ring-1 ring-primary/50" : "text-text-secondary hover:bg-glass-hover hover:text-foreground",
                )}
              >
                <span className={cn("figures inline-flex size-5 shrink-0 items-center justify-center rounded-full text-caption font-semibold", active ? "bg-primary text-primary-foreground" : "bg-foreground/[0.08] text-foreground")}>
                  {index + 1}
                </span>
                <span lang={caption.lang} className="min-w-0 text-pretty">{caption.text}</span>
              </button>
            </li>
          );
        })}
      </ol>
    </figure>
  );
}

/**
 * The picture of a section of a story: its live demo where one runs, else its clip, its frames, its screenshot or its
 * illustration, else nothing.
 *
 * @param props - the owner, the entry, the owner's color, the key it plays under, and how demos are found
 * @returns the picture, or `null` without one
 */
export function StoryPicture({ owner, entry, color, mediaKey, demos }: {
  readonly owner: string;
  readonly entry: ReleaseEntry;
  readonly color: string;
  readonly mediaKey: string;
  readonly demos?: DemoResolver;
}): ReactElement | null {
  const { i18n } = useTranslation();
  const theme = useTheme();
  const source = demos === undefined ? null : demos(owner, entry.demo);
  const scene = entry.illustration?.scene === true;
  const moves = source !== null || (entry.clip === undefined && entry.frames === undefined && entry.screenshot === undefined && scene);
  const { ref, playing, waits, paused, choose } = usePlaying(`${mediaKey}:scene`, moves);
  if (source === null && pickClip(entry.clip, i18n.language, theme) !== null) {
    return <StoryClip entry={entry} mediaKey={mediaKey} />;
  }
  if (source === null && entry.frames !== undefined) {
    const frames = <StoryFrames entry={entry} />;
    return frames;
  }
  const still = entry.screenshot !== undefined && pickScreenshot(entry.screenshot, i18n.language, theme) !== null
    ? <StoryShot screenshot={entry.screenshot} />
    : entry.illustration === undefined ? null : (
      <span className="flex aspect-[16/10] items-center justify-center overflow-hidden bg-foreground/[0.03] [&>*]:h-full [&>*]:w-auto">
        <Illustration module={{ illustrations: [entry.illustration] }} name={entry.illustration.name} color={color} playing={playing} />
      </span>
    );
  if (source === null && still === null) {
    return null;
  }
  const name = shownText(entry.title ?? entry.text, i18n.language).text;
  return (
    <div ref={ref} className="relative overflow-hidden rounded-[10px] border border-foreground/10">
      {source === null ? still : <DemoPicture source={source} playing={playing} fallback={still} />}
      {moves && (playing || waits || paused) ? (
        <PlayControl playing={playing} name={name} onChoose={(play) => choose(play ? `${mediaKey}:scene` : null)} />
      ) : null}
    </div>
  );
}

/**
 * One section of a release's story: a highlight or a feature, its picture beside or above its text.
 *
 * @remarks
 * The release's first section, and every section marked wide, spans the page with its words below the picture; the
 * others stand beside their picture, sides alternating. A section without a picture is its words alone.
 *
 * @param props - the owner, the entry, how it is laid out, the owner's color, the key its picture plays under, how
 *   demos are found, where "Show me" leads, and the id its title takes
 * @returns the section
 */
export function StorySection({ owner, entry, layout, color, mediaKey, demos, showMe, titleId }: {
  readonly owner: string;
  readonly entry: ReleaseEntry;
  readonly layout: "wide" | "start" | "end";
  readonly color: string;
  readonly mediaKey: string;
  readonly demos?: DemoResolver;
  readonly showMe?: string | null;
  readonly titleId: string;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const title = shownText(entry.title ?? entry.text, i18n.language);
  const text = shownText(entry.text, i18n.language);
  const picture = <StoryPicture owner={owner} entry={entry} color={color} mediaKey={mediaKey} demos={demos} />;
  const words = (
    <div className={cn("flex min-w-0 flex-col gap-2", layout !== "wide" && "max-w-[34rem]")}>
      <KindLabel kind={entry.kind} />
      <h4 id={titleId} lang={title.lang} className="text-feature text-balance">
        {title.text}
      </h4>
      <p lang={text.lang} className="max-w-[65ch] text-reading text-pretty text-text-secondary">
        {text.text}
      </p>
      {(showMe === undefined || showMe === null) && entry.documentation.length === 0 ? null : (
        <div className="flex flex-wrap items-center gap-x-2 gap-y-1.5 pt-1">
          {showMe === undefined || showMe === null ? null : (
            <Link to={showMe} aria-label={t("news.showMeAbout", { title: title.text })} className={buttonVariants({ variant: "secondary", size: "sm" })}>
              {t("news.showMe")}
              <ArrowRight aria-hidden className="size-3.5 rtl:-scale-x-100" />
            </Link>
          )}
          <DocumentationLinks links={entry.documentation} about={title.text} />
        </div>
      )}
    </div>
  );
  return (
    <section
      aria-labelledby={titleId}
      data-story-section={entry.id}
      className={cn(
        "grid scroll-mt-6 gap-x-10 gap-y-4",
        layout === "wide" && "grid-cols-1",
        layout === "start" && "items-center @[52rem]:grid-cols-[minmax(0,1.45fr)_minmax(0,1fr)]",
        layout === "end" && "items-center @[52rem]:grid-cols-[minmax(0,1fr)_minmax(0,1.45fr)]",
      )}
      id={`story-${owner}-${entry.id}`}
    >
      {/* The words come first, for screen readers and on narrow screens, so a picture never reads as part of the
          section above; on a wide story column the picture leads where it spans the column or stands to the left. */}
      <div className="min-w-0">{words}</div>
      <div className={cn("min-w-0", (layout === "wide" || layout === "start") && "@[52rem]:-order-1")}>{picture}</div>
    </section>
  );
}

/**
 * The smaller changes with a title, in up to three columns by area, each a title over its sentence.
 *
 * @param props - the groups and the heading's id
 * @returns the grid
 */
export function StoryGrid({ groups, headingId }: { readonly groups: readonly GridGroup[]; readonly headingId: string }): ReactElement {
  const { t, i18n } = useTranslation();
  return (
    <section aria-labelledby={headingId} className="flex flex-col gap-5 border-t border-border/70 pt-8">
      <h4 id={headingId} className="text-feature">{t("news.story.more")}</h4>
      <div className={cn("grid gap-x-10 gap-y-8", groups.length > 1 && "md:grid-cols-2", groups.length > 2 && "xl:grid-cols-3")}>
        {groups.map((group) => {
          const area = group.area === null ? null : shownText(group.area.name, i18n.language);
          return (
            <div key={group.key} className="flex min-w-0 flex-col gap-4">
              <h5 lang={area?.lang} className="text-heading">
                {area !== null ? area.text : group.kind !== null ? t(`news.kinds.${group.kind}`) : t("news.story.otherArea")}
              </h5>
              <ul className="flex flex-col gap-4">
                {group.entries.map((entry) => {
                  const title = shownText(entry.title ?? entry.text, i18n.language);
                  const text = shownText(entry.text, i18n.language);
                  return (
                    <li key={entry.id} className="flex min-w-0 flex-col gap-1">
                      {group.kind === null ? <KindLabel kind={entry.kind} /> : null}
                      <span lang={title.lang} className="text-ui font-medium text-pretty">{title.text}</span>
                      <span lang={text.lang} className="text-ui text-pretty text-text-secondary">{text.text}</span>
                      {entry.documentation.length === 0 ? null : (
                        <span className="-ms-3 flex flex-wrap gap-1"><DocumentationLinks links={entry.documentation} about={title.text} /></span>
                      )}
                    </li>
                  );
                })}
              </ul>
            </div>
          );
        })}
      </div>
    </section>
  );
}

/** How many lines of a compact list show before "Show all". */
const LIST_SHOWN = 8;

/**
 * The smaller changes without a title, such as the fixes: one compact list per kind in two columns, each line led by
 * its area, the first eight shown and the rest a press away.
 *
 * @param props - the group, the owner's areas, whether the list is quiet, among what concerns others, and the level of
 *   its heading: 4 where no grid of smaller changes stands above it
 * @returns the list
 */
export function StoryList({ group, areas, quiet = false, level = 5 }: {
  readonly group: KindGroup;
  readonly areas: readonly ReleaseArea[];
  readonly quiet?: boolean;
  readonly level?: 4 | 5;
}): ReactElement {
  const Heading = level === 4 ? "h4" : "h5";
  const { t, i18n } = useTranslation();
  const [all, setAll] = useState(false);
  const headingId = useId();
  const listId = useId();
  const named = new Map(areas.map((area) => [area.id, shownText(area.name, i18n.language)]));
  const shown = all ? group.entries : group.entries.slice(0, LIST_SHOWN);
  return (
    <section aria-labelledby={headingId} className="flex flex-col gap-3">
      <Heading id={headingId} className="flex items-center gap-2">
        <KindLabel kind={group.kind} group quiet={quiet} />
        <span className="figures text-caption font-medium text-text-secondary">{group.entries.length}</span>
      </Heading>
      <ul id={listId} className="gap-x-10 md:columns-2 [&>li]:mb-2.5 [&>li]:break-inside-avoid">
        {shown.map((entry) => {
          const text = shownText(entry.text, i18n.language);
          const area = entry.area === undefined ? undefined : named.get(entry.area);
          return (
            <li key={entry.id} className="flex min-w-0 flex-col gap-0.5 text-ui text-pretty">
              <span>
                {area === undefined ? null : (
                  <span lang={area.lang} className="font-medium text-text-secondary">{t("news.story.areaLead", { area: area.text })} </span>
                )}
                <span lang={text.lang} className={quiet ? "text-text-secondary" : "text-foreground"}>{text.text}</span>
              </span>
              {entry.documentation.length === 0 ? null : (
                <span className="-ms-3 flex flex-wrap gap-1"><DocumentationLinks links={entry.documentation} about={text.text} /></span>
              )}
            </li>
          );
        })}
      </ul>
      {group.entries.length <= LIST_SHOWN ? null : (
        <button
          type="button"
          aria-expanded={all}
          aria-controls={listId}
          onClick={() => setAll((current) => !current)}
          className={cn(buttonVariants({ variant: "ghost", size: "sm" }), "-ms-2 self-start")}
        >
          {all ? t("news.story.showFewer") : t("news.story.showAll", { count: group.entries.length })}
          <ChevronDown aria-hidden className={cn("size-3.5 transition-transform duration-200 motion-reduce:transition-none", all && "rotate-180")} />
        </button>
      )}
    </section>
  );
}

