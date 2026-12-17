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
 * The agreement step: a full screen over the app that shows the documents the server asks the person to agree to.
 *
 * @packageDocumentation
 */

import { useEffect, useRef, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { RefreshCw } from "lucide-react";
import type { ConfirmRequest } from "@parison/module-sdk";
import { Button, cn, ConfirmDialog, ErrorMessage, Loading, PrismPane } from "@parison/ui";

import { LegalMarkdown } from "@/legal/markdown";
import { VersionFacts } from "@/legal/parts";
import { acceptShown, retryLegalGate, useLegalGate, type LegalGateState } from "@/legal/gate";
import { BrandMark } from "@/components/BrandMark";
import { StepLayer } from "@/components/step/StepLayer";

/**
 * Asks a question in the step, above it, as signing out does when texts would be lost. Questions asked elsewhere lie
 * beneath the step and wait until it has gone.
 *
 * @param request - the question
 * @returns a promise of the answer; `false` also when the step goes before the person answered
 */
export type AskInStep = (request: ConfirmRequest) => Promise<boolean>;

/** The properties of {@link ConsentStep}. */
export interface ConsentStepProps {
  /**
   * Signs the person out, for someone who does not want to agree. The step stays until it is done and says so when the
   * promise rejects.
   *
   * @param ask - asks what has to be asked first
   * @returns nothing, or a promise that settles when the person is signed out or chose to stay
   */
  readonly onSignOut: (ask: AskInStep) => void | Promise<void>;
}

/**
 * Shows the agreement step when the server asks for an agreement, and nothing otherwise.
 *
 * @remarks
 * The step covers the app, which stays mounted beneath it with whatever was open, out of reach; all of it is there
 * again, unanswered, once the person agreed (see {@link StepLayer}). It offers to agree or to sign out; there is no way
 * around it, because the server refuses the person's calls until then.
 *
 * @param props - how to sign out
 * @returns the step, or `null` while nothing is asked
 */
export function ConsentStep({ onSignOut }: ConsentStepProps): ReactNode {
  const gate = useLegalGate();
  return gate.status === "asking" || gate.status === "failed" ? <Step gate={gate} onSignOut={onSignOut} /> : null;
}

/** The properties of {@link Step}. */
interface StepProps extends ConsentStepProps {
  /** What is asked. */
  readonly gate: Extract<LegalGateState, { readonly status: "asking" | "failed" }>;
}

/** A question the step shows. */
interface Question {
  /** The question. */
  readonly request: ConfirmRequest;
  /** Takes the answer. */
  readonly settle: (confirmed: boolean) => void;
}

/**
 * The step itself, mounted afresh each time the server asks.
 *
 * @param props - what is asked and how to sign out
 * @returns the step
 */
function Step({ gate, onSignOut }: StepProps): ReactElement {
  const { t, i18n } = useTranslation();
  const heading = useRef<HTMLHeadingElement>(null);
  const leave = useRef<HTMLButtonElement>(null);
  const leaving = useRef(false);
  const asked = useRef<Question | null>(null);
  const [question, setQuestion] = useState<Question | null>(null);
  const [signOutFailed, setSignOutFailed] = useState(false);
  const changed = gate.status === "asking" && gate.changed;
  const retrying = gate.status === "failed" && gate.retrying;
  useEffect(() => {
    heading.current?.focus();
  }, [gate.status, changed, retrying]);
  const answer = (confirmed: boolean): void => {
    const open = asked.current;
    asked.current = null;
    setQuestion(null);
    open?.settle(confirmed);
  };
  // Agreed to in another way while a question was open: nobody waits for an answer that cannot come.
  useEffect(() => () => asked.current?.settle(false), []);
  const ask: AskInStep = (request) => new Promise((resolve) => {
    asked.current?.settle(false);
    asked.current = { request, settle: resolve };
    setQuestion(asked.current);
  });
  const signOut = async (): Promise<void> => {
    // Open documents are saved first, which takes a moment in which the button may be pressed again.
    if (leaving.current) return;
    leaving.current = true;
    setSignOutFailed(false);
    try {
      await onSignOut(ask);
    } catch {
      setSignOutFailed(true);
    } finally {
      leaving.current = false;
    }
  };
  const count = gate.status === "asking" ? gate.pending.length : 0;
  const again = gate.status === "asking" && gate.pending.every((document) => !document.first);
  const renewedNames = gate.status === "asking" ? gate.pending.filter((document) => gate.renewed.includes(document.slug)).map((document) => document.title) : [];
  return (
    <StepLayer labelledBy="legal-consent-title" onEscape={() => answer(false)}>
      <div className="relative size-full">
        <div aria-hidden className="absolute inset-0 bg-background/80 backdrop-blur-sm" />
        {/* On a low window, such as a phone on its side or a page zoomed to 400 %, the whole pane scrolls so that the
            buttons at its foot can always be reached; on a tall one the texts scroll between header and footer. */}
        <div inert={question !== null} className="relative flex size-full overflow-y-auto overscroll-contain p-2 sm:p-6">
          <PrismPane className="relative m-auto flex w-full max-w-[48rem] flex-col [@media(min-height:34rem)]:max-h-full [@media(min-height:34rem)]:overflow-hidden">
            <header className="flex flex-col gap-2 border-b border-border/70 px-6 pt-6 pb-4">
              <BrandMark className="size-5" />
              <h1 ref={heading} id="legal-consent-title" tabIndex={-1} className="text-title text-balance outline-none">
                {t(again ? "legal.consent.titleAgain" : "legal.consent.title", { count })}
              </h1>
              <p className="max-w-[65ch] text-ui text-text-secondary">{t("legal.consent.lead", { count })}</p>
            </header>
            <div className="min-h-0 flex-1 px-6 py-5 [@media(min-height:34rem)]:overflow-y-auto">
              {gate.status === "failed" ? gate.retrying ? <Loading /> : (
                <ErrorMessage error={gate.error} onRetry={retryLegalGate} />
              ) : (
                <div className="flex flex-col gap-8">
                  {gate.changed ? (
                    <p role="status" className="flex max-w-[65ch] items-start gap-2 rounded-[8px] border border-state-outdated/45 bg-state-outdated-wash px-3 py-2 text-ui text-state-outdated-text">
                      <RefreshCw aria-hidden className="mt-0.5 size-3.5 shrink-0" />
                      {renewedNames.length > 0
                        ? t("legal.consent.changedNamed", { count: renewedNames.length, names: new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(renewedNames) })
                        : t("legal.consent.changed")}
                    </p>
                  ) : null}
                  {gate.pending.map((document, index) => (
                    <article
                      key={`${document.slug}/${document.label}`}
                      aria-labelledby={`legal-consent-${document.slug}`}
                      className={cn("flex flex-col gap-3", index > 0 && "border-t border-border/70 pt-8")}
                    >
                      <div className="flex flex-col gap-1">
                        <h2 id={`legal-consent-${document.slug}`} lang={document.language} className="text-heading text-pretty">{document.title}</h2>
                        <VersionFacts label={document.label} effectiveAt={document.effectiveAt} />
                      </div>
                      {!document.first && document.changeNote ? (
                        <div className="flex max-w-[65ch] flex-col gap-1 border-l-2 border-accent-text/50 pl-3">
                          <p className="text-ui font-medium">{t("legal.consent.whatChanged")}</p>
                          <p lang={document.language} className="text-ui text-pretty text-text-secondary">{document.changeNote}</p>
                        </div>
                      ) : null}
                      {document.summary ? <p lang={document.language} className="max-w-[65ch] text-reading text-pretty text-text-secondary">{document.summary}</p> : null}
                      <LegalMarkdown source={document.body} lang={document.language} nested />
                    </article>
                  ))}
                  {gate.error ? <ErrorMessage error={gate.error} /> : null}
                </div>
              )}
            </div>
            <footer className="flex flex-wrap items-center justify-end gap-2 border-t border-border/70 px-6 py-4">
              {signOutFailed ? <p role="alert" className="mr-auto text-ui text-pretty text-state-problem-text">{t("save.signOutFailed")}</p> : null}
              <Button ref={leave} variant="ghost" onClick={() => void signOut()}>{t("legal.consent.signOut")}</Button>
              {gate.status === "asking" ? (
                <Button variant="primary" disabled={gate.sending} onClick={() => void acceptShown()}>
                  {gate.sending ? t("legal.consent.agreeing") : t("legal.consent.agree", { count })}
                </Button>
              ) : null}
            </footer>
          </PrismPane>
        </div>
      </div>
      <ConfirmDialog request={question?.request ?? null} onResolve={answer} returnFocus={leave} />
    </StepLayer>
  );
}
