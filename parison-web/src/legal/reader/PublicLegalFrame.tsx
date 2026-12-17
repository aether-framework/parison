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
 * The frame of the legal pages for someone who is not signed in.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, Outlet } from "react-router";
import { PrismPane } from "@parison/ui";

import { GlassBackground } from "@/components/background/GlassBackground";
import { BrandMark } from "@/components/BrandMark";
import { LanguageMenu } from "@/components/LanguageMenu";

/**
 * Whether a path belongs to the legal pages.
 *
 * @param pathname - the path
 * @returns `true` for `/legal` and every page below it
 */
export function isLegalPath(pathname: string): boolean {
  return pathname === "/legal" || pathname.startsWith("/legal/");
}

/**
 * Shows the legal pages to someone who is not signed in: the same pages, in a frame of their own with a way to sign
 * in, because a license, a privacy policy or a security contact must never sit behind a sign-in.
 *
 * @remarks
 * The frame is exactly as tall as the window and the page scrolls inside the pane, so the header and the pane's edge
 * stay in place however long the list of licenses is.
 *
 * @returns the frame with the current legal page
 */
export function PublicLegalFrame(): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="relative isolate h-svh overflow-clip bg-background text-foreground">
      <GlassBackground />
      <div aria-hidden className="pointer-events-none absolute inset-0 bg-background/40" />
      <div className="relative flex h-full flex-col gap-3 p-2 sm:p-4">
        <header className="flex shrink-0 items-center gap-3 px-2">
          <Link to="/legal" className="flex items-center gap-2 rounded-[7px] outline-none focus-visible:ring-2 focus-visible:ring-ring">
            <BrandMark className="size-5 text-rail-muted" />
            <span className="text-ui font-medium">{t("common.appName")}</span>
          </Link>
          <span className="flex-1" />
          <PrismPane className="rounded-[14px]">
            <LanguageMenu />
          </PrismPane>
          <Link
            to="/login"
            className="inline-flex h-8 items-center rounded-[8px] px-3 text-ui font-medium text-accent-text outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
          >
            {t("legal.signIn")}
          </Link>
        </header>
        <main className="mx-auto flex min-h-0 w-full max-w-[72rem] flex-1 flex-col">
          <PrismPane as="section" aria-label={t("legal.title")} className="flex min-h-0 flex-1 flex-col overflow-hidden">
            <Outlet />
          </PrismPane>
        </main>
      </div>
    </div>
  );
}
