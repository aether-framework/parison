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
 * The first screen of a person who has no project: the guided first project for the server's first administrator,
 * and for everyone else a calm page that says they are in and who can add them.
 *
 * @packageDocumentation
 */

import { Button, buttonVariants, Loading } from "@parison/ui";
import { useEffect, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, Navigate, useNavigate } from "react-router";

import { getProjects, keys } from "@/api/parison";
import { getWelcome, markWelcomed, type WelcomeView } from "@/api/profile";
import { MotionProvider } from "@/components/illustration/motion";
import { invalidate, setResource, useResource } from "@/data/resource";
import type { FirstProjectState } from "@/onboarding/FirstProject";
import { WelcomeFrame } from "@/components/welcome";
import { useSession } from "@/session/session";

/** The cache key of whether the person was welcomed. */
export const WELCOME_KEY = "/api/v1/me/welcome";

/** How often the page without a project looks again whether someone added the person. */
const RECHECK_MS = 20_000;

/**
 * The page at `/welcome`, where the start page sends a person who has no project.
 *
 * @remarks
 * - A person who has a project by now goes to it.
 * - The server's administrator who was never welcomed is set up with the guided first project.
 * - Everyone else learns that they are signed in, that nobody has added them to a project yet, and who can; they may
 *   create a project of their own, as everyone on the server may. Seeing the page welcomes them.
 *
 * @returns the page
 */
export function WelcomeScreen(): ReactElement {
  const session = useSession();
  const projects = useResource(keys.projects, getProjects);
  const welcome = useResource<WelcomeView>(WELCOME_KEY, getWelcome);
  const user = session.state.kind === "user" ? session.state.user : null;
  if (projects.data === undefined || (welcome.data === undefined && welcome.status !== "error") || user === null) {
    return (
      <div className="flex min-h-svh">
        <Loading pane />
      </div>
    );
  }
  if (projects.data.length > 0) {
    return <Navigate to="/" replace />;
  }
  if (user.administrator && welcome.data?.firstWelcomedAt === null) {
    const state: FirstProjectState = { first: true };
    return <Navigate to="/new-project" replace state={state} />;
  }
  return (
    <MotionProvider>
      <NobodyYet name={user.displayName} administrator={user.administrator} welcomed={welcome.data === undefined ? undefined : welcome.data.firstWelcomedAt} />
    </MotionProvider>
  );
}

/**
 * "You're in": the page of a person without a project.
 *
 * @param props - the person's name, whether they administer the server, and when they were welcomed; `undefined`
 *   when that could not be read, which never marks them welcomed
 * @returns the page
 */
function NobodyYet({ name, administrator, welcomed }: { readonly name: string; readonly administrator: boolean; readonly welcomed: string | null | undefined }): ReactElement {
  const { t } = useTranslation();
  const session = useSession();
  const navigate = useNavigate();
  const marked = useRef(false);
  useEffect(() => {
    if (welcomed === null && !marked.current) {
      marked.current = true;
      markWelcomed().then(
        (view) => setResource(WELCOME_KEY, view),
        () => undefined,
      );
    }
  }, [welcomed]);
  // The page says the project opens here once someone adds the person, so it keeps looking on its own.
  useEffect(() => {
    const timer = setInterval(() => invalidate(keys.projects), RECHECK_MS);
    return () => clearInterval(timer);
  }, []);
  const [checked, setChecked] = useState(0);
  const signOut = (): void => {
    void session.logOut().then((signedOut) => {
      if (signedOut) {
        void navigate("/login", { replace: true });
      }
    });
  };
  if (administrator) {
    return (
      <WelcomeFrame title={t("welcome.emptyTitle")} intro={t("welcome.emptyIntro")} primary={{ label: t("welcome.createProject") }} onSubmit={() => void navigate("/new-project")} />
    );
  }
  return (
    <WelcomeFrame
      title={t("welcome.inTitle", { name })}
      intro={t("welcome.inIntro")}
      primary={null}
    >
      <div className="flex flex-col gap-5">
        <p className="text-sm leading-6 text-pretty text-foreground">{t("welcome.whoCan")}</p>
        <div className="flex flex-wrap items-center gap-2">
          <Link to="/new-project" className={buttonVariants({ variant: "secondary" })}>
            {t("welcome.ownProject")}
          </Link>
          <Button
            type="button"
            variant="tertiary"
            onClick={() => {
              invalidate(keys.projects);
              setChecked((count) => count + 1);
            }}
          >
            {t("welcome.checkAgain")}
          </Button>
        </div>
        {/* Says that a check found nothing; a project found opens instead. Keyed so a second check is read again. */}
        <p role="status" className="-mt-2 text-[0.8125rem] leading-5 text-muted-foreground">
          {checked === 0 ? null : <span key={checked}>{t("welcome.stillNothing")}</span>}
        </p>
        <p className="border-t border-foreground/10 pt-4 text-[0.8125rem] leading-5 text-muted-foreground">
          {t("welcome.signedInAs", { name })}{" "}
          <button type="button" onClick={signOut} className="font-medium text-foreground underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
            {t("common.signOut")}
          </button>
        </p>
      </div>
    </WelcomeFrame>
  );
}
