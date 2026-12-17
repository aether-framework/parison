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

import { cn } from "@parison/ui";
import { Bot, Building2, FolderTree, LogIn, Puzzle, Scale, ScrollText, Server, Users, type LucideIcon } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Navigate, NavLink, Outlet } from "react-router";

import { useUser } from "@/session/session";

/**
 * One place of the Server area.
 */
export interface ServerPlace {
  /** The path below `/server`, such as `people`. */
  readonly path: string;
  /** The catalog key of its name. */
  readonly label: string;
  /** Its icon. */
  readonly icon: LucideIcon;
}

/**
 * The places of the Server area, in the order the navigation lists them.
 *
 * @remarks
 * Each place brings its route below `/server` in the router.
 */
export const SERVER_PLACES: readonly ServerPlace[] = [
  { path: "people", label: "server.people", icon: Users },
  { path: "organizations", label: "server.organizations", icon: Building2 },
  { path: "modules", label: "serverModules.place", icon: Puzzle },
  { path: "templates", label: "templates.place", icon: FolderTree },
  { path: "sign-in", label: "serverSignIn.place", icon: LogIn },
  { path: "agents", label: "agents.admin.place", icon: Bot },
  { path: "legal", label: "legal.admin.place", icon: Scale },
  { path: "security-log", label: "securityLog.place", icon: ScrollText },
  { path: "settings", label: "server.settings", icon: Server },
];

/**
 * Names the Server place of a path.
 *
 * @param pathname - the path of the location
 * @returns the catalog key of the place's name, or `null` outside the Server area
 */
export function serverPlaceOf(pathname: string): string | null {
  const match = /^\/server\/([^/]+)/.exec(pathname);
  return match === null ? null : (SERVER_PLACES.find((place) => place.path === match[1])?.label ?? null);
}

/**
 * The navigation of the Server area, where the explorer otherwise shows a project's content.
 *
 * @returns the list of places
 */
export function ServerNavigation(): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="flex flex-1 flex-col gap-0.5 px-1.5 py-1">
      <p className="px-2 pt-1 pb-1.5 text-caption font-medium text-muted-foreground">{t("server.area")}</p>
      <ul aria-label={t("server.navigation")} className="flex flex-col gap-0.5">
        {SERVER_PLACES.map((place) => {
          const Icon = place.icon;
          return (
            <li key={place.path}>
              <NavLink
                to={`/server/${place.path}`}
                className={({ isActive }) =>
                  cn(
                    "flex h-8 items-center gap-2 rounded-[7px] px-2 text-ui outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring",
                    isActive && "bg-glass-hover font-medium text-foreground",
                  )
                }
              >
                <Icon aria-hidden className="size-4 shrink-0 text-text-secondary" />
                <span className="truncate">{t(place.label)}</span>
              </NavLink>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

/**
 * The frame of the Server area: its places for server administrators, the start page for everyone else.
 *
 * @returns the current place, or a redirect
 */
export function ServerArea(): ReactElement {
  const user = useUser();
  if (!user.administrator) {
    return <Navigate to="/" replace />;
  }
  return (
    <div className="flex min-h-0 flex-1 flex-col overflow-auto">
      <Outlet />
    </div>
  );
}
