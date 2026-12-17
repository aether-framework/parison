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
 * The modules place of a project: what each installed module is for, whether the project uses it, and turning it on
 * or off.
 *
 * @packageDocumentation
 */

import { Button, ErrorMessage, Loading, Select } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Check, ChevronDown, ChevronUp, Puzzle, X } from "lucide-react";
import { useEffect, useId, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { folderKeys, getFolders, type Folder } from "@/api/folders";
import { disableModule, enableModule, enableModuleWithPlan, getDocuments, getEnablePlan, getModules, keys } from "@/api/parison";
import { hasRole, pickLocalized, type DocumentSummary, type ModuleInfo, type ModulePlan, type ModulesEnabled } from "@/api/types";
import { invalidate, useResource } from "@/data/resource";
import { DocumentName, useRepeatedNames } from "@/editor/explorer/DocumentName";
import { folderChain } from "@/editor/explorer/folderTree";
import { BROKEN_MODULE_ICON, moduleLooks, type ModuleLook } from "@/lib/modules";
import { dismissTurnedOn, keepTurnedOn, markTurnedOnSeen, useTurnedOn, type TurnedOn } from "@/lib/turnedOn";
import { documentTitle } from "@/lib/moduleNames";
import { changelogPath } from "@/news/news";
import { Empty, ModuleTile, moduleName, PlacePage, PlainList, ReadOnlyNote, Section, typeName, useChange, useProject } from "@/routes/project/places/parts";

/**
 * The modules installed on the server, and which of them the project uses.
 *
 * @remarks
 * Each module leads with its name and what it is for, and with the installed modules it adds to or that add to it, by
 * their names; its id, version, document types, extension points and contributions are one level deeper, under
 * "Details". Admins and owners turn modules on and off; everyone else sees which are on. The page has no primary
 * action: every row carries its own. "Turn on" first asks the server what would happen. When that is more than the
 * module itself, the row says so before anything changes: every module that goes on with it, with what it is needed
 * for, and every document that is created, with its name and the folder it goes into, which the person can pick;
 * nothing happens until the person agrees. Afterwards the row says what went on and links every created document.
 * Turning a module off never touches its documents: they stay in the project, can be read while the module is off,
 * and can be changed again once it is back on. So "Turn off" acts at once when no document uses the module and no
 * module the project uses works with it; otherwise it first says how many documents use it, what happens to them and
 * what goes missing from the modules it works with, can list the documents, and asks once more. An off module that
 * still has documents says they are kept. A module that failed to load says why and cannot be turned on. Turning a
 * module off is followed by a toast that turns it on again.
 *
 * @returns the place
 */
export function ModulesScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const project = useProject();
  const modules = useResource(keys.modules, getModules);
  const documents = useResource(keys.documents(project.id), () => getDocuments(project.id));
  const look = moduleLooks(modules.data, i18n.language);
  const { change, running, failure } = useChange(keys.project(project.id));
  const canManage = hasRole(project.role, "ADMIN");
  const language = i18n.language;
  const installed = [...(modules.data ?? [])].sort((a, b) => moduleName(a, language).localeCompare(moduleName(b, language)));

  // The server turns the module on with the modules it needs and creates its documents in one change, as the plan
  // the row showed said.
  const turnOn = (id: string, folder: string | null, done: (result: ModulesEnabled) => void): void => {
    let result: ModulesEnabled | null = null;
    change(id, async () => {
      result = await enableModuleWithPlan(project.id, id, folder);
    }, () => {
      if (result !== null) {
        done(result);
      }
    });
  };

  const turnOff = (module: ModuleInfo, id: string): void => {
    const name = moduleName(module, language);
    change(id, () => disableModule(project.id, id), () =>
      toastStore.show({
        kind: "info",
        message: t("modules.turnedOff", { name }),
        action: { label: t("modules.undo"), run: () => change(id, () => enableModule(project.id, id)) },
      }));
  };

  return (
    <PlacePage icon={Puzzle} title={t("project.modules")} purpose={t("modules.intro")}>
      {canManage ? null : <ReadOnlyNote>{t("modules.readOnly")}</ReadOnlyNote>}
      {failure === null ? null : <ErrorMessage error={failure} />}
      <Section title={t("modules.installed")} count={modules.data?.length}>
        {modules.status === "loading" ? <Loading /> : null}
        {modules.status === "error" ? <ErrorMessage error={modules.error} onRetry={() => invalidate(keys.modules)} /> : null}
        {modules.data?.length === 0 ? <Empty title={t("modules.none")} hint={t("modules.noneHint")} /> : null}
        {installed.length > 0 ? (
          <PlainList>
            {installed.map((module) => (
              <ModuleRow
                key={module.file}
                module={module}
                installed={installed}
                look={look(module.id ?? "")}
                enabled={module.id !== null && project.modules.includes(module.id)}
                documents={documents.data?.filter((document) => document.module === module.id)}
                projectId={project.id}
                projectModules={project.modules}
                canManage={canManage}
                busy={running === null ? undefined : t("modules.busy")}
                running={running === module.id}
                neededBy={installed
                  .filter((other) => other.id !== null && project.modules.includes(other.id) && (other.requires ?? []).includes(module.id ?? ""))
                  .map((other) => moduleName(other, language))}
                onTurnOn={turnOn}
                onTurnOff={(id) => turnOff(module, id)}
              />
            ))}
          </PlainList>
        ) : null}
      </Section>
    </PlacePage>
  );
}

