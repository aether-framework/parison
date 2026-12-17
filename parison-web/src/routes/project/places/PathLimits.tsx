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
 * The section of a project's settings that keeps exported paths short enough for Windows, and lifts that limit when the
 * team asks for it.
 *
 * @packageDocumentation
 */

import { Button, Checkbox, Dialog, ErrorMessage, relativeTime } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { FolderTree, Ruler } from "lucide-react";
import { useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { folderKeys, getPathLimits, getPathViolations, setPathLimits } from "@/api/folders";
import { hasRole, type Project } from "@/api/types";
import { invalidate, useResource } from "@/data/resource";
import { pathMeasure } from "@/components/pathProblems";
import { PlainList, Section } from "@/routes/project/places/parts";

/**
 * The limits on exported paths in a project's settings, for its owners and administrators.
 *
 * @remarks
 * The section says what the limits keep safe in numbers (folders so deep, paths so long) and whether they apply. While
 * they apply, a secondary button lifts them, after a dialog in which the person ticks that they understand an export
 * may then not unpack on Windows and that the limits can only apply again once every path complies; the dialog's
 * confirm is refused until the box is ticked. While they are lifted, the section says who lifted them and when, lists
 * every path beyond the limits with where it is and which limit it breaks, and offers to apply the limits again: a
 * button that is refused with the count while anything is listed. Nothing here is a state color: the limits are a
 * setting, not work.
 *
 * @param props - the project
 * @returns the section, or nothing for a person who cannot change it
 */
export function PathLimitsSection({ project }: { project: Project }): ReactElement | null {
  const { t, i18n } = useTranslation();
  const manages = hasRole(project.role, "ADMIN");
  const limits = useResource(manages ? folderKeys.limits(project.id) : null, () => getPathLimits(project.id));
  const lifted = limits.data?.lifted === true;
  const violationsKey = manages && lifted ? `${folderKeys.limits(project.id)}/violations` : null;
  const violations = useResource(violationsKey, () => getPathViolations(project.id));
  const [asking, setAsking] = useState(false);
  const [acknowledged, setAcknowledged] = useState(false);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const box = useId();

  if (!manages) {
    return null;
  }

  const change = (lift: boolean): void => {
    setRunning(true);
    setFailure(null);
    setPathLimits(project.id, lift, lift)
      .then(() => {
        invalidate(folderKeys.limits(project.id));
        invalidate(`${folderKeys.limits(project.id)}/violations`);
        invalidate(folderKeys.tree(project.id));
        setAsking(false);
        setAcknowledged(false);
        toastStore.show({ kind: "success", message: lift ? t("folders.limits.liftedNow") : t("folders.limits.restored") });
      })
      .catch((reason: unknown) => setFailure(reason))
      .finally(() => setRunning(false));
  };

  const data = limits.data;
  const list = violations.data ?? [];
  const by = data?.liftedBy ?? null;
  const when = data?.liftedAt === null || data?.liftedAt === undefined ? null : relativeTime(data.liftedAt, i18n.language);

  return (
    <Section
      title={t("folders.limits.title")}
      {...(data === undefined ? {} : { hint: t("folders.limits.purpose", { depth: data.maxDepth, length: data.maxLength }) })}
    >
      {limits.status === "error" ? <ErrorMessage error={limits.error} onRetry={() => invalidate(folderKeys.limits(project.id))} /> : null}
      {data === undefined ? null : (
        <div className="flex flex-col gap-3">
          <p className="flex items-start gap-2 text-ui text-foreground">
            <Ruler aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />
            <span className="flex flex-col gap-0.5">
              <span className="text-pretty">{lifted ? t("folders.limits.lifted") : t("folders.limits.applies")}</span>
              {lifted && when !== null ? (
                <span className="text-caption text-muted-foreground">
                  {by === null ? t("folders.limits.liftedAt", { when }) : t("folders.limits.liftedBy", { name: by.displayName, when })}
                </span>
              ) : null}
            </span>
          </p>
          {lifted ? (
            <>
              {violations.status === "error" ? <ErrorMessage error={violations.error} onRetry={() => invalidate(violationsKey ?? "")} /> : null}
              {violations.status === "ready" && list.length === 0 ? <p className="text-ui text-text-secondary">{t("folders.limits.clear")}</p> : null}
              {list.length === 0 ? null : (
                <div className="flex flex-col gap-2">
                  <h3 className="text-ui font-medium">{t("folders.limits.violations")}</h3>
                  <PlainList>
                    {list.map((violation) => (
                      <li key={violation.id} className="flex min-h-11 items-center gap-3 py-2">
                        <FolderTree aria-hidden className="size-4 shrink-0 text-text-secondary" />
                        <span className="flex min-w-0 flex-1 flex-col gap-0.5">
                          <span className="truncate text-ui font-medium">{violation.name}</span>
                          <span className="font-mono text-caption break-all text-muted-foreground">{violation.path}</span>
                        </span>
                        <span className="flex shrink-0 flex-col items-end text-end text-caption text-text-secondary">
                          <span className="font-medium">{violation.kind === "too-deep" ? t("folders.limits.tooDeep") : t("folders.limits.tooLong")}</span>
                          <span>{pathMeasure(t, violation)}</span>
                        </span>
                      </li>
                    ))}
                  </PlainList>
                </div>
              )}
              <div className="flex flex-col items-start gap-2">
                <Button
                  variant="secondary"
                  disabled={running || list.length > 0 || violations.status !== "ready"}
                  {...(list.length > 0 ? { disabledReason: t("folders.limits.restoreBlocked", { count: list.length }) } : {})}
                  onClick={() => change(false)}
                >
                  {t("folders.limits.restore")}
                </Button>
                {list.length > 0 ? <p className="text-caption text-pretty text-text-secondary">{t("folders.limits.restoreBlocked", { count: list.length })}</p> : null}
              </div>
            </>
          ) : (
            <div>
              <Button variant="secondary" disabled={running} onClick={() => setAsking(true)}>
                {t("folders.limits.lift")}
              </Button>
            </div>
          )}
          {failure === null ? null : <ErrorMessage error={failure} />}
        </div>
      )}
      <Dialog
        open={asking}
        onOpenChange={(open) => {
          setAsking(open);
          setAcknowledged(false);
        }}
        title={t("folders.limits.liftTitle")}
        {...(data === undefined ? {} : { description: t("folders.limits.purpose", { depth: data.maxDepth, length: data.maxLength }) })}
        onSubmit={() => {
          if (acknowledged) {
            change(true);
          }
        }}
        footer={
          <>
            <Button type="button" variant="tertiary" onClick={() => setAsking(false)}>
              {t("common.cancel")}
            </Button>
            <Button type="submit" variant="destructive" disabled={!acknowledged || running}>
              {t("folders.limits.liftConfirm")}
            </Button>
          </>
        }
      >
        <label htmlFor={box} className="flex items-start gap-2.5 text-ui">
          <Checkbox id={box} className="mt-0.5" checked={acknowledged} onCheckedChange={setAcknowledged} />
          <span className="text-pretty">{t("folders.limits.liftAcknowledge", { project: project.name })}</span>
        </label>
        {failure === null ? null : <ErrorMessage error={failure} />}
      </Dialog>
    </Section>
  );
}
