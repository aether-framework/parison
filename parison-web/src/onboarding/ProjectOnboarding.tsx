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
 * The project onboarding: a full page before the project's frame that asks a person what they do in the project, the
 * language they work in when it matters, and what the modules of their work want to know, then shows how the project
 * is set up for them and lands them on their work.
 *
 * @packageDocumentation
 */

import { useProjectLanguages, type ModuleUiDefinition, type OnboardingKnown } from "@parison/module-sdk";
import {
  activityStep,
  deriveSetup,
  languageStep,
  moduleSteps,
  onboardingKnown,
  onboardingSteps,
  type OnboardingActivityStep,
  type OnboardingLanguageDecision,
  type OnboardingModuleFacts,
  type PlannedModuleStep,
} from "@parison/module-sdk/host";
import { Loading, PaneError } from "@parison/ui";
import { useMemo, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Navigate, useLocation, useNavigate, useParams, useSearchParams } from "react-router";

import { getModules, getProject, keys } from "@/api/parison";
import { getOnboardingPrefill, getProfile, markWelcomed, patchPreferences, updateProfile, type ProjectProfile } from "@/api/profile";
import { readsOnly, type ModuleInfo, type Project } from "@/api/types";
import { MotionProvider } from "@/components/illustration/motion";
import { useGrownFrom } from "@/components/welcome";
import { invalidate, setResource, useResource } from "@/data/resource";
import { useTurnedOn } from "@/lib/turnedOn";
import { useModuleDefinitions } from "@/modules/runtime/definitions";
import { moduleRuntime } from "@/modules/runtime/runtime";
import { finishOnboarding, pinsAfter, type FinishAnswer } from "@/onboarding/finish";
import { enterWithoutAsking } from "@/onboarding/gate";
import { TurnedOnSummary } from "@/onboarding/TurnedOnSummary";
import {
  combinedActivities,
  CREATED_PARAM,
  createdEntryOf,
  enabledInfos,
  moduleFacts,
  onboardingNeed,
  setupModulesOf,
  type CreatedEntry,
  type OnboardingNeed,
} from "@/onboarding/plan";
import { ActivitiesStep, LanguageStep, ModulePageStep, ModuleQuestionsStep, PreviewStep, type Answers } from "@/onboarding/steps";
import { profileKey } from "@/routes/project/places/HowIWork";

/** A project without modules, while the project loads. */
const NO_MODULES: { readonly modules: readonly string[] } = Object.freeze({ modules: Object.freeze([]) });

/**
 * What a page that leads into the onboarding may hand it in the router's state.
 */
export interface OnboardingEntryState {
  /** Where to land afterwards instead of the project's start, such as a document the person opened. */
  readonly from?: string;
}

/**
 * The address of a project's onboarding.
 *
 * @remarks
 * Right after the person created the project, the address says so, with how many steps creating it took: every
 * activity is then preselected, since the creator probably does all of it for now, and the step count goes on. Being
 * in the address rather than in the router's state, both survive a reload and a link opened anew.
 *
 * @param projectId - the project
 * @param created - how many steps creating the project took, when the person just created it
 * @returns the path
 */
export function onboardingPath(projectId: string, created?: CreatedEntry): string {
  const path = `/projects/${projectId}/welcome`;
  return created === undefined ? path : `${path}?${CREATED_PARAM}=${created.stepsBefore}`;
}

/**
 * The project onboarding at `/projects/:projectId/welcome`, shown instead of the project's frame.
 *
 * @remarks
 * It opens on its own when a person enters a project they were not asked about (see {@link useOnboardingGate}), and
 * again from "How I work here" or the start page with `?again`. A person with nothing to be asked is sent on to the
 * project.
 *
 * @returns the page
 */
export function ProjectOnboardingScreen(): ReactElement {
  const { projectId = "" } = useParams();
  return (
    <MotionProvider>
      <OnboardingOf key={projectId} projectId={projectId} />
    </MotionProvider>
  );
}

/**
 * Loads what the onboarding of one project needs, then runs it.
 *
 * @param props - the project
 * @returns the page, or a wait while it loads
 */
