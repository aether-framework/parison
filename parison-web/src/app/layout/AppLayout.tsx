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
 * The frame of the editor: the explorer on the left, the path and tools on top, and the work.
 *
 * @packageDocumentation
 */

import { useProjectLanguages, useWorkingLanguage } from "@parison/module-sdk";
import { Avatar, cn, DropdownMenu, ErrorMessage, IconButton, Kbd, languageName, Loading, SideChevron } from "@parison/ui";
import { Bot, Building2, ChevronRight, CircleUserRound, Keyboard, LogOut, Menu, Newspaper, PanelLeftClose, PanelLeftOpen, Scale, Server, UserRound, X } from "lucide-react";
import { Dialog } from "radix-ui";
import { useCallback, useEffect, useId, useLayoutEffect, useRef, useState, useSyncExternalStore, type CSSProperties, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Link, Navigate, Outlet, useLocation, useMatch, useNavigate } from "react-router";

import { folderKeys, getFolders } from "@/api/folders";
import { getChanges, getDocuments, getModules, getProject, keys } from "@/api/parison";
import type { Project, User } from "@/api/types";
import { BrandMark } from "@/components/BrandMark";
import { InterfaceLanguageItems } from "@/components/LanguageMenu";
import { reportedLanguages, reportsLanguages } from "@/editor/explorer/explorer";
import { folderChain } from "@/editor/explorer/folderTree";
import { ModuleMark } from "@/editor/explorer/ModuleMark";
import { requestReveal, subscribeReveal } from "@/editor/reveal";
import { ProjectSwitcher } from "@/editor/explorer/ProjectSwitcher";
import { useMediaQuery, useNow } from "@/editor/hooks";
import { applePlatform, modifierName } from "@/editor/keyNames";
import { ProjectTree } from "@/editor/explorer/ProjectTree";
import { openShortcutSheet } from "@/editor/ShortcutSheet";
import { explorerHidden, isExplorerKey, setExplorerHidden, useExplorerHidden } from "@/editor/sidebar";
import { placeKeyOf, usePlaceInfo } from "@/editor/places";
import stillBackground from "@/assets/account-background.webp";
import { invalidate, useResource } from "@/data/resource";
import { moduleLooks } from "@/lib/modules";
import { activeThemeChoice, setThemeChoice, subscribeTheme, type ThemeChoice } from "@/lib/theme";
import { ModuleHost } from "@/modules/bridge/host";
import { FrameNotices } from "@/modules/bridge/notices";
import { moduleRuntime, openDocumentIds, serverUpdated } from "@/modules/runtime/runtime";
import { documentTitle } from "@/lib/moduleNames";
import { SecondFactorNotice } from "@/routes/account/security/SecondFactorNotice";
import { AccessEndingNotices } from "@/routes/server/AccessEndingNotices";
import { serverPlaceOf, ServerNavigation } from "@/routes/server/places";
import { useSession } from "@/session/session";
import { decideEntry, forgetEntries, useNewsGate } from "@/news/gate";
import { changelogPath, changelogProjectOf, whatsNewPath } from "@/news/news";
import { useOnboardingGate } from "@/onboarding/gate";
import { onboardingPath, type OnboardingEntryState } from "@/onboarding/ProjectOnboarding";
import { ConsentStep, type AskInStep } from "@/legal/ConsentStep";
import { resetLegalGate } from "@/legal/gate";
import { isLegalPath, PublicLegalFrame } from "@/legal/reader/PublicLegalFrame";

/** Someone counts as active when their last change is this recent. */
const ACTIVE_WINDOW_MS = 15 * 60 * 1000;

/** Where the width of the explorer is remembered in this browser. */
const EXPLORER_WIDTH_KEY = "parison.explorer.width";

/** The explorer's width in pixels, unless the user drags it elsewhere. */
const EXPLORER_DEFAULT = 248;

/** The narrowest the explorer gets, so the tree still shows names. */
const EXPLORER_MIN = 200;

/** The widest the explorer gets, so the editor keeps the room. */
const EXPLORER_MAX = 480;

/** How far one arrow key press moves the splitter; with Shift three times as far. */
const EXPLORER_STEP = 16;

/** The id of the explorer pane, which the splitter and the buttons that hide and show it control. */
const EXPLORER_ID = "explorer";

/** The id of the button in the explorer's head that hides it. */
const HIDE_EXPLORER_ID = "explorer-hide";

/** The id of the button in the bar above the editor that shows the hidden explorer again. */
const SHOW_EXPLORER_ID = "explorer-show";

/** How long the hidden explorer takes to slide out of view, in milliseconds; it slides in as quickly. */
const EXPLORER_MOTION_MS = 140;

/** The media query of a person who asked for less motion. */
const REDUCED_MOTION_QUERY = "(prefers-reduced-motion: reduce)";

/** How often the indicator of who is at work asks the server again. */
const ACTIVE_REFRESH_MS = 60 * 1000;

/** The media query of the wide screens, where the explorer is a pane of its own rather than a sheet. */
const WIDE_QUERY = "(min-width: 64rem)";

/** The resource key of the latest changes the indicator of who is at work reads. */
const RECENT_CHANGES_KEY = `${keys.changes}#recent`;

/**
 * Keeps a width within the explorer's bounds.
 *
 * @param width - the wanted width in pixels
 * @returns the nearest allowed width, rounded to whole pixels
 */
function clampExplorer(width: number): number {
  return Math.round(Math.min(EXPLORER_MAX, Math.max(EXPLORER_MIN, width)));
}

