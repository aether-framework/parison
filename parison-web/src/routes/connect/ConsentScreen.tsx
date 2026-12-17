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
 * The page that asks the person before an AI client signs in as an agent, at `/connect?state=…`.
 *
 * @packageDocumentation
 */

import { isLegalAgreementRequired } from "@parison/module-sdk/host";
import { Button, ErrorMessage, Input, Loading, PrismPane } from "@parison/ui";
import { ArrowRight, Info } from "lucide-react";
import { useEffect, useId, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Link, Navigate, useLocation } from "react-router";

import { answerConsent, getConsent, handBack, type AgentMode, type ConnectionGrant, type ConsentForm, type ConsentRequest } from "@/api/agents";
import { ApiError } from "@/api/client";
import { getModules, getProjects, keys } from "@/api/parison";
import { readProviderReturn } from "@/api/providers";
import { GlassBackground } from "@/components/background/GlassBackground";
import { BrandMark } from "@/components/BrandMark";
import { CopyField } from "@/components/CopyField";
import { LanguageMenu } from "@/components/LanguageMenu";
import { useResource } from "@/data/resource";
import { AgentDataNote } from "@/legal/AgentDataNote";
import { ConsentStep, type AskInStep } from "@/legal/ConsentStep";
import { resetLegalGate, useLetThroughCount } from "@/legal/gate";
import { useDocumentTitle } from "@/lib/title";
import { GrantEditor } from "@/routes/account/agents/GrantEditor";
import { emptyProjects, reachesAnything } from "@/routes/account/agents/grant";
import { Field, ModeChoice, TickRow } from "@/routes/account/agents/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { forgetConsentDraft, keepConsentDraft, readConsentDraft, sessionDrafts, type ConsentChoices } from "@/routes/connect/consentDraft";
import { useSession } from "@/session/session";

/** The name under which the page carries Allow on after a confirmation through a provider. */
const RESUME_ALLOW = "consent";

/**
 * Leaves the page for an address as a whole-page navigation.
 *
 * @param address - the address back to the client
 */
export function navigateTo(address: string): void {
  window.location.assign(address);
}

/**
 * Tells whether an address the authorization endpoint handed back goes to the sign-in's own redirect address, with
 * its answer in the query.
 *
 * @param address - the address handed back
 * @param redirectUri - the redirect address of the sign-in
 * @returns whether the page may send the person there
 */
export function returnsTo(address: string, redirectUri: string): boolean {
  if (!address.startsWith(redirectUri)) {
    return false;
  }
  const next = address.charAt(redirectUri.length);
  return next === "?" || (next === "&" && redirectUri.includes("?"));
}

/**
 * Tells whether a call was refused only because the person has not agreed to the server's documents yet.
 *
 * @param error - what the call threw
 * @returns whether the agreement step takes care of it
 */
function agreementMissing(error: unknown): boolean {
  return error instanceof ApiError && isLegalAgreementRequired(error.status, error.type);
}

/**
 * Says why a sign-in cannot be answered: ended or answered, agents off, or a failure. A missing agreement to the
 * server's documents is none of them; the page asks for it.
 *
 * @param error - what loading it threw
 * @returns the catalog key of the sentence, or `null` for a failure shown as it is
 */
export function consentProblem(error: unknown): "agents.consent.ended" | "agents.consent.off" | null {
  if (error instanceof ApiError && (error.status === 404 || error.status === 409)) {
    return "agents.consent.ended";
  }
  if (error instanceof ApiError && error.status === 403 && !agreementMissing(error)) {
    return "agents.consent.off";
  }
  return null;
}

/**
 * The frame of the page: the glass backdrop, the language menu, and one pane wide enough for the grant.
 *
 * @param props - the title and the content
 * @returns the frame
 */
function ConsentFrame({ title, children }: { title: string; children: ReactNode }): ReactElement {
  const { t } = useTranslation();
  useDocumentTitle([title]);
  return (
    <div className="relative isolate min-h-svh overflow-hidden bg-background text-foreground">
      <GlassBackground />
      <div aria-hidden className="pointer-events-none absolute inset-0 bg-background/30" />
      <PrismPane className="absolute top-4 right-4 z-10 rounded-[14px] sm:top-8 sm:right-8">
        <LanguageMenu />
      </PrismPane>
      <main className="relative flex min-h-svh flex-col items-center px-4 py-20 sm:px-10">
        <div className="w-full max-w-[40rem]">
          <PrismPane as="section" stacked aria-labelledby="consent-title" className="flex flex-col p-7 sm:p-8">
            <div className="mb-6 flex items-center gap-3">
              <BrandMark className="text-rail-muted" />
              <span className="text-[0.8125rem] leading-5 text-muted-foreground">{t("common.tagline")}</span>
            </div>
            <h1 id="consent-title" className="mb-4 text-2xl leading-8 font-semibold tracking-[-0.015em] text-balance">{title}</h1>
            {children}
          </PrismPane>
        </div>
      </main>
    </div>
  );
}