/**
 * The properties of {@link ModuleRow}.
 */
interface ModuleRowProps {
  /** The module. */
  readonly module: ModuleInfo;
  /** Every installed module, for the names of those it adds to and of those that add to it. */
  readonly installed: readonly ModuleInfo[];
  /** How the module is shown: its icon and identity color. */
  readonly look: ModuleLook;
  /** Whether the project uses the module. */
  readonly enabled: boolean;
  /** The project's documents of the module; `undefined` until they have loaded. */
  readonly documents: DocumentSummary[] | undefined;
  /** The project id, for the links to the documents. */
  readonly projectId: string;
  /** The ids of the modules the project uses. */
  readonly projectModules: readonly string[];
  /** Whether the user may turn modules on and off. */
  readonly canManage: boolean;
  /** Why the button cannot be used now, while another change runs; `undefined` when it can. */
  readonly busy: string | undefined;
  /** Whether a change of this module is running. */
  readonly running: boolean;
  /** The names of the modules the project uses that need this one; it cannot be turned off while there are any. */
  readonly neededBy: readonly string[];
  /**
   * Called to turn the module on, with its id and the folder its documents go into, once the person agreed to what the
   * plan said; `done` receives what happened.
   */
  readonly onTurnOn: (id: string, folder: string | null, done: (result: ModulesEnabled) => void) => void;
  /** Called to turn the module off, with its id; when documents of it exist, only after the row explained it. */
  readonly onTurnOff: (id: string) => void;
}

/**
 * One module: its tile, name and purpose, how many documents use it, its details on demand, and its switch.
 *
 * @param props - the module, its state and the callbacks
 * @returns the row
 */