/**
 * The width of the explorer, remembered in this browser.
 *
 * @returns the width in pixels, a way to change it, and a way to remember the current width
 */
function useExplorerWidth(): [number, (width: number) => void, (width: number) => void] {
  const [width, setWidth] = useState<number>(() => {
    try {
      const stored = Number(window.localStorage.getItem(EXPLORER_WIDTH_KEY));
      return stored > 0 ? clampExplorer(stored) : EXPLORER_DEFAULT;
    } catch {
      return EXPLORER_DEFAULT;
    }
  });
  const change = (next: number): void => setWidth(clampExplorer(next));
  const remember = (next: number): void => {
    try {
      window.localStorage.setItem(EXPLORER_WIDTH_KEY, String(clampExplorer(next)));
    } catch {
      // Without storage the width is forgotten on the next load.
    }
  };
  return [width, change, remember];
}

/**
 * The splitter between the explorer and the editor: drag it, or focus it and use the arrow keys, to resize the
 * explorer.
 *
 * @remarks
 * It follows the WAI-ARIA window splitter pattern: a focusable separator with its value in pixels, ArrowLeft and
 * ArrowRight moving it (three times as far with Shift), Home and End taking it to the narrowest and widest explorer,
 * and Enter or a double click restoring the usual width; the width is announced in pixels. It sits in the gap between
 * the two panes and shows a line only while it is hovered, dragged or focused.
 *
 * @param props - the explorer's width, how to change it while dragging, and how to remember it afterwards
 * @returns the splitter
 */
function ExplorerSplitter({
  width,
  onChange,
  onCommit,
}: {
  width: number;
  onChange: (width: number) => void;
  onCommit: (width: number) => void;
}): ReactElement {
  const { t } = useTranslation();
  const drag = useRef<{ x: number; width: number; last: number } | null>(null);
  const [dragging, setDragging] = useState(false);

  const set = (next: number): void => {
    onChange(next);
    onCommit(next);
  };

  return (
    <div
      role="separator"
      tabIndex={0}
      aria-orientation="vertical"
      aria-label={t("editor.resizeExplorer")}
      aria-controls={EXPLORER_ID}
      aria-valuenow={width}
      aria-valuetext={t("editor.explorerWidth", { width })}
      aria-valuemin={EXPLORER_MIN}
      aria-valuemax={EXPLORER_MAX}
      onPointerDown={(event) => {
        if (event.button !== 0) {
          return;
        }
        event.preventDefault();
        event.currentTarget.setPointerCapture(event.pointerId);
        drag.current = { x: event.clientX, width, last: width };
        setDragging(true);
      }}
      onPointerMove={(event) => {
        const start = drag.current;
        if (start !== null) {
          start.last = clampExplorer(start.width + event.clientX - start.x);
          onChange(start.last);
        }
      }}
      onPointerUp={(event) => {
        const start = drag.current;
        if (start !== null) {
          event.currentTarget.releasePointerCapture(event.pointerId);
          drag.current = null;
          setDragging(false);
          onCommit(start.last);
        }
      }}
      onPointerCancel={() => {
        drag.current = null;
        setDragging(false);
      }}
      onDoubleClick={() => set(EXPLORER_DEFAULT)}
      onKeyDown={(event) => {
        const step = event.shiftKey ? EXPLORER_STEP * 3 : EXPLORER_STEP;
        const next = {
          ArrowLeft: width - step,
          ArrowRight: width + step,
          Home: EXPLORER_MIN,
          End: EXPLORER_MAX,
          Enter: EXPLORER_DEFAULT,
        }[event.key];
        if (next !== undefined) {
          event.preventDefault();
          set(next);
        }
      }}
      className={cn(
        "group relative w-2 shrink-0 cursor-col-resize touch-none rounded-full outline-none",
        // The hit area reaches 8 px into each pane, so the handle is a 24 px target although the gap is 8 px.
        "before:absolute before:inset-y-0 before:-inset-x-2 before:content-['']",
        dragging && "is-dragging",
      )}
    >
      <span
        aria-hidden
        className={cn(
          "absolute inset-y-4 left-1/2 w-0.5 -translate-x-1/2 rounded-full transition-colors motion-reduce:transition-none",
          dragging ? "bg-primary" : "bg-transparent group-hover:bg-primary/50 group-focus-visible:bg-primary",
        )}
      />
    </div>
  );
}

/**
 * The open project, if the current screen belongs to one.
 *
 * @remarks
 * The changelog read for a project (`/whats-new?project=…`) belongs to that project as well, so the explorer shows the
 * project's content beside it instead of an empty pane.
 *
 * @returns the project's id and its state
 */
function useOpenProject(): { projectId: string | undefined; project: Project | undefined } {
  const match = useMatch("/projects/:projectId/*");
  const location = useLocation();
  const projectId = match?.params.projectId ?? changelogProjectOf(location.pathname, location.search);
  const project = useResource<Project>(projectId === undefined ? null : keys.project(projectId), () => getProject(projectId ?? ""));
  return { projectId, project: project.data };
}

/**
 * The language the person works in, at the foot of the explorer: shown only when the project's documents report work
 * or progress per language, which is when a language focus means something.
 *
 * @remarks
 * The choice is the person's language focus in the project, kept in their profile, so it follows them to another
 * browser and drives the markers of the tree. The options are the project's languages and any others its documents
 * report. The menu opens upward from the foot, and its chevron says so.
 *
 * @param props - the project
 * @returns the control, or nothing when no document works in languages
 */