function OnboardingOf({ projectId }: { readonly projectId: string }): ReactElement {
  const [search] = useSearchParams();
  // Where the person was going when the onboarding stepped in: once their answers are stored, the profile no longer
  // needs an onboarding, and this page gives way to that place, not to the project's start.
  const landing = ((useLocation().state ?? {}) as OnboardingEntryState).from ?? `/projects/${projectId}`;
  const project = useResource(keys.project(projectId), () => getProject(projectId));
  const installed = useResource(keys.modules, getModules);
  const profile = useResource(profileKey(projectId), () => getProfile(projectId));
  const prefill = useResource(`${profileKey(projectId)}#prefill`, () => getOnboardingPrefill(projectId));
  const languages = useProjectLanguages(projectId);
  const { definitions, settled } = useModuleDefinitions(project.data ?? NO_MODULES, project.data === undefined ? undefined : installed.data);

  const projectData = project.data;
  const installedData = installed.data;
  const profileData = profile.data;
  const failed = project.status === "error" ? project.error : installed.status === "error" ? installed.error : profile.status === "error" ? profile.error : null;
  if (failed !== null && (projectData === undefined || installedData === undefined || profileData === undefined)) {
    return (
      <div className="flex min-h-svh">
        <PaneError error={failed} onRetry={() => invalidate(keys.project(projectId))} />
      </div>
    );
  }
  if (projectData === undefined || installedData === undefined || profileData === undefined || prefill.status === "loading" || languages.status === "loading" || !settled) {
    return (
      <div className="flex min-h-svh">
        <Loading pane />
      </div>
    );
  }
  const modules = enabledInfos(projectData.modules, installedData);
  const focus = shellLanguage(profileData);
  const again = search.has("again");
  const severalLanguages = languages.languages.languages.length > 1;
  const need: OnboardingNeed = again
    ? readsOnly(projectData.role)
      ? severalLanguages
        ? "viewer"
        : "none"
      : "full"
    : onboardingNeed({ role: projectData.role, profile: profileData, modules, languages: languages.languages.languages, focus });
  if (need === "none") {
    return <Navigate to={landing} replace />;
  }
  return (
    <Flow
      project={projectData}
      installed={installedData}
      modules={modules}
      profile={profileData}
      definitions={definitions}
      need={need}
      again={again}
      created={createdEntryOf(search)}
      projectLanguages={languages.languages}
      prefill={prefill.data ?? null}
    />
  );
}

/**
 * Reads the person's language focus from the profile, which the server keeps.
 *
 * @param profile - the profile
 * @returns the tag, or `null`
 */
function shellLanguage(profile: ProjectProfile): string | null {
  const value = profile.preferences["shell"]?.["language"];
  return typeof value === "string" && value.length > 0 ? value : null;
}

/**
 * The properties of {@link Flow}.
 */
interface FlowProps {
  /** The project. */
  readonly project: Project;
  /** Every module the server lists, for the looks of the modules. */
  readonly installed: readonly ModuleInfo[];
  /** The active modules of the project in its order. */
  readonly modules: readonly ModuleInfo[];
  /** The person's profile. */
  readonly profile: ProjectProfile;
  /** The modules' browser definitions. */
  readonly definitions: ReadonlyMap<string, ModuleUiDefinition | null>;
  /** What is asked. */
  readonly need: Exclude<OnboardingNeed, "none">;
  /** Whether the person came back to go through it again. */
  readonly again: boolean;
  /** What the address says when the person just created the project, or `null`. */
  readonly created: CreatedEntry | null;
  /** The project's languages. */
  readonly projectLanguages: { readonly source: string | null; readonly languages: readonly string[] };
  /** What the project worked in last proposes, or `null`. */
  readonly prefill: Awaited<ReturnType<typeof getOnboardingPrefill>> | null;
}

/**
 * Runs the flow: the steps the onboarding rules compose, one at a time, and the finish.
 *
 * @param props - the project, the person and what the modules declare
 * @returns the current step
 */