function ModuleRow({
  module,
  installed,
  look,
  enabled,
  documents,
  projectId,
  projectModules,
  canManage,
  busy,
  running,
  neededBy,
  onTurnOn,
  onTurnOff,
}: ModuleRowProps): ReactElement {
  const { t, i18n } = useTranslation();
  const repeated = useRepeatedNames(projectId);
  const [details, setDetails] = useState(false);
  const [asking, setAsking] = useState(false);
  /** The row's own button, where the focus returns when a question closes. */
  const rowButtonRef = useRef<HTMLButtonElement>(null);
  /** The question before the module goes off. */
  const offQuestionRef = useRef<HTMLDivElement>(null);
  /** Whether the question now closing gives the focus back to the row's button once that is there again. */
  const returnFocus = useRef(false);
  const [listed, setListed] = useState(false);
  /** What turning the module on would do, while the row asks; `null` when it does not ask. */
  const [plan, setPlan] = useState<ModulePlan | null>(null);
  /** The folder the person picked for the documents the module creates; `null` for the top of the project. */
  const [folder, setFolder] = useState<string | null>(null);
  /** Whether the row is asking the server for the plan. */
  const [planning, setPlanning] = useState(false);
  /** Why the plan could not be read; `null` when it could. */
  const [planFailure, setPlanFailure] = useState<unknown>(null);
  const id = module.id;
  // What turning the module on did, until the person dismisses it. The shell keeps it, so it survives the onboarding
  // that turning on the first module of a new project opens, and is told here again when the person comes back.
  const turnedOn = useTurnedOn(projectId);
  const kept = id === null ? undefined : turnedOn.find((each) => each.result.module === id);
  const detailsId = useId();
  const askingId = useId();
  const listId = useId();
  const language = i18n.language;
  const broken = module.state === "FAILED";
  const name = moduleName(module, language);
  const description = module.description === undefined ? null : pickLocalized(module.description, language);
  const inUse = documents?.length ?? 0;
  const list = (names: readonly string[]): string => new Intl.ListFormat(language, { type: "conjunction" }).format(names);
  const named = (target: string): ModuleInfo | undefined =>
    installed.find((candidate) => candidate.id === target && candidate.state === "ACTIVE");
  const addsTo = (module.integrations ?? []).flatMap((integration) => {
    const target = integration.active ? named(integration.module) : undefined;
    return target === undefined ? [] : [moduleName(target, language)];
  });
  const extendedBy = id === null ? [] : installed
    .filter((other) => other.state === "ACTIVE" && (other.integrations ?? []).some((integration) => integration.module === id && integration.active))
    .map((other) => moduleName(other, language));
  const contributions = (module.integrations ?? []).flatMap((integration) => integration.points);
  const needs = (module.requires ?? []).flatMap((target) => {
    const found = named(target);
    return found === undefined ? [] : [moduleName(found, language)];
  });
  // Turning off a module another one needs is refused; the button says so instead of failing after the press.
  const held = enabled && neededBy.length > 0 ? t("modules.neededBy", { modules: list(neededBy) }) : undefined;
  // What goes missing when the module goes off is only worth a question for modules the project uses.
  const used = (target: ModuleInfo): boolean => target.id !== null && projectModules.includes(target.id);
  const addsToUsed = (module.integrations ?? []).flatMap((integration) => {
    const target = integration.active ? named(integration.module) : undefined;
    return target === undefined || !used(target) ? [] : [moduleName(target, language)];
  });
  const extendedByUsed = id === null ? [] : installed
    .filter((other) => other.state === "ACTIVE" && used(other)
      && (other.integrations ?? []).some((integration) => integration.module === id && integration.active))
    .map((other) => moduleName(other, language));
  const worthAsking = inUse > 0 || addsToUsed.length > 0 || extendedByUsed.length > 0;

  // While a question is open, its own button is the only one that turns the module on or off: the row's button would
  // stand beside it under the same name.
  const askingOff = asking && enabled && worthAsking;
  const questioned = askingOff || (plan !== null && !enabled && id !== null);
  useEffect(() => {
    if (askingOff) {
      offQuestionRef.current?.focus();
    }
  }, [askingOff]);
  useEffect(() => {
    if (!questioned && returnFocus.current) {
      returnFocus.current = false;
      rowButtonRef.current?.focus();
    }
  }, [questioned]);
  const stopAsking = (): void => {
    returnFocus.current = true;
    setAsking(false);
  };

  const finished = (result: ModulesEnabled): void => {
    // Every turn-on is told until dismissed, also one that brought nothing along: the "On" alone is easy to miss.
    keepTurnedOn(projectId, result);
  };

  const askPlan = (target: string, into: string | null, firstAsk: boolean): void => {
    setPlanFailure(null);
    setPlanning(true);
    getEnablePlan(projectId, target, into)
      .then((answer) => {
        if (firstAsk && answer.modules.length <= 1 && answer.documents.length === 0) {
          onTurnOn(target, null, finished);
        } else {
          setPlan(answer);
        }
      })
      .catch((reason: unknown) => setPlanFailure(reason))
      .finally(() => setPlanning(false));
  };

  const press = (): void => {
    // While the plan is asked for, the button keeps its focus and says it is busy; a press then does nothing.
    if (id === null || planning) {
      return;
    }
    if (!enabled) {
      dismissTurnedOn(projectId, id);
      setFolder(null);
      askPlan(id, null, true);
    } else if (worthAsking) {
      setAsking(true);
    } else {
      setAsking(false);
      dismissTurnedOn(projectId, id);
      onTurnOff(id);
    }
  };

  return (
    <li className="flex flex-col gap-2 py-3">
      <div className="flex flex-wrap items-start gap-x-3 gap-y-2">
        <ModuleTile icon={broken ? BROKEN_MODULE_ICON : look.icon} color={broken ? "var(--destructive)" : look.color} />
        <div className="flex min-w-0 flex-1 basis-64 flex-col gap-0.5">
          <span className="text-ui font-medium">{name}</span>
          {description === null ? null : <span className="text-ui text-pretty text-text-secondary">{description}</span>}
          {needs.length > 0 || addsTo.length > 0 || extendedBy.length > 0 ? (
            <span className="text-ui text-pretty text-text-secondary">
              {[
                needs.length > 0 ? t("modules.needs", { modules: list(needs), count: needs.length }) : null,
                addsTo.length > 0 ? t("modules.addsTo", { modules: list(addsTo) }) : null,
                extendedBy.length > 0 ? t("modules.addedToBy", { modules: list(extendedBy) }) : null,
              ].filter((part) => part !== null).join(" · ")}
            </span>
          ) : null}
          {broken ? (
            <span className="text-ui text-pretty text-state-problem-text">{t("modules.failed", { problems: module.problems.join(" ") })}</span>
          ) : null}
          <span className="flex flex-wrap items-center gap-x-1.5 text-caption text-muted-foreground">
            {enabled && documents !== undefined ? (
              <>
                <span>{inUse === 0 ? t("modules.unused") : t("modules.usedBy", { count: inUse })}</span>
                <span aria-hidden>·</span>
              </>
            ) : null}
            {!enabled && inUse > 0 ? (
              <>
                <span>{t("modules.keptWhileOff", { count: inUse })}</span>
                <span aria-hidden>·</span>
              </>
            ) : null}
            <button
              type="button"
              className="inline-flex min-h-6 items-center gap-1 rounded-[6px] text-text-secondary outline-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
              aria-expanded={details}
              aria-controls={detailsId}
              onClick={() => setDetails(!details)}
            >
              {t("modules.details")}
              {details ? <ChevronUp aria-hidden className="size-3.5" /> : <ChevronDown aria-hidden className="size-3.5" />}
            </button>
            {broken || id === null ? null : (
              <>
                <span aria-hidden>·</span>
                <Link
                  to={changelogPath(projectId, id)}
                  className="inline-flex min-h-6 items-center rounded-[6px] text-text-secondary underline-offset-4 outline-none hover:text-foreground hover:underline focus-visible:ring-2 focus-visible:ring-ring"
                >
                  {t("serverModules.changelogOf", { owner: name })}
                </Link>
              </>
            )}
          </span>
        </div>
        <div className="ml-auto flex shrink-0 items-center gap-3 pt-0.5">
          {enabled ? (
            <span className="inline-flex items-center gap-1.5 text-ui text-text-secondary">
              <Check aria-hidden className="size-3.5" />
              {t("modules.enabled")}
            </span>
          ) : null}
          {canManage && id !== null && (enabled || !broken) && !questioned ? (
            <Button
              ref={rowButtonRef}
              variant="secondary"
              size="sm"
              disabled={busy !== undefined || held !== undefined}
              disabledReason={busy ?? held}
              aria-busy={running || planning}
              aria-label={t(enabled ? "modules.turnOffNamed" : "modules.turnOnNamed", { name })}
              onClick={press}
            >
              {enabled ? t("modules.turnOff") : t("modules.turnOn")}
            </Button>
          ) : null}
          {canManage && broken && !enabled ? (
            <Button variant="secondary" size="sm" disabled disabledReason={t("modules.cannotTurnOn")}>
              {t("modules.turnOn")}
            </Button>
          ) : null}
        </div>
      </div>
      {details ? (
        <dl id={detailsId} className="sm:ms-10 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-caption">
          <dt className="text-muted-foreground">{t("modules.id")}</dt>
          <dd className="font-mono">{id ?? module.file}</dd>
          <dt className="text-muted-foreground">{t("modules.version")}</dt>
          <dd className="font-mono">{module.version ?? "–"}</dd>
          <dt className="text-muted-foreground">{t("modules.types")}</dt>
          <dd>{module.documents.length === 0 ? "–" : module.documents.map((type) => typeName(type, language)).join(", ")}</dd>
          {(module.extensionPoints ?? []).length > 0 ? (
            <>
              <dt className="text-muted-foreground">{t("modules.extensionPoints")}</dt>
              <dd className="font-mono break-all">{(module.extensionPoints ?? []).join(", ")}</dd>
            </>
          ) : null}
          {contributions.length > 0 ? (
            <>
              <dt className="text-muted-foreground">{t("modules.integrations")}</dt>
              <dd className="font-mono break-all">{contributions.join(", ")}</dd>
            </>
          ) : null}
        </dl>
      ) : null}
      {planFailure === null ? null : (
        <div className="sm:ms-10">
          <ErrorMessage error={planFailure} onRetry={id === null ? undefined : () => askPlan(id, folder, plan === null)} />
        </div>
      )}
      {plan !== null && !enabled && id !== null ? (
        <TurnOnQuestion
          plan={plan}
          name={name}
          installed={installed}
          projectId={projectId}
          folder={folder}
          questionId={askingId}
          busy={busy ?? (planning ? t("modules.planning") : undefined)}
          onFolder={(next) => {
            setFolder(next);
            askPlan(id, next, false);
          }}
          onConfirm={() => {
            returnFocus.current = true;
            setPlan(null);
            onTurnOn(id, folder, finished);
          }}
          onCancel={() => {
            returnFocus.current = true;
            setPlan(null);
          }}
        />
      ) : null}
      {kept === undefined ? null : (
        <TurnedOnNotice turnedOn={kept} installed={installed} projectId={projectId} onDismiss={() => dismissTurnedOn(projectId, kept.result.module)} />
      )}
      {askingOff ? (
        <div
          ref={offQuestionRef}
          tabIndex={-1}
          className="sm:ms-10 flex flex-col gap-2 rounded-[8px] bg-foreground/[0.05] px-3 py-2.5 outline-none focus-visible:ring-2 focus-visible:ring-ring"
          role="group"
          aria-labelledby={askingId}
          onKeyDown={(event) => {
            if (event.key === "Escape") {
              event.preventDefault();
              stopAsking();
            }
          }}
        >
          <p id={askingId} className="max-w-prose text-ui text-pretty">
            {inUse > 0 ? t("modules.offKeeps", { count: inUse, name }) : t("modules.offNoDocuments", { name })}
            {addsToUsed.length > 0 ? ` ${t("modules.offAddsTo", { name, modules: list(addsToUsed) })}` : null}
            {extendedByUsed.length > 0 ? ` ${t("modules.offExtendedBy", { name, modules: list(extendedByUsed) })}` : null}
          </p>
          <div className="flex flex-wrap items-center gap-2">
            <Button
              variant="secondary"
              size="sm"
              disabled={busy !== undefined}
              disabledReason={busy}
              onClick={() => {
                stopAsking();
                if (id !== null) {
                  dismissTurnedOn(projectId, id);
                  onTurnOff(id);
                }
              }}
            >
              {t("modules.turnOffNamed", { name })}
            </Button>
            <Button variant="tertiary" size="sm" onClick={stopAsking}>
              {t("modules.keepOn")}
            </Button>
            {inUse > 0 ? (
              <Button variant="tertiary" size="sm" aria-expanded={listed} aria-controls={listId} onClick={() => setListed(!listed)}>
                {listed ? t("modules.hideDocuments") : t("modules.showDocuments")}
                {listed ? <ChevronUp aria-hidden className="size-3.5" /> : <ChevronDown aria-hidden className="size-3.5" />}
              </Button>
            ) : null}
          </div>
          {listed ? (
            <ul id={listId} className="flex flex-col gap-0.5">
              {(documents ?? []).map((document) => (
                <li key={document.id}>
                  <Link
                    to={`/projects/${projectId}/documents/${document.id}`}
                    className="inline-flex min-h-6 items-center rounded-[6px] text-ui text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
                  >
                    <DocumentName document={document} repeated={repeated} />
                  </Link>
                </li>
              ))}
            </ul>
          ) : null}
        </div>
      ) : null}
    </li>
  );
}