function WorkingIn({ project }: { project: Project }): ReactElement | null {
  const { t, i18n } = useTranslation();
  const [focus, setFocus] = useWorkingLanguage(project.id);
  const languages = useProjectLanguages(project.id);
  const documents = useResource(keys.documents(project.id), () => getDocuments(project.id));
  const listed = documents.data ?? [];
  if (!reportsLanguages(listed)) {
    return null;
  }
  const options = [...languages.languages.languages];
  for (const tag of reportedLanguages(listed)) {
    if (!options.some((known) => known.toLowerCase() === tag.toLowerCase())) {
      options.push(tag);
    }
  }
  const source = languages.languages.source;
  /**
   * Names a language, and says so when it is the project's source.
   *
   * @param tag - the language tag
   * @returns the name
   */
  const label = (tag: string): string =>
    tag.toLowerCase() === source?.toLowerCase() ? t("editor.sourceLanguage", { language: languageName(tag, i18n.language) }) : languageName(tag, i18n.language);
  const name = focus === null ? t("editor.noLanguageFocus") : label(focus);
  return (
    <DropdownMenu.Root>
      <DropdownMenu.Trigger
        className={
          "flex h-8 w-full items-center gap-2 rounded-[7px] px-2 text-ui outline-none hover:bg-glass-hover "
          + "focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-glass-hover"
        }
      >
        <span className="shrink-0 text-text-secondary">{t("editor.workingIn")}</span>
        <span className="min-w-0 flex-1 truncate text-start font-medium">{name}</span>
        <SideChevron side="top" className="size-4 text-muted-foreground" />
      </DropdownMenu.Trigger>
      <DropdownMenu.Content side="top" align="start" className="w-[var(--radix-dropdown-menu-trigger-width)] min-w-52">
        <DropdownMenu.RadioGroup value={focus ?? ""} onValueChange={(value) => setFocus(value === "" ? null : value)}>
          <DropdownMenu.RadioItem value="">{t("editor.noLanguageFocus")}</DropdownMenu.RadioItem>
          {options.map((tag) => (
            <DropdownMenu.RadioItem key={tag} value={tag} textValue={label(tag)}>
              {label(tag)}
            </DropdownMenu.RadioItem>
          ))}
        </DropdownMenu.RadioGroup>
      </DropdownMenu.Content>
    </DropdownMenu.Root>
  );
}

/**
 * The person at the foot of the explorer, and their menu: how they work in the open project and its keyboard
 * shortcuts, the interface language, the theme, and signing out.
 *
 * @remarks
 * The menu opens upward from the foot, and its chevron says so. The interface language and the theme are groups of
 * choices inside the menu rather than submenus, so nothing has to open beside a menu that already fills a phone's
 * width, and each choice is one step away.
 *
 * @param props - the signed-in user, the open project if any, and what signing out does
 * @returns the account control
 */
function AccountMenu({ user, project, onSignOut }: { user: User; project: Project | undefined; onSignOut: () => void }): ReactElement {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const choice = useSyncExternalStore(subscribeTheme, activeThemeChoice);
  const role = project !== undefined ? t(`roles.${project.role}`) : user.administrator ? t("roles.administrator") : user.username;
  const id = useId();
  return (
    <DropdownMenu.Root>
      <DropdownMenu.Trigger
        aria-label={t("editor.accountMenu", { name: user.displayName })}
        className={
          "flex h-11 w-full items-center gap-2 rounded-[9px] px-1.5 text-start outline-none hover:bg-glass-hover "
          + "focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-glass-hover"
        }
      >
        <Avatar person={user} className="size-7 text-caption" />
        <span className="flex min-w-0 flex-1 flex-col">
          <span className="truncate text-ui font-medium">{user.displayName}</span>
          <span className="truncate text-caption text-muted-foreground">{role}</span>
        </span>
        <SideChevron side="top" className="size-4 text-muted-foreground" />
      </DropdownMenu.Trigger>
      <DropdownMenu.Content side="top" align="start" className="w-[var(--radix-dropdown-menu-trigger-width)] min-w-56">
        {project === undefined ? null : (
          <>
            <DropdownMenu.Item onSelect={() => void navigate(`/projects/${project.id}/how-i-work`)}>
              <UserRound aria-hidden className="size-4 shrink-0 text-text-secondary" />
              <span className="truncate">{t("editor.howIWorkIn", { project: project.name })}</span>
            </DropdownMenu.Item>
            <DropdownMenu.Item aria-keyshortcuts="?" onSelect={openShortcutSheet}>
              <Keyboard aria-hidden className="size-4 shrink-0 text-text-secondary" />
              <span className="min-w-0 flex-1 truncate">{t("shortcuts.title")}</span>
              <Kbd aria-hidden>?</Kbd>
            </DropdownMenu.Item>
            <DropdownMenu.Separator />
          </>
        )}
        <DropdownMenu.Item onSelect={() => void navigate("/account")}>
          <CircleUserRound aria-hidden className="size-4 shrink-0 text-text-secondary" />
          <span className="truncate">{t("yourAccount.title")}</span>
        </DropdownMenu.Item>
        <DropdownMenu.Item onSelect={() => void navigate("/account/agents")}>
          <Bot aria-hidden className="size-4 shrink-0 text-text-secondary" />
          <span className="truncate">{t("agents.place")}</span>
        </DropdownMenu.Item>
        <DropdownMenu.Item onSelect={() => void navigate("/legal")}>
          <Scale aria-hidden className="size-4 shrink-0 text-text-secondary" />
          <span className="truncate">{t("legal.title")}</span>
        </DropdownMenu.Item>
        {user.administrator ? (
          <DropdownMenu.Item onSelect={() => void navigate("/server/people")}>
            <Server aria-hidden className="size-4 shrink-0 text-text-secondary" />
            <span className="truncate">{t("server.menu")}</span>
          </DropdownMenu.Item>
        ) : null}
        {/* A server administrator manages every organization among the Server places; the others keep their own entry. */}
        {user.administrator ? null : (
          <DropdownMenu.Item onSelect={() => void navigate("/organizations")}>
            <Building2 aria-hidden className="size-4 shrink-0 text-text-secondary" />
            <span className="truncate">{t("organizations.menu")}</span>
          </DropdownMenu.Item>
        )}
        <DropdownMenu.Item onSelect={() => void navigate(changelogPath(project?.id))}>
          <Newspaper aria-hidden className="size-4 shrink-0 text-text-secondary" />
          <span className="truncate">{t("news.menu")}</span>
        </DropdownMenu.Item>
        <DropdownMenu.Separator />
        <DropdownMenu.Group aria-labelledby={`${id}-language`}>
          <DropdownMenu.Label id={`${id}-language`}>{t("editor.interfaceLanguage")}</DropdownMenu.Label>
          <InterfaceLanguageItems />
        </DropdownMenu.Group>
        <DropdownMenu.Separator />
        <DropdownMenu.Group aria-labelledby={`${id}-theme`}>
          <DropdownMenu.Label id={`${id}-theme`}>{t("editor.theme")}</DropdownMenu.Label>
          <DropdownMenu.RadioGroup value={choice} onValueChange={(value) => setThemeChoice(value as ThemeChoice)}>
            <DropdownMenu.RadioItem value="system">{t("common.themeSystem")}</DropdownMenu.RadioItem>
            <DropdownMenu.RadioItem value="light">{t("common.themeLight")}</DropdownMenu.RadioItem>
            <DropdownMenu.RadioItem value="dark">{t("common.themeDark")}</DropdownMenu.RadioItem>
          </DropdownMenu.RadioGroup>
        </DropdownMenu.Group>
        <DropdownMenu.Separator />
        <DropdownMenu.Item onSelect={onSignOut}>
          <LogOut aria-hidden className="size-4 shrink-0 text-text-secondary" />
          {t("common.signOut")}
        </DropdownMenu.Item>
      </DropdownMenu.Content>
    </DropdownMenu.Root>
  );
}