function Flow({ project, installed, modules, profile, definitions, need, again, created, projectLanguages, prefill }: FlowProps): ReactElement {
  // A turn-on on the Modules page may have brought the person here; its result is told on every step.
  const turnedOn = useTurnedOn(project.id);
  const { t, i18n } = useTranslation();
  const navigate = useNavigate();
  const location = useLocation();
  const entry = (location.state ?? {}) as OnboardingEntryState;
  const landing = entry.from ?? `/projects/${project.id}`;
  const facts: readonly OnboardingModuleFacts[] = useMemo(() => moduleFacts(modules, definitions), [modules, definitions]);
  const role = project.role;
  const onlyNew = need === "new";
  const focus = shellLanguage(profile);
  const suggestion = profile.suggestion;

  const activities: OnboardingActivityStep = useMemo(
    () =>
      activityStep({
        modules: facts,
        role,
        // Right after creating the project, its creator probably does all of it for now.
        chosen: created !== null ? facts.flatMap((module) => module.activities.map((activity) => `${module.id}:${activity.id}`)) : profile.activities,
        asked: profile.onboarding.asked,
        onlyNew,
        suggested: suggestion?.activities ?? null,
        previous: prefill?.activities ?? null,
      }),
    // Whether the project was just created is read once, when the flow starts.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [facts, role, profile, onlyNew, suggestion, prefill],
  );
  const offered = useMemo(() => activities.modules.flatMap((group) => group.activities.map((activity) => `${group.module}:${activity.id}`)), [activities]);

  const [chosen, setChosen] = useState<readonly string[]>(activities.preselected);
  const [index, setIndex] = useState(0);
  const [picked, setPicked] = useState<string | null>(null);
  const [languageOpened, setLanguageOpened] = useState(false);
  const [answers, setAnswers] = useState<Answers>(() => new Map());
  const [later, setLater] = useState<readonly string[]>([]);
  const [visited, setVisited] = useState<readonly string[]>([]);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);

  const allChosen = useMemo(() => (onlyNew ? combinedActivities(profile.activities, offered, chosen) : chosen), [onlyNew, profile.activities, offered, chosen]);
  const language: OnboardingLanguageDecision = useMemo(
    () =>
      languageStep({
        modules: facts,
        chosen: allChosen,
        role,
        projectLanguages,
        current: again ? null : focus,
        // A person who asks to change a suggested language picks it themselves, the suggestion proposed.
        suggested: languageOpened ? null : (suggestion?.language ?? null),
        // Going through it again, the language the person has is proposed.
        previous: languageOpened ? (suggestion?.language ?? null) : again && focus !== null ? focus : (prefill?.language ?? null),
        interfaceLanguage: i18n.language,
      }),
    [facts, allChosen, role, projectLanguages, again, focus, suggestion, prefill, i18n.language, languageOpened],
  );
  const plan = useMemo(
    () => moduleSteps({ modules: facts, chosen: allChosen, role, askedModules: profile.onboarding.askedModules, onlyNew, newlyChosen: chosen }),
    [facts, allChosen, role, profile.onboarding.askedModules, onlyNew, chosen],
  );
  const steps = useMemo(() => {
    const composed = onboardingSteps(activities, language, plan);
    // A viewer is asked only a reading language; the preview of a setup has nothing to show them.
    return readsOnly(role) ? composed.filter((step) => step.kind !== "preview") : composed;
  }, [activities, language, plan, role]);
  const current = steps[Math.min(index, steps.length - 1)];
  const finalLanguage = language.kind === "ask" ? (picked ?? language.proposed) : language.kind === "answered" ? language.language : null;
  const known: OnboardingKnown | null = role === "VIEWER" || role === "COMMENTER" ? null : onboardingKnown(allChosen, finalLanguage ?? focus, projectLanguages, role);
  const stepsBefore = created?.stepsBefore ?? 0;

  const moduleStepOf = (module: string | null): PlannedModuleStep | undefined => plan.steps.find((step) => step.module === module);

  const pendingPreferences = useMemo(() => {
    const merged: Record<string, Record<string, unknown>> = {};
    for (const [namespace, values] of Object.entries(profile.preferences)) {
      merged[namespace] = { ...values };
    }
    for (const answer of answers.values()) {
      const namespace = (merged[answer.ref.namespace] ??= {});
      namespace[answer.ref.key] = answer.value;
    }
    if (finalLanguage !== null) {
      merged["shell"] = { ...merged["shell"], language: finalLanguage };
    }
    return merged;
  }, [profile.preferences, answers, finalLanguage]);
  const setup = useMemo(
    () => deriveSetup({ activities: onlyNew || chosen.length > 0 || profile.activities !== null ? allChosen : null, preferences: pendingPreferences }, setupModulesOf(modules, facts)),
    [onlyNew, chosen, profile.activities, allChosen, pendingPreferences, modules, facts],
  );

  /**
   * Stores everything and lands the person.
   *
   * @param leaveActivities - whether the person left the activities for later, which keeps them unchosen
   * @param laterNow - what is left for later, with what this action leaves
   */
  const finish = (leaveActivities: boolean, laterNow: readonly string[]): void => {
    setBusy(true);
    setFailure(null);
    const shownAnswers: FinishAnswer[] = [];
    if (!leaveActivities) {
      for (const step of plan.steps) {
        if (!visited.includes(step.module) || laterNow.includes(step.module)) {
          continue;
        }
        for (const { key } of step.questions) {
          const answer = answers.get(key);
          if (answer !== undefined) {
            shownAnswers.push(answer);
          }
        }
      }
    }
    // An asked language is stored as picked; one answered without asking fills a focus the person does not have, and
    // replaces the one they have when they go through the questions again, since their answers settle it anew.
    const languageToStore = leaveActivities || laterNow.includes("language") ? null : language.kind === "ask" || focus === null || again ? finalLanguage : null;
    finishOnboarding(
      {
        projectId: project.id,
        profile,
        // A viewer was asked only a language; they keep "nothing said", so a later role asks them what they do.
        activities: readsOnly(role) ? null : leaveActivities ? (onlyNew ? profile.activities : null) : allChosen,
        offered,
        // Only modules whose step the final choice still shows were asked; one left behind by going back is not.
        askedModules: leaveActivities ? [] : visited.filter((module) => plan.steps.some((step) => step.module === module)),
        language: languageToStore,
        answers: shownAnswers,
        setups: leaveActivities ? [] : plan.setups,
        known: leaveActivities ? null : known,
        // What was left on a step the final choice no longer shows is not asked about again.
        later: laterNow.filter((left) => left === "activities" || (left === "language" ? language.kind === "ask" : plan.steps.some((step) => step.module === left))),
        // The documents the person's answers pin land at hand above the explorer's tree.
        pins: leaveActivities ? [] : setup.pins,
      },
      { patchPreferences, updateProfile },
    )
      .then(({ profile: updated }) => {
        setResource(profileKey(project.id), updated);
        moduleRuntime().bridge.rereadPreferences();
        void markWelcomed().catch(() => undefined);
        void navigate(landing, { replace: true });
      })
      .catch((reason: unknown) => {
        // The person is let in from now on: onboarding never stands between them and the project.
        enterWithoutAsking(project.id);
        if (leaveActivities) {
          void navigate(landing, { replace: true });
          return;
        }
        setFailure(reason);
        setBusy(false);
      });
  };

  const next = (): void => {
    if (current !== undefined && current.module !== null && !visited.includes(current.module)) {
      setVisited((list) => [...list, current.module as string]);
    }
    if (index + 1 >= steps.length) {
      finish(false, later);
      return;
    }
    setIndex(index + 1);
  };
  const laterHere = (): void => {
    if (current === undefined) {
      return;
    }
    if (current.kind === "activities") {
      finish(true, ["activities"]);
      return;
    }
    const left = current.kind === "language" ? "language" : (current.module ?? "");
    const nextLater = later.includes(left) ? later : [...later, left];
    setLater(nextLater);
    if (current.module !== null && !visited.includes(current.module)) {
      setVisited((list) => [...list, current.module as string]);
    }
    if (index + 1 >= steps.length) {
      finish(false, nextLater);
      return;
    }
    setIndex(index + 1);
  };
  const back = index > 0 ? () => setIndex(index - 1) : undefined;
  const goTo = (kind: string, module: string | null): void => {
    const target = steps.findIndex((step) => step.kind === kind && step.module === module);
    if (target >= 0) {
      setIndex(target);
    }
  };

  const count = stepsBefore + steps.length;
  // An answer can add steps, such as Change on the language row of the preview, which brings the language step back;
  // the count the person saw before lets the new steps settle in rather than the row jumping.
  const grownFrom = useGrownFrom(count);
  const frame = {
    context: project.name,
    step: { index: stepsBefore + Math.min(index, steps.length - 1) + 1, count, grownFrom },
    stepKey: `${current?.kind ?? ""}:${current?.module ?? ""}`,
    onBack: back,
    failure,
    notice: turnedOn.length === 0 ? null : <TurnedOnSummary turnedOn={turnedOn} installed={installed} />,
  };
  const busyPrimary = (label: string): { label: string; busy: boolean } => ({ label, busy });

  if (current === undefined) {
    return <Navigate to={landing} replace />;
  }
  switch (current.kind) {
    case "activities":
      return (
        <ActivitiesStep
          frame={frame}
          project={project}
          installed={installed}
          modules={modules}
          step={activities}
          onlyNew={onlyNew}
          chosen={chosen}
          onChange={setChosen}
          suggestion={suggestion}
          prefillFrom={prefill?.from?.name ?? null}
          created={created !== null}
          primary={busyPrimary(activities.preselectedFrom !== null && sameSet(chosen, activities.preselected) && created === null ? t("onboarding.confirm") : t("welcome.continue"))}
          onSubmit={next}
          onLater={laterHere}
        />
      );
    case "language":
      return (
        <LanguageStep
          frame={frame}
          project={project}
          decision={language}
          source={projectLanguages.source}
          picked={picked}
          onPick={setPicked}
          viewer={readsOnly(role)}
          primary={busyPrimary(index + 1 >= steps.length ? t("onboarding.start") : t("welcome.continue"))}
          onSubmit={next}
          onLater={laterHere}
        />
      );
    case "module": {
      const step = moduleStepOf(current.module);
      const info = modules.find((module) => module.id === current.module);
      if (step === undefined || info === undefined || known === null) {
        return <Navigate to={landing} replace />;
      }
      return (
        <ModuleQuestionsStep
          frame={frame}
          project={project}
          installed={installed}
          info={info}
          definition={definitions.get(info.id ?? "") ?? null}
          step={step}
          known={known}
          answers={answers}
          onAnswer={(key, answer) => setAnswers((map) => new Map(map).set(key, answer))}
          primary={busyPrimary(t("welcome.continue"))}
          onSubmit={next}
          onLater={laterHere}
        />
      );
    }
    case "page": {
      const step = moduleStepOf(current.module);
      const info = modules.find((module) => module.id === current.module);
      if (step?.page === null || step === undefined || info === undefined) {
        return <Navigate to={landing} replace />;
      }
      return (
        <ModulePageStep
          frame={frame}
          project={project}
          info={info}
          definition={definitions.get(info.id ?? "") ?? null}
          page={step.page}
          activities={allChosen.filter((id) => id.startsWith(`${info.id ?? ""}:`)).map((id) => id.slice((info.id ?? "").length + 1))}
          onDone={next}
          onLater={laterHere}
        />
      );
    }
    case "preview":
      return (
        <PreviewStep
          frame={frame}
          project={project}
          installed={installed}
          setup={setup}
          pins={pinsAfter(profile, setup.pins)}
          language={finalLanguage ?? focus}
          later={later}
          steps={steps}
          onChange={goTo}
          onChangeLanguage={
            language.kind === "answered" && language.by === "suggestion"
              ? () => {
                  // The language step joins the steps right after the activities and opens on the suggestion.
                  setLanguageOpened(true);
                  setIndex(steps[0]?.kind === "activities" ? 1 : 0);
                }
              : undefined
          }
          primary={busyPrimary(t("onboarding.start"))}
          onSubmit={next}
        />
      );
    default:
      return <Navigate to={landing} replace />;
  }
}

/**
 * Tells whether two lists hold the same texts.
 *
 * @param left - one list
 * @param right - the other
 * @returns whether they hold the same, in any order
 */
function sameSet(left: readonly string[], right: readonly string[]): boolean {
  return left.length === right.length && left.every((item) => right.includes(item));
}