/**
 * The properties of {@link TurnOnQuestion}.
 */
interface TurnOnQuestionProps {
  /** What turning the module on would do. */
  readonly plan: ModulePlan;
  /** The human name of the module the person turns on. */
  readonly name: string;
  /** Every installed module, for the names of those that come along and of their document types. */
  readonly installed: readonly ModuleInfo[];
  /** The project id, for its folders. */
  readonly projectId: string;
  /** The folder picked for the documents; `null` for the top of the project. */
  readonly folder: string | null;
  /** The id of the question's text, which names the question. */
  readonly questionId: string;
  /** Why the buttons cannot be used now; `undefined` when they can. */
  readonly busy: string | undefined;
  /** Called with the folder the person picks. */
  readonly onFolder: (folder: string | null) => void;
  /** Called when the person agrees. */
  readonly onConfirm: () => void;
  /** Called when the person keeps the module off; also on Escape. */
  readonly onCancel: () => void;
}

/** The value of the folder picker's choice for the top of the project; folder ids are never this. */
const TOP = "top";

/**
 * The question before a module goes on: which modules go on with it and what for, which documents are created, with
 * their names, and where they go.
 *
 * @remarks
 * The person picks the folder for the created documents among those they may change, the top of the project first;
 * the plan is asked again for it, since a name taken there gets a number. The question takes the focus when it opens.
 * Nothing happens before the person presses the question's own button; "Keep it off" and Escape close it.
 *
 * @param props - the plan and the callbacks
 * @returns the question
 */
