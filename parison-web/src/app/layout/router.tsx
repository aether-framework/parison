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
 * The routes of the shell.
 *
 * @remarks
 * `/setup` and `/login` are open, and so is `/connect`, where an agent's sign-in asks its person (it sends a
 * visitor without a session to the login and back); everything else is inside {@link AppLayout}, which sends visitors without a session
 * to one of the two. The server answers every route path with the shell, so links and reloads work anywhere.
 *
 * A screen that fails while rendering is replaced by a message in its own place: a document's or a settings page's
 * inside the editor, with the tabs and the explorer still there; the editor's or the start screen's inside the frame.
 * Only a failure of the frame itself takes the whole page.
 *
 * @packageDocumentation
 */

import { ErrorMessage, PaneError } from "@parison/ui";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { createBrowserRouter, Navigate, useRouteError } from "react-router";

import { PaneNotFound } from "@/components/PaneNotFound";
import { OrganizationScreen, OrganizationsEntry, OrganizationsScreen } from "@/routes/organization/OrganizationScreens";
import { DocumentScreen } from "@/editor/DocumentScreen";
import { FileScreen } from "@/files/FileScreen";
import { ProjectEditor } from "@/editor/Editor";
import { EmptyEditor } from "@/editor/EmptyEditor";
import { LoginScreen, SetupScreen } from "@/routes/account/AccountScreens";
import { AppLayout } from "@/app/layout/AppLayout";
import { JoinScreen, ResetScreen } from "@/routes/account/LinkScreens";
import { HowIWorkScreen } from "@/routes/project/places/HowIWork";
import { SuggestionInboxScreen } from "@/editor/suggestions/SuggestionInbox";
import { ProblemsScreen } from "@/routes/project/problems/ProblemsScreen";
import { ModulePlaceScreen } from "@/routes/project/places/ModulePlace";
import { ExportScreen, LanguagesScreen, MembersScreen, ModulesScreen, ProjectSettings, SettingsScreen } from "@/routes/project/ProjectScreens";
import { ChangelogScreen } from "@/news/Changelog";
import { WhatsNewScreen } from "@/news/WhatsNew";
import { ServerModulesScreen } from "@/routes/server/Modules";
import { ServerTemplatesScreen } from "@/routes/server/Templates";
import { PeopleScreen } from "@/routes/server/People";
import { ServerArea } from "@/routes/server/places";
import { SecurityLog } from "@/routes/server/securityLog/SecurityLog";
import { ServerSettingsScreen } from "@/routes/server/ServerSettings";
import { NewProviderScreen } from "@/routes/server/signIn/NewProvider";
import { ProviderScreen } from "@/routes/server/signIn/ProviderDetail";
import { SignInScreen } from "@/routes/server/signIn/SignInPlace";
import { StartScreen } from "@/routes/start/StartScreen";
import { FirstProjectScreen } from "@/onboarding/FirstProject";
import { ImportFilesScreen } from "@/onboarding/ImportFiles";
import { ProjectOnboardingScreen } from "@/onboarding/ProjectOnboarding";
import { WelcomeScreen } from "@/onboarding/Welcome";
import { YourAccountScreen } from "@/routes/account/YourAccount";
import { AgentsScreen } from "@/routes/account/agents/AgentsScreen";
import { ConsentScreen } from "@/routes/connect/ConsentScreen";
import { AgentOverviewScreen } from "@/routes/server/agents/AgentOverview";
import { LegalArea, LegalHome } from "@/legal/reader/LegalHome";
import { LicensePage, NoticePage, OpenSourcePage } from "@/legal/reader/OpenSource";
import { LegalDocumentPage, ModuleLicensePage, ModulesLegalPage } from "@/legal/reader/LegalPages";
import { LegalAdminScreen } from "@/routes/server/legal/LegalAdmin";
import { LegalDocumentEditor } from "@/routes/server/legal/LegalEditor";

/**
 * Shown for a path no route matches.
 *
 * @returns the screen
 */
function NotFoundScreen(): ReactElement {
  const { t } = useTranslation();
  return <PaneNotFound message={t("common.notFound")} to="/" linkLabel={t("common.toProjects")} />;
}

/**
 * Shown when the whole frame fails while rendering, instead of a blank page.
 *
 * @returns the screen
 */
function RouteErrorScreen(): ReactElement {
  return (
    <main className="p-6">
      <ErrorMessage error={useRouteError()} onRetry={() => window.location.reload()} />
    </main>
  );
}

/**
 * Shown in place of a screen inside the frame that failed while rendering; the rest of the frame stays usable.
 *
 * @returns the message, where the screen would have been
 */