/**
 * The explorer: the project switcher, the project's content and places, and at the foot the language the person works
 * in and their account.
 *
 * @remarks
 * Beside the editor its head carries the button that hides it, so the document has the whole width; the sheet of a
 * narrow screen has its own close button instead.
 *
 * @param props - the signed-in user, what signing out does, and what hides the explorer, where it can be hidden
 * @returns the explorer
 */
function Explorer({ user, onSignOut, onHide }: { user: User; onSignOut: () => void; onHide?: () => void }): ReactElement {
  const { t } = useTranslation();
  const { project } = useOpenProject();
  const inServer = useMatch("/server/*") !== null && user.administrator;

  return (
    <div className="flex h-full flex-col">
      <div className="flex items-center gap-1 border-b border-border/70 p-1.5">
        <div className="min-w-0 flex-1">
          <ProjectSwitcher current={project} />
        </div>
        {onHide === undefined ? null : <ExplorerToggle shown onToggle={onHide} />}
      </div>
      <nav aria-label={t("common.mainNavigation")} className="flex min-h-0 flex-1 flex-col pt-1">
        {project !== undefined ? <ProjectTree key={project.id} project={project} /> : inServer ? <ServerNavigation /> : <div className="flex-1" />}
      </nav>
      <div className="flex flex-col gap-0.5 border-t border-border/70 p-1.5">
        {project === undefined ? null : <WorkingIn key={project.id} project={project} />}
        <AccountMenu user={user} project={project} onSignOut={onSignOut} />
      </div>
    </div>
  );
}

/**
 * The button that hides the explorer, in its head, or shows it again, in the bar above the editor, at the left edge
 * of the editor's pane where the explorer was.
 *
 * @remarks
 * Both say the key in their tooltip (Ctrl+B, Command+B on Apple platforms), carry it in `aria-keyshortcuts`, and tell
 * with `aria-expanded` whether the explorer they control is shown.
 *
 * @param props - whether the explorer is shown, and what the button does
 * @returns the button
 */
function ExplorerToggle({ shown, onToggle }: { shown: boolean; onToggle: () => void }): ReactElement {
  const { t } = useTranslation();
  const label = shown ? t("editor.hideExplorer") : t("editor.showExplorer");
  const keys = t("shortcuts.keys.explorer", { mod: modifierName(t("folders.keyControl")) });
  return (
    <IconButton
      id={shown ? HIDE_EXPLORER_ID : SHOW_EXPLORER_ID}
      label={label}
      icon={shown ? <PanelLeftClose /> : <PanelLeftOpen />}
      tooltip
      tooltipSide={shown ? "right" : "bottom"}
      tooltipContent={
        <span className="flex items-center gap-2">
          {label}
          <Kbd>{keys}</Kbd>
        </span>
      }
      aria-expanded={shown}
      aria-controls={EXPLORER_ID}
      aria-keyshortcuts={applePlatform() ? "Meta+B" : "Control+B"}
      onClick={onToggle}
      className={shown ? undefined : "-ml-1"}
    />
  );
}

/**
 * One place on the path of the navigation bar.
 */