/**
 * The properties of {@link ConsentScreen}.
 */
export interface ConsentScreenProps {
  /**
   * Hands a form to the authorization endpoint and returns the address back to the client.
   *
   * @defaultValue {@link handBack}
   */
  readonly handBack?: (form: ConsentForm) => Promise<string>;
  /**
   * Leaves the page for the address back to the client.
   *
   * @defaultValue {@link navigateTo}, a whole-page navigation
   */
  readonly navigate?: (address: string) => void;
}

/**
 * Asks the signed-in person whether an AI client may work in Parison as their agent, and with what.
 *
 * @remarks
 * The page answers the person's question "who is asking, where does my answer go, and what may it do?": the name the
 * client claims (marked as its own claim), the host the sign-in goes back to, in plain sight, with a plain note when
 * that is a program on the person's own computer, and who the person is signed in as. Then the agent's name
 * (prefilled with the client's claim), whether it appears as its own participant, how its changes land and where it
 * may work. Allowing asks the person to confirm who they are when their last confirmation is not fresh, then hands
 * the sign-in back to the client; refusing does so with a refusal. A visitor without a session signs in first and
 * comes back here.
 *
 * Handing back asks the authorization endpoint for the address back to the client and navigates there; a posted
 * form could not follow the endpoint's redirect to another origin under the page's `form-action` policy. When that
 * address is a program on the person's own computer, the page stays and shows it in full, with a button to copy it
 * and one to go there: a program in a container or on another machine is out of the browser's reach, and takes the
 * address pasted instead.
 *
 * The choices are kept in the browser session for this sign-in while the person makes them, so a confirmation through
 * an external sign-in provider, which leaves the page, finds them again on return and carries Allow on with exactly
 * them; a reload keeps them too. Answering drops them.
 *
 * When the server wants an agreement to its documents first, the step that asks for it covers the page. Once the
 * person agreed, the sign-in is loaded, or the question is there again with everything they chose.
 *
 * @param props - how forms are handed to the authorization endpoint and how the page is left
 * @returns the page
 */
export function ConsentScreen({ handBack: hand = handBack, navigate = navigateTo }: ConsentScreenProps): ReactElement {
  const session = useSession();
  const location = useLocation();
  const state = new URLSearchParams(location.search).get("state") ?? "";
  const [request, setRequest] = useState<ConsentRequest | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const letThrough = useLetThroughCount();
  const signedIn = session.state.kind === "user";
  const loaded = request !== null && request.state === state;

  useEffect(() => {
    // A question already on the page stays with what the person chose, also when they had to agree in between.
    if (!signedIn || loaded) {
      return;
    }
    const controller = new AbortController();
    getConsent(state, controller.signal).then((answer) => {
      setRequest(answer);
      setFailure(null);
    }, (error: unknown) => {
      if (!controller.signal.aborted) {
        setFailure(error);
      }
    });
    return () => controller.abort();
  }, [signedIn, state, loaded, letThrough]);

  if (session.state.kind === "loading") {
    return <Loading pane />;
  }
  if (session.state.kind === "setup") {
    return <Navigate to="/setup" replace />;
  }
  if (session.state.kind !== "user") {
    return <Navigate to={`/login?next=${encodeURIComponent(location.pathname + location.search)}`} replace />;
  }
  const signOut = async (ask: AskInStep): Promise<void> => {
    // Signed out, the page leads to the sign-in and back here, so someone else can still answer.
    if (await session.logOut(ask)) {
      resetLegalGate();
    }
  };
  return (
    <>
      <ConsentContent person={session.state.user.displayName} request={loaded ? request : null} failure={failure} handBack={hand} navigate={navigate} />
      <ConsentStep onSignOut={signOut} />
    </>
  );
}

/**
 * What the page shows to a signed-in person: the question, or why there is none.
 *
 * @param props - the person's name, the sign-in once it is loaded, why it could not be, and how forms are handed on and the
 *   page is left
 * @returns the content
 */
