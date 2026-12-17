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
 * The parts the page of news, the changelog and the server's modules share: whose news it is, the kind of a change,
 * documentation links, and a highlight's picture.
 *
 * @packageDocumentation
 */

import { buttonVariants, cn } from "@parison/ui";
import {
  Bug,
  ChevronRight,
  CircleArrowUp,
  CirclePlus,
  ExternalLink,
  Repeat2,
  ShieldCheck,
  Wrench,
  type LucideIcon,
} from "lucide-react";
import { useEffect, useRef, useSyncExternalStore, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { pickClip, pickScreenshot } from "@/api/releases";
import type { LocalizedText, ModuleInfo, ReleaseEntry, ReleaseKind, ReleaseLink } from "@/api/types";
import { BrandMark } from "@/components/BrandMark";
import { DemoPicture, type DemoResolver } from "@/components/demo/DemoPicture";
import { Illustration } from "@/components/illustration/Illustration";
import { ModuleMark } from "@/editor/explorer/ModuleMark";
import { moduleLooks } from "@/lib/modules";
import { SHELL_IDENTITY } from "@/lib/palette";
import { isDark, subscribeTheme } from "@/lib/theme";
import { SHELL_OWNER, shownText } from "@/news/news";

/** The icon of each kind of change. */
export const KIND_ICONS: Readonly<Record<ReleaseKind, LucideIcon>> = {
  NEW: CirclePlus,
  IMPROVED: CircleArrowUp,
  FIXED: Bug,
  CHANGED: Repeat2,
  SECURITY: ShieldCheck,
  ACTION_NEEDED: Wrench,
};

/**
 * The text color of a kind: the outdated amber for what needs someone to act, the secondary ink for every other kind.
 *
 * @param kind - the kind
 * @returns the class
 */
export function kindColor(kind: ReleaseKind): string {
  return kind === "ACTION_NEEDED" ? "text-state-outdated-text" : "text-text-secondary";
}

/**
 * A kind of change as an icon and its word, in the kind's color, or in the secondary ink when nobody reading it has to
 * act on it: a step already done, or one folded among what concerns others.
 *
 * @param props - the kind, whether the word is plural, as a group's heading, and whether it is quiet
 * @returns the label
 */
export function KindLabel({ kind, group = false, quiet = false }: { readonly kind: ReleaseKind; readonly group?: boolean; readonly quiet?: boolean }): ReactElement {
  const { t } = useTranslation();
  const Icon = KIND_ICONS[kind];
  return (
    <span className={cn("inline-flex items-center gap-1.5 text-caption font-medium", quiet ? "text-text-secondary" : kindColor(kind))}>
      <Icon aria-hidden className="size-3.5 shrink-0" />
      {t(group ? `news.kinds.${kind}` : `news.kind.${kind}`)}
    </span>
  );
}

/**
 * The line that opens and closes a folded part, for the `summary` of a `details` element marked `group/fold`: its words
 * after a chevron that turns down when the part is open, in place of the browser's own triangle.
 *
 * @param props - the words, and whether they are a caption rather than interface text
 * @returns the summary
 */
export function FoldSummary({ children, small = false }: { readonly children: ReactNode; readonly small?: boolean }): ReactElement {
  return (
    <summary
      className={cn(
        "flex min-h-6 w-fit cursor-pointer list-none items-center gap-1 rounded-[6px] font-medium text-text-secondary outline-none select-none",
        "hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring [&::-webkit-details-marker]:hidden",
        small ? "text-caption" : "text-ui",
      )}
    >
      <ChevronRight
        aria-hidden
        className={cn(
          "shrink-0 transition-transform duration-200 group-open/fold:rotate-90 motion-reduce:transition-none rtl:-scale-x-100",
          small ? "size-3.5" : "size-4",
        )}
      />
      {children}
    </summary>
  );
}

/**
 * The look of an owner: Parison with its mark and its own identity, a module with its tile and identity color.
 */
export interface OwnerLook {
  /** The name to show. */
  readonly name: string;
  /** The language to mark on the name, when it is the owner's own. */
  readonly lang: string | undefined;
  /** The color the owner's pictures take. */
  readonly color: string;
  /** The mark beside the name. */
  readonly mark: ReactElement;
}

/**
 * Builds the lookup of how owners look.
 *
 * @param modules - the installed modules, once known
 * @param language - the interface language
 * @returns the lookup from owner and its name to its look
 */
export function ownerLooks(modules: readonly ModuleInfo[] | undefined, language: string): (owner: string, name: LocalizedText) => OwnerLook {
  const looks = moduleLooks(modules, language);
  return (owner, name) => {
    if (owner === SHELL_OWNER) {
      return { name: "Parison", lang: undefined, color: SHELL_IDENTITY, mark: <BrandMark className="size-5" /> };
    }
    const look = looks(owner);
    const shown = shownText(name, language);
    return { name: shown.text, lang: shown.lang, color: look.color, mark: <ModuleMark icon={look.icon} color={look.color} /> };
  };
}

/**
 * An entry's documentation links: each opens in a new tab without a referrer and shows its host and an external
 * mark, so a person knows they leave Parison and for where. Only `https:` addresses become links. A screen reader
 * hears what the documentation is about first, so links of several changes are told apart.
 *
 * @param props - the links, and the change they document, as its title or sentence
 * @returns the links, or nothing without any
 */
export function DocumentationLinks({ links, about }: { readonly links: readonly ReleaseLink[]; readonly about?: string | undefined }): ReactElement | null {
  const { t } = useTranslation();
  // The server only lets https links through; the page checks again, so nothing else can ever become a link here.
  const safe = links.filter((link) => link.url.startsWith("https://"));
  if (safe.length === 0) {
    return null;
  }
  return (
    <>
      {safe.map((link) => (
        <a
          key={link.url}
          href={link.url}
          target="_blank"
          rel="noopener noreferrer"
          referrerPolicy="no-referrer"
          className={buttonVariants({ variant: "tertiary", size: "sm", className: "max-w-full" })}
        >
          {about === undefined ? null : <span className="sr-only">{`${about}: `}</span>}
          <span className="truncate">{t("news.documentation", { host: link.host })}</span>
          <ExternalLink aria-hidden className="size-3.5" />
          <span className="sr-only">{t("news.newTab")}</span>
        </a>
      ))}
    </>
  );
}

/**
 * Follows the theme the page shows now.
 *
 * @returns `dark` or `light`
 */
export function useTheme(): "light" | "dark" {
  return useSyncExternalStore(subscribeTheme, () => (isDark() ? "dark" : "light"));
}

/**
 * A highlight's picture: its live demo where one can run, else its screenshot in the person's language and theme,
 * else its illustration or scene, else nothing.
 *
 * @remarks
 * A live demo is the real place that changed, in the person's language and theme, so it goes before a screenshot,
 * whose text is never translated; the screenshot or the illustration stands for it wherever it cannot run.
 * The screenshot sits in a 16:10 box sized before the file arrives, loads lazily and carries its translated
 * alternative text, marked `lang="en"` when it is the owner's own. An illustration takes the owner's color and plays
 * its scene only while `playing` is set.
 *
 * @param props - the highlight, the owner's color, whether its picture plays, its owner and how demos are found
 * @returns the picture, or nothing
 */
export function HighlightPicture({ entry, color, playing, owner, demos }: {
  readonly entry: ReleaseEntry;
  readonly color: string;
  readonly playing: boolean;
  readonly owner?: string;
  readonly demos?: DemoResolver;
}): ReactElement | null {
  const source = demos === undefined ? null : demos(owner, entry.demo);
  const still = <StillPicture entry={entry} color={color} playing={playing} />;
  return source === null ? still : <DemoPicture source={source} playing={playing} fallback={still} />;
}

/**
 * A highlight's clip, which plays while `playing` is set, else the first of its frames or its screenshot, else its
 * illustration or scene, else nothing.
 *
 * @param props - the highlight, the owner's color, and whether its scene plays
 * @returns the picture, or nothing
 */
function StillPicture({ entry, color, playing }: { readonly entry: ReleaseEntry; readonly color: string; readonly playing: boolean }): ReactElement | null {
  const { i18n } = useTranslation();
  const theme = useTheme();
  if (pickClip(entry.clip, i18n.language, theme) !== null) {
    return <CardClip entry={entry} playing={playing} />;
  }
  const first = entry.frames?.frames[0]?.screenshot;
  const shot = first !== undefined && pickScreenshot(first, i18n.language, theme) !== null ? first : entry.screenshot;
  const variant = pickScreenshot(shot, i18n.language, theme);
  if (variant !== null && shot !== undefined) {
    const alt = shownText(shot.alt, i18n.language);
    return (
      <img
        src={variant.url}
        alt={alt.text}
        lang={alt.lang}
        width={shot.width}
        height={shot.height}
        loading="lazy"
        decoding="async"
        data-screenshot={shot.name}
        className="block aspect-[16/10] h-auto w-full rounded-[9px] border border-foreground/10 bg-foreground/[0.04] object-cover"
      />
    );
  }
  const picture = entry.illustration;
  if (picture === undefined) {
    return null;
  }
  return (
    <span className="flex aspect-[16/10] items-center justify-center overflow-hidden [&>*]:h-full [&>*]:w-auto">
      <Illustration module={{ illustrations: [picture] }} name={picture.name} color={color} playing={playing} />
    </span>
  );
}

/**
 * A clip on a card of the page of news: its poster, and the clip playing muted in a loop while the page lets this card
 * play; the page's own control pauses it, and its transcript is its description.
 *
 * @param props - the highlight with its clip, and whether it plays
 * @returns the clip, or `null` when it has no variant to show
 */
export function CardClip({ entry, playing }: { readonly entry: ReleaseEntry; readonly playing: boolean }): ReactElement | null {
  const { i18n } = useTranslation();
  const theme = useTheme();
  const video = useRef<HTMLVideoElement | null>(null);
  const variant = pickClip(entry.clip, i18n.language, theme);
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
  if (entry.clip === undefined || variant === null) {
    return null;
  }
  const alt = shownText(entry.clip.alt, i18n.language);
  const transcript = shownText(entry.clip.transcript, i18n.language);
  return (
    <video
      ref={video}
      src={variant.url}
      poster={variant.poster}
      muted
      loop
      playsInline
      preload="none"
      width={entry.clip.width}
      height={entry.clip.height}
      aria-label={alt.text}
      aria-description={transcript.text}
      lang={alt.lang}
      className="block aspect-[16/10] h-auto w-full rounded-[9px] border border-foreground/10 bg-foreground/[0.04] object-cover"
    />
  );
}
