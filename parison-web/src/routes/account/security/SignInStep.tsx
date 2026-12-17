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
 * The second step of a sign-in, on the same card as the password: a factor the person has, or the setup of one the
 * server requires, and the recovery codes that come with it.
 *
 * @packageDocumentation
 */

import { Button, ErrorMessage, Loading } from "@parison/ui";
import { ChevronRight, Fingerprint, Smartphone, type LucideIcon } from "lucide-react";
import { useEffect, useId, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { ApiError } from "@/api/client";
import {
  confirmStepTotp,
  passkeySignInOptions,
  saveStepPasskey,
  signInWithPasskey,
  stepPasskeyOptions,
  stepTotpSetup,
  stepWithCode,
  stepWithRecoveryCode,
  type Enrolled,
  type SignInStep,
  type StepMethod,
  type TotpSetup,
} from "@/api/security";
import type { User } from "@/api/types";
import { RecoveryCodes } from "@/components/RecoveryCodes";
import { createPasskey, isCanceled, passkeysSupported, signWithPasskey } from "@/lib/passkeys";
import { AccountFrame } from "@/routes/account/AccountScreens";
import { CodeField, PasskeyLabelField, QuietNote, TotpEnrollment, usePasskeyLabel } from "@/routes/account/security/parts";
import { useSession } from "@/session/session";

/** The classes of the card's one filled button. */
const PRIMARY = "mt-1 h-11 w-full rounded-[12px] font-semibold";

/** The classes of a link-like switch to another way. */
const SWITCH = "-mx-1 self-start rounded-md px-1 py-0.5 text-sm font-medium text-foreground outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring";

/**
 * Tells whether a refusal ended the pending step on the server, so the sign-in has to start over.
 *
 * @param error - what a step request threw
 * @returns whether it is `410 Gone` (expired, or too many wrong codes) or `409` (no step pending any more)
 */
export function endsStep(error: unknown): boolean {
  return error instanceof ApiError && (error.status === 410 || error.status === 409);
}

/**
 * Picks the factor the step asks for first: the authenticator app where the person has one, else a passkey, else a
 * recovery code.
 *
 * @param methods - what the person has
 * @param passkeys - whether this browser can use passkeys
 * @returns the first factor
 */
export function firstMethod(methods: readonly StepMethod[], passkeys: boolean): StepMethod {
  if (methods.includes("TOTP")) {
    return "TOTP";
  }
  if (passkeys && methods.includes("PASSKEY")) {
    return "PASSKEY";
  }
  return "RECOVERY_CODE";
}

/**
 * The properties of {@link SignInStepCard}.
 */
export interface SignInStepCardProps {
  /** The pending step. */
  readonly step: SignInStep;
  /** Called with the server's sentence when the step ended on the server and the sign-in starts over. */
  readonly onEnded: (message: string) => void;
}

/**
 * The card of the second step: asks for a factor the person has, or walks through setting one up when the server
 * requires it, and offers to start over as someone else.
 *
 * @param props - the step and what happens when it ends
 * @returns the card
 */
export function SignInStepCard({ step, onEnded }: SignInStepCardProps): ReactElement {
  const { t } = useTranslation();
  const session = useSession();
  const [leaving, setLeaving] = useState(false);
  const [enrolled, setEnrolled] = useState<Enrolled | null>(null);
  const ended = (error: unknown): boolean => {
    if (!endsStep(error)) {
      return false;
    }
    session.stepEnded();
    onEnded(error instanceof ApiError && error.detail !== null ? error.detail : t("secondStep.ended"));
    return true;
  };
  const startOver = (): void => {
    setLeaving(true);
    session.startOver().catch(() => session.stepEnded()).finally(() => setLeaving(false));
  };
  const footer = (
    <p>
      {t("secondStep.notYou")}{" "}
      <button type="button" className={SWITCH} disabled={leaving} onClick={startOver}>{t("secondStep.startOver")}</button>
    </p>
  );

  if (enrolled !== null && enrolled.recoveryCodes !== null) {
    const codes = enrolled.recoveryCodes;
    return (
      <AccountFrame title={t("setUpStep.codesTitle")} intro={t("setUpStep.codesIntro")} footer={<p>{t("setUpStep.codesNote")}</p>}>
        <div className="flex flex-col gap-4">
          <RecoveryCodes codes={codes} username={enrolled.user.username} />
          <Button type="button" size="lg" className={PRIMARY} onClick={() => session.signedIn(enrolled.user)}>
            {t("setUpStep.continue")}
          </Button>
        </div>
      </AccountFrame>
    );
  }
  if (step.step === "SET_UP_SECOND_FACTOR") {
    return (
      <AccountFrame title={t("setUpStep.title")} intro={t("setUpStep.intro", { name: step.displayName })} footer={footer}>
        <SetUpFactor step={step} ended={ended} onEnrolled={(done) => {
          if (done.recoveryCodes === null) {
            session.signedIn(done.user);
          } else {
            setEnrolled(done);
          }
        }} />
      </AccountFrame>
    );
  }
  return (
    <AccountFrame title={t("secondStep.title")} intro={t("secondStep.intro", { name: step.displayName })} footer={footer}>
      <ShowFactor step={step} ended={ended} onSignedIn={session.signedIn} />
    </AccountFrame>
  );
}

/**
 * Asks for one factor the person has, with the others as switches below.
 *
 * @param props - the step, the check whether a failure ended it, and what signing in does
 * @returns the form
 */
function ShowFactor({ step, ended, onSignedIn }: {
  step: SignInStep;
  ended: (error: unknown) => boolean;
  onSignedIn: (user: User) => void;
}): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const passkeys = passkeysSupported();
  const methods = step.methods.filter((method) => method !== "PASSKEY" || passkeys);
  const [method, setMethod] = useState<StepMethod>(() => firstMethod(step.methods, passkeys));
  const [code, setCode] = useState("");
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [canceled, setCanceled] = useState(false);

  const run = (action: () => Promise<User>): void => {
    setFailure(null);
    setCanceled(false);
    setRunning(true);
    action().then(onSignedIn, (reason: unknown) => {
      if (isCanceled(reason)) {
        setCanceled(true);
      } else if (!ended(reason)) {
        setFailure(reason);
      }
    }).finally(() => setRunning(false));
  };
  const submit = (event: FormEvent): void => {
    event.preventDefault();
    if (method === "TOTP") {
      run(() => stepWithCode(code));
    } else if (method === "RECOVERY_CODE") {
      run(() => stepWithRecoveryCode(code.trim()));
    } else {
      run(async () => signInWithPasskey(await signWithPasskey(await passkeySignInOptions())));
    }
  };
  const choose = (next: StepMethod): void => {
    setMethod(next);
    setCode("");
    setFailure(null);
    setCanceled(false);
  };
  const ready = method === "PASSKEY" || (method === "TOTP" ? code.length === 6 : code.trim() !== "");
  return (
    <form className="flex flex-col gap-4" onSubmit={submit} noValidate>
      {method === "TOTP" ? (
        <CodeField key="totp" id={`${id}-totp`} label={t("secondStep.totpLabel")} value={code} onChange={setCode} kind="totp" size="card"
          hint={t("secondStep.totpHint")} autoFocus />
      ) : null}
      {method === "RECOVERY_CODE" ? (
        <CodeField key="recovery" id={`${id}-recovery`} label={t("secondStep.recoveryLabel")} value={code} onChange={setCode} kind="recovery"
          size="card" hint={t("secondStep.recoveryHint")} autoFocus />
      ) : null}
      {method === "PASSKEY" ? <p className="text-sm leading-6 text-pretty text-muted-foreground">{t("secondStep.passkeyText")}</p> : null}
      {canceled ? <QuietNote>{t("secondStep.canceled")}</QuietNote> : null}
      {failure === null ? null : <ErrorMessage error={failure} />}
      <Button type="submit" size="lg" className={PRIMARY} aria-busy={running} disabled={running || !ready}>
        {method === "PASSKEY" ? <Fingerprint aria-hidden className="size-4" /> : null}
        {method === "PASSKEY" ? t("secondStep.usePasskey") : t("secondStep.submit")}
      </Button>
      <div className="flex flex-col gap-1.5 border-t border-foreground/10 pt-3">
        {methods.filter((other) => other !== method).map((other) => (
          <button key={other} type="button" className={SWITCH} onClick={() => choose(other)}>
            {t(`secondStep.switch.${other}`)}
          </button>
        ))}
        <p className="text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{t("secondStep.lostAll")}</p>
      </div>
    </form>
  );
}