interface PathSegment {
  /** Identifies the segment among its siblings. */
  key: string;
  /** The segment's name, also its tooltip when the name is cut short. */
  label: string;
  /** What the segment shows. */
  content: ReactNode;
  /** Where clicking the segment leads; segments without one or {@link PathSegment.onSelect} are plain text. */
  to?: string;
  /** What clicking the segment does instead of leading somewhere, such as showing a folder in the explorer. */
  onSelect?: () => void;
  /** The segment's accessible name when it does something, if its name alone does not say what. */
  action?: string;
  /** Whether the segment gives way first on a narrow bar. */
  secondary?: boolean;
}

/**
 * Where the user is, like the navigation bar of an IDE: project, content area, document.
 *
 * @remarks
 * The project segment leads back to the project's empty editor. On a narrow bar the content area is left out, the
 * product's name is left to the mark (and to screen readers), and the names before the last one shrink first, so the
 * place the user is at stays readable; every shortened name keeps its full form as a tooltip. The last segment is the
 * current page, unless the path leads nowhere.
 *
 * @returns the path
 */
function Breadcrumb(): ReactElement {
  const { t } = useTranslation();
  const { project } = useOpenProject();
  const location = useLocation();
  const inChangelog = location.pathname === "/whats-new" || location.pathname.startsWith("/whats-new/");
  if (project !== undefined) {
    return inChangelog ? <PathOf project={project} place={t("news.changelogTitle")} /> : <ProjectPath project={project} />;
  }
  const server = serverPlaceOf(location.pathname);
  if (server !== null) {
    return <PathOf project={undefined} area={t("server.area")} place={t(server)} />;
  }
  if (location.pathname === "/account") {
    return <PathOf project={undefined} place={t("yourAccount.title")} />;
  }
  if (location.pathname === "/account/agents") {
    return <PathOf project={undefined} area={t("yourAccount.title")} place={t("agents.place")} />;
  }
  if (inChangelog) {
    return <PathOf project={undefined} place={t("news.changelogTitle")} />;
  }
  if (isLegalPath(location.pathname)) {
    return <PathOf project={undefined} place={t("legal.title")} />;
  }
  return <PathOf project={undefined} />;
}

/**
 * The path inside a project, with its places named.
 *
 * @param props - the project
 * @returns the path
 */
function ProjectPath({ project }: { project: Project }): ReactElement {
  const location = useLocation();
  const placeOf = usePlaceInfo(project);
  const key = placeKeyOf(project.id, location.pathname);
  const place = key === null ? null : placeOf(key);
  return <PathOf project={project} place={place === null ? undefined : place.label} />;
}

/**
 * The segments of the path bar: the product, the project, the folders a document sits in (or the area of a place)
 * and the document, with its module's tile, or the place.
 *
 * @param props - the open project, if any, the area of a place outside a project (such as the Server area), if any,
 *   and the name of the place shown, if any
 * @returns the path
 */
function PathOf({ project, area, place }: { project: Project | undefined; area?: string; place?: string }): ReactElement {
  const { t, i18n } = useTranslation();
  const projectId = project?.id;
  const projectMatch = useMatch("/projects/:projectId");
  const documentMatch = useMatch("/projects/:projectId/documents/:documentId");
  const documentId = documentMatch?.params.documentId;
  const documents = useResource(projectId === undefined ? null : keys.documents(projectId), () => getDocuments(projectId ?? ""));
  const modules = useResource(keys.modules, getModules);
  const look = moduleLooks(modules.data, i18n.language);
  const document = documents.data?.find((candidate) => candidate.id === documentId);
  const folderTree = useResource(projectId === undefined || document === undefined ? null : folderKeys.tree(projectId), () => getFolders(projectId ?? ""));
  // On a path that leads nowhere the bar still shows the project, but no segment claims to be the current page.
  const known = projectMatch !== null || document !== undefined || place !== undefined;

  const segments: PathSegment[] = [
    {
      key: "brand",
      label: t("common.appName"),
      content: (
        <span className="flex items-center gap-2">
          <BrandMark className="size-4" />
          <span className="sr-only truncate sm:not-sr-only">{t("common.appName")}</span>
        </span>
      ),
    },
  ];
  if (project !== undefined) {
    segments.push({ key: "project", label: project.name, content: project.name, to: `/projects/${project.id}` });
  }
  if (document !== undefined) {
    const documentLook = look(document.module, document.type);
    const title = documentTitle(document, modules.data, i18n.language);
    // The path follows the team's folders; the module's tile beside the name still says what kind of document it is.
    const chain = folderChain(document.folder ?? null, folderTree.data?.folders ?? []);
    if (chain.length > 0 && projectId !== undefined) {
      // Each folder shows itself in the explorer, the way an editor's breadcrumbs lead into its file tree.
      for (const folder of chain) {
        segments.push({
          key: `folder:${folder.id}`,
          label: folder.name,
          secondary: true,
          content: <span className="truncate">{folder.name}</span>,
          onSelect: () => requestReveal(projectId, folder.id),
          action: t("folders.reveal", { name: folder.name }),
        });
      }
    } else if ((document.location ?? "") !== "") {
      // Until the folders are read, the path says where the document is without leading anywhere.
      const folders = document.location ?? "";
      segments.push({ key: "folders", label: folders, secondary: true, content: <span className="truncate">{folders}</span> });
    }
    segments.push({
      key: "document",
      label: title,
      content: (
        <span className="flex min-w-0 items-center gap-1.5">
          <ModuleMark icon={documentLook.icon} color={documentLook.color} />
          <span className="truncate">{title}</span>
        </span>
      ),
    });
  } else if (place !== undefined) {
    if (area !== undefined) {
      segments.push({ key: "area", label: area, content: area, secondary: true });
    }
    segments.push({ key: "place", label: place, content: place });
  }

  return (
    <nav aria-label={t("common.breadcrumb")} className="min-w-0 flex-1">
      <ol className="flex min-w-0 items-center gap-1.5 text-ui text-text-secondary">
        {segments.map((segment, index) => {
          const last = index === segments.length - 1;
          const current = last && known;
          return (
            <li
              key={segment.key}
              aria-current={current ? "page" : undefined}
              className={cn(
                "min-w-0 items-center gap-1.5",
                segment.secondary === true ? "hidden md:flex" : "flex",
                last ? "shrink font-medium text-foreground" : "shrink-[4]",
              )}
            >
              {index > 0 ? <ChevronRight aria-hidden className="size-3.5 shrink-0" /> : null}
              {segment.onSelect !== undefined && !current ? (
                <button
                  type="button"
                  onClick={segment.onSelect}
                  title={segment.action ?? segment.label}
                  aria-label={segment.action}
                  className="-mx-1 inline-flex h-6 min-w-0 cursor-default items-center truncate rounded-[5px] px-1 outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
                >
                  {segment.content}
                </button>
              ) : segment.to === undefined || current ? (
                <span className="truncate" title={segment.label}>
                  {segment.content}
                </span>
              ) : (
                <Link
                  to={segment.to}
                  title={segment.label}
                  className="-mx-1 inline-flex h-6 min-w-0 items-center truncate rounded-[5px] px-1 outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
                >
                  {segment.content}
                </Link>
              )}
            </li>
          );
        })}
      </ol>
    </nav>
  );
}