function ConsentContent({ person, request, failure, handBack: hand, navigate }: {
  person: string;
  request: ConsentRequest | null;
  failure: unknown;
  handBack: (form: ConsentForm) => Promise<string>;
  navigate: (address: string) => void;
}): ReactElement {
  const { t } = useTranslation();
  // While an agreement is missing the step lies above, and the question follows once it is given.
  if (failure !== null && !agreementMissing(failure)) {
    const problem = consentProblem(failure);
    return (
      <ConsentFrame title={t("agents.place")}>
        {problem === null ? <ErrorMessage error={failure} /> : (
          <p className="flex items-start gap-2 text-ui text-pretty">
            <Info aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />
            {t(problem)}
          </p>
        )}
        <Link to="/" className="mt-5 inline-flex items-center gap-1.5 self-start rounded-[6px] text-ui font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
          {t("agents.consent.toProjects")}
          <ArrowRight aria-hidden className="size-4" />
        </Link>
      </ConsentFrame>
    );
  }
  if (request === null) {
    return <Loading pane />;
  }
  return <ConsentQuestion request={request} person={person} handBack={hand} navigate={navigate} />;
}

/**
 * The question itself, once the sign-in is loaded.
 *
 * @param props - the sign-in, the person's name, how forms are handed on and how the page is left
 * @returns the page
 */