/** One way to set up a second factor, as the choice shows it. */
const SET_UPS: readonly { method: "TOTP" | "PASSKEY"; icon: LucideIcon }[] = [
  { method: "TOTP", icon: Smartphone },
  { method: "PASSKEY", icon: Fingerprint },
];

/**
 * Walks through setting up a second factor during sign-in: the choice when there are two, then the authenticator
 * app or the passkey.
 *
 * @param props - the step, the check whether a failure ended it, and what a finished setup does
 * @returns the flow
 */
function SetUpFactor({ step, ended, onEnrolled }: {
  step: SignInStep;
  ended: (error: unknown) => boolean;
  onEnrolled: (enrolled: Enrolled) => void;
}): ReactElement {
  const { t } = useTranslation();
  const passkeys = passkeysSupported();
  const offered = SET_UPS.filter(({ method }) => step.methods.includes(method) && (method !== "PASSKEY" || passkeys));
  const [chosen, setChosen] = useState<"TOTP" | "PASSKEY" | null>(null);
  const method = offered.length === 1 ? (offered[0]?.method ?? null) : chosen;
  return (
    <div className="flex flex-col gap-4">
      {offered.length === 0 ? <ErrorMessage error={new Error(t("setUpStep.nothingPossible"))} /> : null}
      {offered.length > 1 && method === null ? (
        <div className="flex flex-col gap-2">
          <h2 className="text-sm leading-5 font-semibold">{t("setUpStep.choose")}</h2>
          {offered.map(({ method: candidate, icon: Icon }) => (
            <button key={candidate} type="button" onClick={() => setChosen(candidate)}
              className={
                "flex items-start gap-3 rounded-[12px] border border-foreground/15 px-3.5 py-3 text-start outline-none transition-colors "
                + "hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
              }>
              <Icon aria-hidden className="mt-0.5 size-5 shrink-0 text-text-secondary" />
              <span className="flex min-w-0 flex-1 flex-col gap-0.5">
                <span className="text-sm font-medium">{t(`setUpStep.${candidate}.name`)}</span>
                <span className="text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{t(`setUpStep.${candidate}.text`)}</span>
              </span>
              <ChevronRight aria-hidden className="mt-0.5 size-4 shrink-0 text-muted-foreground rtl:-scale-x-100" />
            </button>
          ))}
        </div>
      ) : null}
      {offered.length > 1 && method !== null ? (
        <p className="flex flex-wrap items-baseline gap-x-2 text-sm leading-6">
          <span className="font-medium">{t(`setUpStep.${method}.name`)}</span>
          <button type="button" className={SWITCH} onClick={() => setChosen(null)}>{t("setUpStep.change")}</button>
        </p>
      ) : null}
      {method === "TOTP" ? <StepTotp ended={ended} onEnrolled={onEnrolled} /> : null}
      {method === "PASSKEY" ? <StepPasskey ended={ended} onEnrolled={onEnrolled} /> : null}
    </div>
  );
}

