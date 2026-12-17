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
 * Who a project belongs to, and how its owners move it to an organization or back to people.
 *
 * @packageDocumentation
 */

import { Button, ConfirmDialog, ErrorMessage, Label, Select, type ConfirmDialogRequest } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { getOrganizations, organizationKeys, type Organization } from "@/api/organizations";
import { keys, moveProject } from "@/api/parison";
import type { Project } from "@/api/types";
import { invalidate, useResource } from "@/data/resource";
import { Section, useChange } from "@/routes/project/places/parts";

/** The select value that stands for the people who own the project. */
const PEOPLE = "-";

/**
 * Lists the organizations a user may put a project into: those they own and, for a server administrator, every one.
 *
 * @remarks
 * Only a server administrator sees an organization without belonging to it, which the server answers with no role, so
 * such an organization counts as one the user manages.
 *
 * @param organizations - the organizations the user sees
 * @returns the organizations, in the order given
 */
export function movableTargets(organizations: readonly Organization[]): Organization[] {
  return organizations.filter((organization) => organization.role === "OWNER" || organization.role === null);
}

/**
 * The section of a project's settings that says who the project belongs to and, for its owners, moves it.
 *
 * @remarks
 * Moving is rare and changes who owns the project, so it is a select of the places the person may move it to and a
 * button that asks first, naming what happens to owners and teams.
 *
 * @param props - the project
 * @returns the section
 */
export function OwnershipSection({ project }: { project: Project }): ReactElement {
  const { t } = useTranslation();
  const owns = project.role === "OWNER";
  const organizations = useResource(owns ? organizationKeys.all : null, getOrganizations);
  const { change, running, failure } = useChange(keys.project(project.id));
  const [target, setTarget] = useState<string>((project.organization ?? null)?.slug ?? PEOPLE);
  const [question, setQuestion] = useState<ConfirmDialogRequest | null>(null);
  const targets = movableTargets(organizations.data ?? []);
  const home = project.organization ?? null;
  const current = home?.slug ?? PEOPLE;
  const targetName = (slug: string): string =>
    slug === PEOPLE ? t("ownership.personal") : targets.find((organization) => organization.slug === slug)?.name ?? home?.name ?? slug;

  const move = (): void => {
    const slug = target === PEOPLE ? null : target;
    const name = targetName(target);
    change("move", () => moveProject(project.id, slug, project.version), () => {
      invalidate(keys.projects);
      invalidate(organizationKeys.all);
      toastStore.show({ kind: "success", message: t("ownership.moved", { project: project.name, target: name }) });
    });
  };

  const canMove = owns && (targets.length > 0 || home !== null);
  const homeLink = home === null ? null : (
    <Link
      to={`/organizations/${home.slug}`}
      className="rounded-[4px] text-ui text-text-secondary underline underline-offset-3 outline-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
    >
      {t("ownership.open", { organization: home.name })}
    </Link>
  );
  const options = [
    { value: PEOPLE, label: t("ownership.personal") },
    ...targets.map((organization) => ({ value: organization.slug, label: organization.name })),
    ...(home === null || targets.some((organization) => organization.slug === home.slug) ? [] : [{ value: home.slug, label: home.name }]),
  ];

  return (
    <Section title={t("ownership.title")} hint={t("ownership.hint")}>
      {canMove ? null : (
        <p className="flex flex-wrap items-baseline gap-x-3 gap-y-1 text-ui">
          {home === null
            ? t("ownership.nowPersonal", { project: project.name })
            : t("ownership.nowOrganization", { project: project.name, organization: home.name })}
          {homeLink}
        </p>
      )}
      {!owns ? <p className="text-ui text-text-secondary">{t("ownership.onlyOwners")}</p> : null}
      {owns && organizations.status === "ready" && targets.length === 0 && home === null ? (
        <p className="text-ui text-text-secondary">{t("ownership.noOrganizations")}</p>
      ) : null}
      {canMove ? (
        <div className="flex flex-wrap items-end gap-3">
          <div className="flex min-w-0 basis-64 flex-col gap-1.5">
            <Label htmlFor="project-owner" className="text-ui font-medium">{t("ownership.belongsTo")}</Label>
            <Select
              id="project-owner"
              className="h-9"
              value={target}
              onValueChange={setTarget}
              options={options}
            />
          </div>
          <Button
            variant="secondary"
            disabled={target === current || running !== null}
            aria-busy={running === "move"}
            onClick={() =>
              setQuestion({
                title: t("ownership.moveTitle", { project: project.name, target: targetName(target) }),
                consequence: target === PEOPLE
                  ? t("ownership.moveToPeople")
                  : t("ownership.moveToOrganization", { organization: targetName(target) }),
                confirmLabel: t("ownership.moveConfirm", { target: targetName(target) }),
              })
            }
          >
            {t("ownership.move")}
          </Button>
          {homeLink === null ? null : <span className="flex h-9 items-center self-end">{homeLink}</span>}
        </div>
      ) : null}
      {failure === null ? null : <ErrorMessage error={failure} />}
      <ConfirmDialog
        request={question}
        onResolve={(confirmed) => {
          setQuestion(null);
          if (confirmed) {
            move();
          }
        }}
      />
    </Section>
  );
}