function ConsentQuestion({ request, person, handBack: hand, navigate }: {
  request: ConsentRequest;
  person: string;
  handBack: (form: ConsentForm) => Promise<string>;
  navigate: (address: string) => void;
}): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const projects = useResource(keys.projects, getProjects);
  const modules = useResource(keys.modules, getModules);
  const location = useLocation();
  // What the person chose before leaving for a provider (or before a reload), read once when the page opens.
  const [kept] = useState(() => readConsentDraft(sessionDrafts(), request.state));
  const returned = readProviderReturn(location.search);
  const [name, setName] = useState(kept?.name ?? request.client.name.slice(0, 128));
  const [ownParticipant, setOwnParticipant] = useState(kept?.ownParticipant ?? false);
  const [mode, setMode] = useState<AgentMode>(kept?.mode ?? "ACCEPT_ALL");
  const [grant, setGrant] = useState<ConnectionGrant>(kept?.grant ?? { projects: [] });
  const [running, setRunning] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [handedBack, setHandedBack] = useState<string | null>(null);
  const trimmed = name.trim();
  const nameOk = trimmed.length >= 1 && trimmed.length <= 128;
  const grantOk = reachesAnything(grant) && emptyProjects(grant).length === 0;
  useEffect(() => {
    if (!leaving) {
      keepConsentDraft(sessionDrafts(), request.state, { name, ownParticipant, mode, grant } satisfies ConsentChoices);
    }
  }, [request.state, name, ownParticipant, mode, grant, leaving]);
  const leave = (form: ConsentForm): void => {
    setLeaving(true);
    hand(form).then((address) => {
      if (!returnsTo(address, request.client.redirectUri)) {
        throw new Error(`The sign-in was handed back to an address it did not ask for: ${request.client.redirectHost}`);
      }
      if (request.client.loopback) {
        setHandedBack(address);
      } else {
        navigate(address);
      }
    }).catch((error: unknown) => {
      setFailure(error);
      setLeaving(false);
      setRunning(false);
    });
  };
  const send = (): void => {
    if (!nameOk || !grantOk) {
      return;
    }
    setRunning(true);
    setFailure(null);
    guard(() => answerConsent({ state: request.state, name: trimmed, ownParticipant, mode, grant }), RESUME_ALLOW).then((form) => {
      forgetConsentDraft(sessionDrafts(), request.state);
      leave(form);
    }, (error: unknown) => {
      // A missing agreement is asked for by the step above the page; the choices stay for the next press.
      setFailure(agreementMissing(error) ? null : shownFailure(error));
      setRunning(false);
    });
  };
  const { guard, dialog } = useConfirmIdentity({ onResume: (action) => {
    if (action === RESUME_ALLOW) {
      send();
    }
  } });
  const allow = (event: FormEvent): void => {
    event.preventDefault();
    send();
  };
  const deny = (): void => {
    forgetConsentDraft(sessionDrafts(), request.state);
    leave(request.deny);
  };
  const host = request.client.redirectHost;
  return (
    <ConsentFrame title={t("agents.consent.title", { client: request.client.name })}>
      <div className="flex flex-col gap-5">
        <p className="text-ui text-pretty text-text-secondary">{t("agents.consent.claim", { client: request.client.name })}</p>
        <div className="flex flex-col gap-1.5 rounded-[10px] bg-foreground/[0.04] p-3.5">
          <p className="text-caption text-text-secondary">{t("agents.consent.returnsTo")}</p>
          <p className="figures text-lg leading-7 font-semibold break-all">{host}</p>
          {request.client.loopback ? (
            <p className="text-ui text-pretty text-text-secondary">{t("agents.consent.loopback")}</p>
          ) : null}
        </div>
        <p className="text-ui text-pretty">{t("agents.consent.signedInAs", { name: person })}</p>
        {kept !== null && (returned.confirmed ?? returned.provider) !== null ? (
          <p role="status" className="flex items-start gap-2 text-ui text-pretty text-text-secondary">
            <Info aria-hidden className="mt-0.5 size-4 shrink-0" />
            {t("agents.consent.restored")}
          </p>
        ) : null}
        {handedBack !== null ? <HandedBack address={handedBack} host={host} navigate={navigate} /> : (
        <form className="flex flex-col gap-6" onSubmit={allow} noValidate>
          <Field id={`${id}-name`} label={t("agents.detail.name")} hint={nameOk ? t("agents.detail.nameHint") : t("agents.detail.nameMissing")}>
            <Input id={`${id}-name`} className="h-9 text-ui" value={name} maxLength={128} autoComplete="off" aria-invalid={!nameOk}
              aria-describedby={`${id}-name-hint`} onChange={(event) => setName(event.target.value)} />
          </Field>
          <TickRow id={`${id}-own`} label={t("agents.detail.ownParticipant")}
            hint={t("agents.detail.ownHint", { name: trimmed === "" ? request.client.name : trimmed, person })}
            checked={ownParticipant} onChange={setOwnParticipant} />
          <section aria-labelledby={`${id}-mode`} className="flex flex-col gap-2">
            <h2 id={`${id}-mode`} className="text-heading">{t("agents.mode.title")}</h2>
            <ModeChoice value={mode} onChange={setMode} />
          </section>
          <section aria-labelledby={`${id}-grant`} className="flex flex-col gap-2">
            <h2 id={`${id}-grant`} className="text-heading">{t("agents.grant.title")}</h2>
            {projects.status === "error" ? <ErrorMessage error={projects.error} /> : null}
            {projects.data === undefined ? <Loading /> : (
              <GrantEditor grant={grant} onChange={setGrant} projects={projects.data} modules={modules.data ?? []} mode={mode} />
            )}
          </section>
          <AgentDataNote />
          {failure === null ? null : <ErrorMessage error={failure} />}
          {leaving ? <p role="status" className="text-ui text-text-secondary">{t("agents.consent.sending", { host })}</p> : null}
          <div className="flex flex-col gap-2 border-t border-border/70 pt-4">
            {grantOk ? null : <p id={`${id}-why`} className="text-caption text-text-secondary">{t("agents.grant.nothingChosen")}</p>}
            <div className="flex flex-wrap justify-end gap-3">
              <Button type="button" variant="secondary" disabled={running || leaving} onClick={deny}>{t("agents.consent.deny")}</Button>
              <Button type="submit" aria-busy={running} disabled={running || leaving || !nameOk || !grantOk}
                {...(grantOk ? {} : { "aria-describedby": `${id}-why` })}>
                {t("agents.consent.allow")}
              </Button>
            </div>
          </div>
        </form>
        )}
      </div>
      {dialog}
    </ConsentFrame>
  );
}

/**
 * The address back to a program on the person's own computer, once the sign-in is answered: in full, to copy, and to
 * go to.
 *
 * @remarks
 * The page does not leave on its own here. A program in a container or on another machine listens where the browser
 * cannot reach it, and a navigation would only end on the browser's error page; the person copies the address and
 * pastes it where the program asks for it instead. The address holds a one-time code and is shown only on this page,
 * to the person who answered.
 *
 * @param props - the address, its host and how the page is left
 * @returns the panel
 */
function HandedBack({ address, host, navigate }: { address: string; host: string; navigate: (address: string) => void }): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="flex flex-col gap-4">
      <CopyField label={t("agents.consent.returnAddress")} text={address} copyLabel={t("agents.consent.copyReturn")} copiedLabel={t("agents.connect.copied")} />
      <p className="text-ui text-pretty text-text-secondary">{t("agents.consent.elsewhere")}</p>
      <div className="flex justify-end border-t border-border/70 pt-4">
        <Button type="button" onClick={() => navigate(address)}>
          {t("agents.consent.goBack", { host })}
          <ArrowRight aria-hidden className="size-4" />
        </Button>
      </div>
    </div>
  );
}