function TurnOnQuestion({
  plan,
  name,
  installed,
  projectId,
  folder,
  questionId,
  busy,
  onFolder,
  onConfirm,
  onCancel,
}: TurnOnQuestionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const language = i18n.language;
  const folders = useResource(folderKeys.tree(projectId), () => getFolders(projectId));
  const pickerId = useId();
  const ref = useRef<HTMLDivElement>(null);
  // The question takes the focus when it opens, so it is read out and Escape closes it; it keeps it while the plan is
  // asked again for another folder.
  useEffect(() => ref.current?.focus(), []);
  const along = plan.modules.filter((step) => step.neededBy !== undefined);
  const nameOf = (module: string): string => {
    const found = installed.find((candidate) => candidate.id === module);
    return found === undefined ? module : moduleName(found, language);
  };
  const typeOf = (module: string, type: string): string | undefined => {
    const found = installed.find((candidate) => candidate.id === module)?.documents.find((candidate) => candidate.name === type);
    return found === undefined ? undefined : typeName(found, language);
  };
  const all = folders.data?.folders ?? [];
  const choices = [
    { value: TOP, label: t("modules.topOfProject") },
    ...all.filter((candidate) => candidate.canChange).map((candidate) => ({ value: candidate.id, label: pathOf(candidate.id, all) })),
  ];

  return (
    <div
      ref={ref}
      tabIndex={-1}
      className="sm:ms-10 flex flex-col gap-3 rounded-[8px] bg-foreground/[0.05] px-3 py-2.5 outline-none focus-visible:ring-2 focus-visible:ring-ring"
      role="group"
      aria-labelledby={questionId}
      onKeyDown={(event) => {
        if (event.key === "Escape") {
          event.preventDefault();
          onCancel();
        }
      }}
    >
      <div id={questionId} className="flex max-w-prose flex-col gap-3 text-ui text-pretty">
        {along.length > 0 ? (
          <div className="flex flex-col gap-1">
            <p>{t("modules.onAlso", { name })}</p>
            <ul className="flex flex-col gap-1">
              {along.map((step) => (
                <li key={step.module}>
                  <span className="font-medium">{nameOf(step.module)}</span>
                  <span className="text-text-secondary">
                    {" "}–{" "}
                    {step.reason === undefined
                      ? t("modules.onNoReason", { needer: nameOf(step.neededBy ?? "") })
                      : t("modules.onReason", { needer: nameOf(step.neededBy ?? ""), reason: pickLocalized(step.reason, language) })}
                  </span>
                </li>
              ))}
            </ul>
          </div>
        ) : null}
        {plan.documents.length > 0 ? (
          <div className="flex flex-col gap-1">
            <p>{t("modules.onCreates", { count: plan.documents.length })}</p>
            <ul className="flex flex-col gap-1">
              {plan.documents.map((document) => {
                const type = typeOf(document.module, document.type);
                const title = documentTitle(document, installed, language);
                return (
                  <li key={`${document.module}/${document.type}`}>
                    <span className="font-medium">{title}</span>
                    {type === undefined || type === title ? null : <span className="text-text-secondary"> – {type}</span>}
                  </li>
                );
              })}
            </ul>
          </div>
        ) : null}
      </div>
      {plan.documents.length > 0 ? (
        <div className="flex flex-wrap items-center gap-2">
          <label htmlFor={pickerId} className="text-ui text-text-secondary">
            {t("modules.placeIn", { count: plan.documents.length })}
          </label>
          <Select
            id={pickerId}
            value={folder ?? TOP}
            options={choices}
            disabled={busy !== undefined}
            onValueChange={(value) => onFolder(value === TOP ? null : value)}
            className="min-w-56"
          />
        </div>
      ) : null}
      <div className="flex flex-wrap items-center gap-2">
        <Button variant="secondary" size="sm" disabled={busy !== undefined} disabledReason={busy} onClick={onConfirm}>
          {t("modules.turnOnNamed", { name })}
        </Button>
        <Button variant="tertiary" size="sm" onClick={onCancel}>
          {t("modules.keepOff")}
        </Button>
      </div>
    </div>
  );
}