function PaneRouteError(): ReactElement {
  return <PaneError error={useRouteError()} onRetry={() => window.location.reload()} />;
}

/**
 * The router of the shell.
 */
export const router = createBrowserRouter([
  {
    errorElement: <RouteErrorScreen />,
    children: [
      { path: "setup", element: <SetupScreen /> },
      { path: "login", element: <LoginScreen /> },
      { path: "join/:token", element: <JoinScreen /> },
      { path: "reset/:token", element: <ResetScreen /> },
      { path: "connect", element: <ConsentScreen /> },
      {
        element: <AppLayout />,
        children: [
          { index: true, element: <StartScreen />, errorElement: <PaneRouteError /> },
          { path: "welcome", element: <WelcomeScreen />, errorElement: <RouteErrorScreen /> },
          { path: "new-project", element: <FirstProjectScreen />, errorElement: <RouteErrorScreen /> },
          { path: "new-project/files", element: <ImportFilesScreen />, errorElement: <RouteErrorScreen /> },
          { path: "projects/:projectId/welcome", element: <ProjectOnboardingScreen />, errorElement: <RouteErrorScreen /> },
          { path: "projects/:projectId/whats-new", element: <WhatsNewScreen />, errorElement: <RouteErrorScreen /> },
          { path: "whats-new", element: <ChangelogScreen />, errorElement: <PaneRouteError /> },
          { path: "whats-new/:owner", element: <ChangelogScreen />, errorElement: <PaneRouteError /> },
          { path: "account", element: <YourAccountScreen />, errorElement: <PaneRouteError /> },
          { path: "account/agents", element: <AgentsScreen />, errorElement: <PaneRouteError /> },
          {
            path: "legal",
            element: <LegalArea />,
            errorElement: <PaneRouteError />,
            children: [
              { index: true, element: <LegalHome /> },
              { path: "open-source", element: <OpenSourcePage /> },
              { path: "licenses/:key", element: <LicensePage /> },
              { path: "notices/:key", element: <NoticePage /> },
              { path: "modules", element: <ModulesLegalPage /> },
              { path: "modules/:module/:key", element: <ModuleLicensePage /> },
              { path: "d/:slug", element: <LegalDocumentPage /> },
            ],
          },
          {
            path: "server",
            element: <ServerArea />,
            errorElement: <PaneRouteError />,
            children: [
              { index: true, element: <Navigate to="people" replace /> },
              { path: "people", element: <PeopleScreen /> },
              { path: "modules", element: <ServerModulesScreen /> },
              { path: "templates", element: <ServerTemplatesScreen /> },
              { path: "sign-in", element: <SignInScreen /> },
              { path: "sign-in/new", element: <NewProviderScreen /> },
              { path: "sign-in/:key", element: <ProviderScreen /> },
              { path: "organizations", element: <OrganizationsScreen /> },
              { path: "organizations/:slug", element: <OrganizationScreen /> },
              { path: "agents", element: <AgentOverviewScreen /> },
              { path: "legal", element: <LegalAdminScreen /> },
              { path: "legal/:slug", element: <LegalDocumentEditor /> },
              { path: "security-log", element: <SecurityLog /> },
              { path: "settings", element: <ServerSettingsScreen /> },
            ],
          },
          {
            path: "projects/:projectId",
            element: <ProjectEditor />,
            errorElement: <PaneRouteError />,
            children: [
              {
                errorElement: <PaneRouteError />,
                children: [
                  { index: true, element: <EmptyEditor /> },
                  { path: "documents/:documentId", element: <DocumentScreen /> },
                  { path: "files/:fileId", element: <FileScreen /> },
                  {
                    element: <ProjectSettings />,
                    children: [
                      { path: "modules", element: <ModulesScreen /> },
                      { path: "members", element: <MembersScreen /> },
                      { path: "languages", element: <LanguagesScreen /> },
                      { path: "export", element: <ExportScreen /> },
                      { path: "settings", element: <SettingsScreen /> },
                      { path: "how-i-work", element: <HowIWorkScreen /> },
                      { path: "suggestions", element: <SuggestionInboxScreen /> },
                      { path: "problems", element: <ProblemsScreen /> },
                      { path: "places/:module/:place", element: <ModulePlaceScreen /> },
                    ],
                  },
                ],
              },
            ],
          },
          { path: "organizations", element: <OrganizationsEntry><OrganizationsScreen /></OrganizationsEntry>, errorElement: <PaneRouteError /> },
          { path: "organizations/:slug", element: <OrganizationsEntry><OrganizationScreen /></OrganizationsEntry>, errorElement: <PaneRouteError /> },
          { path: "*", element: <NotFoundScreen /> },
        ],
      },
    ],
  },
]);