/**
 * The people who changed something in the last minutes, as a count and their avatars.
 *
 * @remarks
 * Inside a project it counts the people at work in that project, elsewhere in every project the user can see. The
 * latest changes are read again every minute and the window moves on with the clock, so people drop out of the count
 * once their last change is older than the window.
 *
 * @returns the indicator, or nothing while nobody is active
 */
function ActiveNow(): ReactElement | null {
  const { t } = useTranslation();
  const { projectId } = useOpenProject();
  const changes = useResource(RECENT_CHANGES_KEY, () => getChanges({ limit: 50 }));
  const now = useNow(ACTIVE_REFRESH_MS);
  useEffect(() => {
    const timer = window.setInterval(() => invalidate(RECENT_CHANGES_KEY), ACTIVE_REFRESH_MS);
    return () => window.clearInterval(timer);
  }, []);
  const people = new Map<string, { username: string; displayName: string }>();
  for (const change of changes.data ?? []) {
    const inScope = projectId === undefined || change.project.id === projectId;
    if (inScope && change.user !== null && now - new Date(change.at).getTime() < ACTIVE_WINDOW_MS) {
      people.set(change.user.username, change.user);
    }
  }
  if (people.size === 0) {
    return null;
  }
  return (
    <p
      className="hidden items-center gap-2.5 text-ui text-text-secondary md:flex"
      title={projectId === undefined ? t("common.activeNowHint") : t("common.activeNowProjectHint")}
    >
      <span aria-hidden className="size-2 rounded-full bg-live" />
      {t("common.activeNow", { count: people.size })}
      <span className="flex">
        {[...people.values()].slice(0, 4).map((person) => (
          <Avatar key={person.username} person={person} className="-ml-1.5 size-6 text-caption ring-2 ring-background first:ml-0" />
        ))}
      </span>
    </p>
  );
}

/**
 * The bar above the editor: where the user is and who is at work.
 *
 * @param props - the button that opens the explorer on narrow screens
 * @returns the bar
 */
function TopBar({ menu }: { menu: ReactNode }): ReactElement {
  return (
    <header className="flex h-9 shrink-0 items-center gap-3 border-b border-border/70 px-2.5">
      {menu}
      <Breadcrumb />
      <div className="ml-auto flex items-center gap-2.5">
        <ActiveNow />
      </div>
    </header>
  );
}

/**
 * Shows the editor to a logged-in user, or sends the visitor to the setup or the login.
 *
 * @remarks
 * The login receives the page that was asked for and returns there afterwards.
 *
 * The frame is an IDE's, made of Parison's glass: the explorer and the editor are two panes floating on the ink glass
 * of the account screens, the explorer's glass clearer, the editor's denser so text on it reads like on paper. The bar
 * with the path and tools sits at the top of the editor. On narrow screens the explorer opens as a sheet from the bar
 * instead, and closes again once the user went somewhere; only one of the two is ever mounted, so there is one tree.
 *
 * The frame hosts the module editors: the SDK's provider, the one toaster and confirm dialog, and below the bar the
 * persistent notices that the server was updated or that modules are served in development mode.
 *
 * Beside the editor the explorer can be hidden, with the button in its head or Ctrl+B (Command+B on Apple platforms),
 * so the document has the whole width; a button at the left of the bar, or the key again, shows it. The editor takes
 * the room at once while the explorer slides out over it, so a map or a table resizes once and not with every frame of
 * the motion; with reduced motion nothing slides. This browser remembers the choice for the person across reloads. A
 * button that disappears hands the focus to its counterpart, and hiding the explorer while the focus is in it moves the
 * focus to the button that shows it again, so the focus never stays in a hidden pane. On a narrow screen the key opens
 * and closes the sheet.
 *
 * The frame fills the window and never scrolls: its panes clip what reaches past them instead of becoming scroll
 * boxes, so neither the wheel nor focus moving to a field can shift the frame; what is long scrolls inside its pane.
 *
 * @returns the frame with the current screen, or a redirect
 */