/**
 * The path of a folder from the top of the project, its names joined by slashes.
 *
 * @param folderId - the folder id
 * @param folders - every folder of the project
 * @returns the path
 */
function pathOf(folderId: string, folders: readonly Folder[]): string {
  return folderChain(folderId, folders).map((part) => part.name).join(" / ");
}

/**
 * The properties of {@link TurnedOnNotice}.
 */
interface TurnedOnNoticeProps {
  /** What turning the module on did, and whether it was shown before. */
  readonly turnedOn: TurnedOn;
  /** Every installed module, for the names of those that went on. */
  readonly installed: readonly ModuleInfo[];
  /** The project id, for its folders and the links to the documents. */
  readonly projectId: string;
  /** Called when the person dismisses the notice. */
  readonly onDismiss: () => void;
}

/**
 * What turning a module on did: the modules that went on with it and a link to every document it created, with the
 * folder they lie in.
 *
 * @remarks
 * The notice is announced when it first appears and takes the focus, since the question that had it is gone; shown
 * again after the person comes back from the onboarding, it does not take the focus again. It stays until the person
 * dismisses it.
 *
 * @param props - what happened and the callback
 * @returns the notice
 */
function TurnedOnNotice({ turnedOn, installed, projectId, onDismiss }: TurnedOnNoticeProps): ReactElement {
  const result = turnedOn.result;
  const { t, i18n } = useTranslation();
  const language = i18n.language;
  const folders = useResource(folderKeys.tree(projectId), () => getFolders(projectId));
  const ref = useRef<HTMLDivElement>(null);
  const firstShow = useRef(!turnedOn.seen);
  useEffect(() => {
    if (firstShow.current) {
      ref.current?.focus();
    }
    markTurnedOnSeen(projectId, result.module);
  }, [projectId, result.module]);
  const nameOf = (module: string): string => {
    const found = installed.find((candidate) => candidate.id === module);
    return found === undefined ? module : moduleName(found, language);
  };
  const along = result.modules.filter((step) => step.module !== result.module).map((step) => nameOf(step.module));
  const name = nameOf(result.module);
  const folder = result.documents[0]?.folder ?? null;
  const list = (names: readonly string[]): string => new Intl.ListFormat(language, { type: "conjunction" }).format(names);

  return (
    <div
      ref={ref}
      tabIndex={-1}
      role="status"
      className="sm:ms-10 flex items-start gap-3 rounded-[8px] bg-foreground/[0.05] px-3 py-2.5 outline-none focus-visible:ring-2 focus-visible:ring-ring"
    >
      <Check aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />
      <div className="flex min-w-0 flex-1 flex-col gap-1 text-ui text-pretty">
        <p>{along.length > 0 ? t("modules.turnedOnWith", { name, modules: list(along) }) : t("modules.turnedOn", { name })}</p>
        {result.documents.length > 0 ? (
          <>
            <p className="text-text-secondary">
              {folder === null ? t("modules.createdTop") : t("modules.createdIn", { folder: pathOf(folder, folders.data?.folders ?? []) })}
            </p>
            <ul className="flex flex-wrap gap-x-4 gap-y-0.5">
              {result.documents.map((document) => (
                <li key={document.id}>
                  <Link
                    to={`/projects/${projectId}/documents/${document.id}`}
                    className="inline-flex min-h-6 items-center rounded-[6px] text-ui text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
                  >
                    {documentTitle(document, installed, language)}
                  </Link>
                </li>
              ))}
            </ul>
          </>
        ) : null}
      </div>
      <Button variant="tertiary" size="sm" aria-label={t("modules.dismiss")} onClick={onDismiss}>
        <X aria-hidden className="size-3.5" />
      </Button>
    </div>
  );
}