/**
 * Sets up an authenticator app during sign-in.
 *
 * @param props - the check whether a failure ended the step, and what a finished setup does
 * @returns the setup
 */
function StepTotp({ ended, onEnrolled }: { ended: (error: unknown) => boolean; onEnrolled: (enrolled: Enrolled) => void }): ReactElement {
  const { t } = useTranslation();
  const [setup, setSetup] = useState<TotpSetup | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    let current = true;
    stepTotpSetup().then((made) => current && setSetup(made), (reason: unknown) => {
      if (current && !ended(reason)) {
        setFailure(reason);
      }
    });
    return () => {
      current = false;
    };
    // The secret is made once per attempt; a new rendering of the card must not replace the one being scanned.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [attempt]);
  if (failure !== null) {
    return <ErrorMessage error={failure} onRetry={() => {
      setFailure(null);
      setAttempt((value) => value + 1);
    }} />;
  }
  if (setup === null) {
    return <Loading />;
  }
  return (
    <TotpEnrollment setup={setup} size="card" submitLabel={t("setUpStep.totpSubmit")} onConfirm={async (code) => {
      try {
        onEnrolled(await confirmStepTotp(code));
      } catch (reason) {
        if (!ended(reason)) {
          throw reason;
        }
      }
    }} />
  );
}

/**
 * Creates a passkey during sign-in.
 *
 * @param props - the check whether a failure ended the step, and what a finished setup does
 * @returns the form
 */
function StepPasskey({ ended, onEnrolled }: { ended: (error: unknown) => boolean; onEnrolled: (enrolled: Enrolled) => void }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [label, setLabel] = usePasskeyLabel();
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [canceled, setCanceled] = useState(false);
  const submit = (event: FormEvent): void => {
    event.preventDefault();
    setFailure(null);
    setCanceled(false);
    setRunning(true);
    (async () => onEnrolled(await saveStepPasskey(label.trim(), await createPasskey(await stepPasskeyOptions()))))()
      .catch((reason: unknown) => {
        if (isCanceled(reason)) {
          setCanceled(true);
        } else if (!ended(reason)) {
          setFailure(reason);
        }
      })
      .finally(() => setRunning(false));
  };
  return (
    <form className="flex flex-col gap-4" onSubmit={submit} noValidate>
      <PasskeyLabelField id={`${id}-label`} value={label} onChange={setLabel} size="card" />
      {canceled ? <QuietNote>{t("factors.nothingSaved")}</QuietNote> : null}
      {failure === null ? null : <ErrorMessage error={failure} />}
      <Button type="submit" size="lg" className={PRIMARY} aria-busy={running} disabled={running}>
        <Fingerprint aria-hidden className="size-4" />
        {t("setUpStep.passkeySubmit")}
      </Button>
    </form>
  );
}