export function AppLayout(): ReactElement {
  const { t } = useTranslation();
  const session = useSession();
  const location = useLocation();
  const navigate = useNavigate();
  // The sheet is open on the path it was opened at; once the user went somewhere, however they got there (a click,
  // the keyboard, a menu), it is closed.
  const [sheetPath, setSheetPath] = useState<string | null>(null);
  const sheetOpen = sheetPath === location.pathname;
  const setSheetOpen = (open: boolean): void => setSheetPath(open ? location.pathname : null);
  const [explorerWidth, setExplorerWidth, rememberExplorerWidth] = useExplorerWidth();
  // Whether the person is signing out here, so the sign-in that follows does not return to their page.
  const [signingOut, setSigningOut] = useState(false);
  const wide = useMediaQuery(WIDE_QUERY);
  const hidden = useExplorerHidden();
  const reducedMotion = useMediaQuery(REDUCED_MOTION_QUERY);
  // The explorer's motion while it slides in or out; `null` when it rests.
  const [motion, setMotion] = useState<"in" | "out" | null>(null);
  // The button that takes the focus once the explorer was hidden or shown, when the focus would be lost otherwise.
  const focusAfter = useRef<string | null>(null);
  const toggleExplorer = useCallback((): void => {
    const hide = !explorerHidden();
    const active = globalThis.document.activeElement;
    if (hide && active !== null && globalThis.document.getElementById(EXPLORER_ID)?.contains(active) === true) {
      focusAfter.current = SHOW_EXPLORER_ID;
    } else if (!hide && active?.id === SHOW_EXPLORER_ID) {
      focusAfter.current = HIDE_EXPLORER_ID;
    }
    setMotion(reducedMotion ? null : hide ? "out" : "in");
    setExplorerHidden(hide);
  }, [reducedMotion]);
  useLayoutEffect(() => {
    const id = focusAfter.current;
    focusAfter.current = null;
    if (id !== null) {
      globalThis.document.getElementById(id)?.focus();
    }
  }, [hidden]);
  useEffect(() => {
    if (motion === null) {
      return undefined;
    }
    const timer = setTimeout(() => setMotion(null), EXPLORER_MOTION_MS);
    return () => clearTimeout(timer);
  }, [motion]);
  // The welcome pages are full pages of their own, before any frame; a project's frame waits for its gate.
  const welcomeMatch = useMatch("/welcome");
  // Bringing files in is a step of creating a project, a full page like it.
  const newProjectMatch = useMatch("/new-project");
  const newProjectFilesMatch = useMatch("/new-project/files");
  const projectWelcomeMatch = useMatch("/projects/:projectId/welcome");
  const projectNewsMatch = useMatch("/projects/:projectId/whats-new");
  const frameless = welcomeMatch !== null || newProjectMatch !== null || newProjectFilesMatch !== null || projectWelcomeMatch !== null
    || projectNewsMatch !== null;
  const projectId = useMatch("/projects/:projectId/*")?.params.projectId;
  const atStart = useMatch("/projects/:projectId") !== null;
  const gate = useOnboardingGate(projectId, session.state.kind === "user" && !frameless);
  // After the onboarding's gate, the page of news, only on landing at the start with nothing open.
  const news = useNewsGate({
    projectId,
    active: session.state.kind === "user" && !frameless && gate === "enter",
    atStart,
    openWork: openDocumentIds().length > 0 || serverUpdated(),
  });
  // A folder asked to be shown from the path bar or the start page needs the explorer: on a narrow screen, its sheet.
  const pathname = location.pathname;
  // Beside the editor, a hidden explorer is shown again.
  useEffect(
    () =>
      subscribeReveal(() => {
        if (!wide) {
          setSheetPath(pathname);
        } else if (explorerHidden()) {
          setExplorerHidden(false);
        }
      }),
    [wide, pathname],
  );
  // Ctrl+B hides and shows the explorer wherever the focus is, unless a view took the key for itself; on a narrow
  // screen it opens and closes the sheet.
  const framed = session.state.kind === "user" && !frameless;
  useEffect(() => {
    if (!framed) {
      return undefined;
    }
    const listener = (event: KeyboardEvent): void => {
      if (!isExplorerKey(event)) {
        return;
      }
      event.preventDefault();
      if (wide) {
        toggleExplorer();
      } else {
        setSheetPath((open) => (open === pathname ? null : pathname));
      }
    };
    globalThis.addEventListener("keydown", listener);
    return () => globalThis.removeEventListener("keydown", listener);
  }, [framed, wide, pathname, toggleExplorer]);

  switch (session.state.kind) {
    case "loading":
      return (
        <div className="flex h-svh">
          <Loading pane />
        </div>
      );
    case "unreachable":
      return (
        <main className="p-6">
          <ErrorMessage error={new Error(t("common.unreachable"))} onRetry={session.reload} />
        </main>
      );
    case "setup":
      return <Navigate to="/setup" replace />;
    case "anonymous":
    case "step":
      // Legal information is for everyone, signed in or not.
      if (isLegalPath(location.pathname)) {
        return <PublicLegalFrame />;
      }
      // A session that ran out comes back to the same page; after signing out, the next person starts at the start.
      return <Navigate to="/login" replace state={signingOut ? undefined : { next: location.pathname + location.search }} />;
    case "user":
      break;
  }

  const user = session.state.user;
  const leave = async (ask?: AskInStep): Promise<void> => {
    setSigningOut(true);
    let signedOut = false;
    try {
      signedOut = await session.logOut(ask);
    } finally {
      setSigningOut(signedOut);
    }
    if (signedOut) {
      resetLegalGate();
      forgetEntries();
      void navigate("/login", { replace: true });
    }
  };
  const signOut = (): void => {
    leave().catch(() => moduleRuntime().bridge.toast({ kind: "error", message: t("save.signOutFailed") }));
  };
  if (frameless) {
    return (
      <ModuleHost user={user}>
        <Outlet />
        <ConsentStep onSignOut={leave} />
      </ModuleHost>
    );
  }
  if (gate === "wait" || news === "wait") {
    return (
      <div className="flex h-svh">
        <Loading pane />
      </div>
    );
  }
  if (gate === "ask" && projectId !== undefined) {
    // An entry that starts with the onboarding has had its welcome; the page of news waits for the next landing.
    decideEntry(projectId);
    const entry: OnboardingEntryState = { from: location.pathname + location.search };
    return <Navigate to={onboardingPath(projectId)} replace state={entry} />;
  }
  if (news === "show" && projectId !== undefined) {
    return <Navigate to={whatsNewPath(projectId)} replace />;
  }

  const menu = wide ? (hidden ? <ExplorerToggle shown={false} onToggle={toggleExplorer} /> : null) : (
    <Dialog.Root open={sheetOpen} onOpenChange={setSheetOpen}>
      <Dialog.Trigger
        aria-label={t("common.menu")}
        title={t("common.menu")}
        className="-ml-1 inline-flex size-7 shrink-0 items-center justify-center rounded-[7px] text-muted-foreground outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
      >
        <Menu aria-hidden className="size-4" />
      </Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-black/50 data-[state=open]:animate-in data-[state=open]:fade-in-0 motion-reduce:animate-none" />
        <Dialog.Content
          aria-describedby={undefined}
          className="glass-pane-strong fixed inset-y-2 left-2 z-50 bg-glass-solid flex w-72 max-w-[calc(100vw-3.5rem)] flex-col overflow-hidden rounded-[14px] text-[0.8125rem] text-foreground outline-none data-[state=open]:animate-in data-[state=open]:slide-in-from-left motion-reduce:animate-none"
          onClick={(event) => {
            // A click with Ctrl, Command or Shift selects rows in the tree and opens nothing, so the sheet stays.
            const selecting = event.ctrlKey || event.metaKey || event.shiftKey;
            if (!selecting && (event.target as HTMLElement).closest("a, [role=treeitem]:not([aria-expanded])") !== null) {
              setSheetOpen(false);
            }
          }}
        >
          <div className="flex h-9 shrink-0 items-center gap-2 border-b border-border/70 pr-1 pl-2.5">
            <BrandMark className="size-4" />
            <span aria-hidden className="flex-1 truncate text-ui font-medium">
              {t("common.appName")}
            </span>
            <Dialog.Title className="sr-only">{t("common.mainNavigation")}</Dialog.Title>
            <Dialog.Close
              aria-label={t("common.closeMenu")}
              title={t("common.closeMenu")}
              className="inline-flex size-7 items-center justify-center rounded-[7px] text-muted-foreground outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
            >
              <X aria-hidden className="size-4" />
            </Dialog.Close>
          </div>
          <div className="min-h-0 flex-1">
            <Explorer user={user} onSignOut={signOut} />
          </div>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );

  return (
    <ModuleHost user={user}>
    <div className="relative isolate flex h-svh overflow-clip p-2 text-[0.8125rem] has-[.is-dragging]:cursor-col-resize has-[.is-dragging]:select-none">
      <div
        aria-hidden
        className="editor-backdrop absolute inset-0 -z-10"
        style={{ "--still-image": `url(${stillBackground})` } as CSSProperties}
      >
        <div className="absolute inset-0 bg-black/30 not-dark:hidden" />
      </div>
      {wide ? (
        <>
          {/* Hidden, the explorer stays mounted, so its tree keeps its open folders and its scroll; it is out of the
              layout at once and, while it slides out over the editor, inert. */}
          <aside
            id={EXPLORER_ID}
            hidden={hidden && motion !== "out"}
            inert={hidden}
            style={{ width: explorerWidth, animationDuration: `${EXPLORER_MOTION_MS}ms` }}
            className={cn(
              "glass-pane shrink-0 overflow-clip rounded-[14px]",
              hidden && "pointer-events-none absolute inset-y-2 left-2 z-20 animate-out fade-out-0 slide-out-to-left-6 fill-mode-forwards",
              !hidden && motion === "in" && "animate-in fade-in-0 slide-in-from-left-6",
              "ease-[cubic-bezier(0.16,1,0.3,1)] motion-reduce:animate-none",
            )}
          >
            <Explorer user={user} onSignOut={signOut} onHide={toggleExplorer} />
          </aside>
          {hidden ? null : <ExplorerSplitter width={explorerWidth} onChange={setExplorerWidth} onCommit={rememberExplorerWidth} />}
        </>
      ) : null}
      <div className="glass-pane-strong flex min-w-0 flex-1 flex-col overflow-clip rounded-[14px]">
        <TopBar menu={menu} />
        <FrameNotices />
        <AccessEndingNotices />
        <SecondFactorNotice />
        <main className="flex min-h-0 w-full flex-1 flex-col overflow-clip">
          <Outlet />
        </main>
      </div>
    </div>
    <ConsentStep onSignOut={leave} />
    </ModuleHost>
  );
}
