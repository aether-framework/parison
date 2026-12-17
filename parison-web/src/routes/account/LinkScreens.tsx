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

import { absoluteTime, Button, Checkbox, ErrorMessage, Label, Loading } from "@parison/ui";
import { Fingerprint, RectangleEllipsis } from "lucide-react";
import { useEffect, useId, useState, type FormEvent, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { Link, useLocation, useNavigate, useParams } from "react-router";

import { lookUpLink, redeemWithPassword, type PendingLink, type SignInMethod } from "@/api/admin";
import { ApiError } from "@/api/client";
import { joinWithProvider, readProviderReturn } from "@/api/providers";
import { joinPasskeyOptions, joinWithPasskey } from "@/api/security";
import { createPasskey, isCanceled, passkeysSupported } from "@/lib/passkeys";
import { providerIcon } from "@/lib/providerIcons";
import { AccountFrame, Field, useSubmit } from "@/routes/account/AccountScreens";
import { leaveFor, ProviderIcon, ProviderProblemMessage } from "@/routes/providers/parts";
import { ChoiceCards, PasskeyLabelField, QuietNote, usePasskeyLabel } from "@/routes/account/security/parts";
import { useSession } from "@/session/session";

/**
 * What the page of a link knows: still asking, the link, or why it does not work.
 */
type LinkState = { kind: "loading" } | { kind: "ready"; link: PendingLink } | { kind: "broken"; error: unknown };

/**
 * Asks the server once what a link's token leads to, without using the link.
 *
 * @param token - the last part of the link
 * @returns what the page knows
 */
function usePendingLink(token: string): LinkState {
  const [state, setState] = useState<LinkState>({ kind: "loading" });
  useEffect(() => {
    let current = true;
    lookUpLink(token).then(
      (link) => current && setState({ kind: "ready", link }),
      (error: unknown) => current && setState({ kind: "broken", error }),
    );
    return () => {
      current = false;
    };
  }, [token]);
  return state;
}

/**
 * Which page a link opened: an invitation or a password reset.
 */
type LinkPage = "join" | "reset";

/**
 * The reasons a link stops working, as the last part of the problem type the server names
 * (`urn:parison:problem:link-<reason>`).
 */
const LINK_PROBLEMS = ["used", "canceled", "expired", "disabled", "mismatch"] as const;

/**
 * The start of every problem type of a link that does not work.
 */
const LINK_PROBLEM_PREFIX = "urn:parison:problem:link-";

/**
 * Says in the reader's language why a link no longer works and what to do next, from the problem type of the server's
 * answer.
 *
 * @param error - what the request failed with
 * @param page - which page the link opened, since the next step differs
 * @param t - the translation function
 * @returns the sentence, or `null` when the failure is not one of a link that stopped working
 */
function linkProblemText(error: unknown, page: LinkPage, t: TFunction): string | null {
  if (!(error instanceof ApiError)) {
    return null;
  }
  // Every answer about a link names its reason; a bare 404 still means nobody knows the token.
  const reason = error.type?.startsWith(LINK_PROBLEM_PREFIX) === true ? error.type.slice(LINK_PROBLEM_PREFIX.length)
    : error.status === 404 ? "unknown" : null;
  if (reason === "unknown") {
    return t("join.unknownLink");
  }
  return reason !== null && (LINK_PROBLEMS as readonly string[]).includes(reason) ? t(`linkProblem.${page}.${reason}`)
    : null;
}

/**
 * The page of a link that no longer works: why, in the reader's language, what to do, and the way to the sign-in
 * page.
 *
 * @param props - the heading, the advice, which page the link opened and the server's answer
 * @returns the page
 */
function BrokenLink({ title, hint, page, error }: { title: string; hint: string; page: LinkPage; error: unknown }): ReactElement {
  const { t } = useTranslation();
  // A link the server does not know, or one that was used, replaced, taken back or has expired, gets its own sentence
  // with the way forward. Any other failure keeps the general advice and shows itself.
  const known = linkProblemText(error, page, t);
  return (
    <AccountFrame title={title} intro={known ?? hint} footer={<Link className="font-medium text-foreground underline-offset-4 hover:underline" to="/login">{t("join.toSignIn")}</Link>}>
      {known === null ? <ErrorMessage error={error} /> : null}
    </AccountFrame>
  );
}

/**
 * Shows why using a link failed: a link that stopped working in the meantime in the reader's language, anything else
 * as the server says it.
 *
 * @param props - what the request failed with and which page the link opened
 * @returns the message
 */
function LinkFailure({ error, page }: { error: unknown; page: LinkPage }): ReactElement {
  const { t } = useTranslation();
  const known = linkProblemText(error, page, t);
  return <ErrorMessage error={known === null ? error : new Error(known)} />;
}

/**
 * Chooses a password through a link, then signs in with it and opens Parison.
 *
 * @param props - the link's token and account, the labels of the form, whether to offer revoking the tokens, and which
 *   page the link opened
 * @returns the form
 */
function PasswordForm({
  token,
  link,
  fieldLabel,
  hint,
  submitLabel,
  offerRevoke,
  page,
}: {
  token: string;
  link: PendingLink;
  fieldLabel: string;
  hint?: string;
  submitLabel: string;
  offerRevoke: boolean;
  page: LinkPage;
}): ReactElement {
  const { t } = useTranslation();
  const session = useSession();
  const navigate = useNavigate();
  const revokeId = useId();
  const [password, setPassword] = useState("");
  const [revoke, setRevoke] = useState(false);
  const { submit, running, failure } = useSubmit(async () => {
    const user = await redeemWithPassword(token, password, revoke);
    await session.logIn(user.username, password);
    await navigate("/", { replace: true });
  });
  return (
    <form className="flex flex-col gap-4" onSubmit={submit} noValidate>
      {/* Lets password managers store the new password under the right login name. */}
      <input type="text" name="username" autoComplete="username" value={link.user.username} readOnly hidden />
      <Field id="new-password" type="password" label={fieldLabel} value={password} onChange={setPassword}
        autoComplete="new-password" {...(hint === undefined ? {} : { hint })} />
      {offerRevoke ? (
        <div className="flex items-start gap-2.5">
          <Checkbox id={revokeId} checked={revoke} onCheckedChange={setRevoke}
            aria-describedby={`${revokeId}-hint`} className="mt-0.5" />
          <div className="flex flex-col gap-0.5">
            <Label htmlFor={revokeId} className="text-[0.8125rem]">{t("reset.revokeTokens")}</Label>
            <span id={`${revokeId}-hint`} className="text-[0.8125rem] leading-5 text-muted-foreground">
              {t("reset.revokeTokensHint")}
            </span>
          </div>
        </div>
      ) : null}
      {failure === null ? null : <LinkFailure error={failure} page={page} />}
      <Button type="submit" size="lg" className="mt-2 h-11 w-full rounded-[12px] font-semibold" disabled={running}>
        {submitLabel}
      </Button>
    </form>
  );
}

/**
 * Creates a passkey for the invited account through the link, which signs the browser in, then opens Parison.
 *
 * @remarks
 * The name is offered from this browser, such as "Chrome on Windows", so the person later knows which passkey is
 * which. Closing the browser's dialog saves nothing and says so quietly; the link still works.
 *
 * @param props - the link's token
 * @returns the form
 */
function PasskeyJoinForm({ token }: { token: string }): ReactElement {
  const { t } = useTranslation();
  const session = useSession();
  const navigate = useNavigate();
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
    (async () => {
      const credential = await createPasskey(await joinPasskeyOptions(token));
      session.signedIn(await joinWithPasskey(token, label.trim(), credential));
      await navigate("/", { replace: true });
    })().catch((reason: unknown) => {
      if (isCanceled(reason)) {
        setCanceled(true);
      } else {
        setFailure(reason);
      }
    }).finally(() => setRunning(false));
  };
  return (
    <form className="flex flex-col gap-4" onSubmit={submit} noValidate>
      <p className="text-sm leading-6 text-pretty text-muted-foreground">{t("joinPasskey.text")}</p>
      <PasskeyLabelField id={`${id}-label`} value={label} onChange={setLabel} size="card" />
      {canceled ? <QuietNote>{t("factors.nothingSaved")}</QuietNote> : null}
      {failure === null ? null : <LinkFailure error={failure} page="join" />}
      <Button type="submit" size="lg" className="mt-2 h-11 w-full rounded-[12px] font-semibold" aria-busy={running} disabled={running}>
        <Fingerprint aria-hidden className="size-4" />
        {t("joinPasskey.submit")}
      </Button>
    </form>
  );
}

/**
 * Accepts the invitation by connecting an account of a provider: the page goes to the provider, and comes back signed
 * in, or with the reason it was refused.
 *
 * @param props - the link's token and the provider
 * @returns the form
 */
function ProviderJoinForm({ token, method }: { token: string; method: SignInMethod }): ReactElement {
  const { t } = useTranslation();
  const { submit, running, failure } = useSubmit(async () => {
    leaveFor(await joinWithProvider(token, method.id));
    // The page is leaving; the button stays busy until it has.
    await new Promise<never>(() => undefined);
  });
  return (
    <form className="flex flex-col gap-4" onSubmit={submit} noValidate>
      <p className="text-sm leading-6 text-pretty text-muted-foreground">{t("providerJoin.text", { name: method.label })}</p>
      {failure === null ? null : <LinkFailure error={failure} page="join" />}
      <Button type="submit" size="lg" className="mt-2 h-11 w-full rounded-[12px] font-semibold" aria-busy={running} disabled={running}>
        <ProviderIcon name={method.icon} className="size-4" />
        {running ? t("providerSignIn.leaving", { name: method.label }) : t("providerJoin.submit", { name: method.label })}
      </Button>
    </form>
  );
}

/**
 * The kinds of sign-in this page lets a newcomer choose: a password, a passkey where the browser can make one, and
 * every provider the server has turned on.
 *
 * @param method - a method the server offers
 * @returns whether the page can set it up
 */
function knownMethod(method: SignInMethod): boolean {
  return method.kind === "PASSWORD" || method.kind === "PROVIDER" || (method.kind === "PASSKEY" && passkeysSupported());
}

/**
 * Names a method for the choice, so a password and a passkey with the same id stay apart.
 *
 * @param method - the method
 * @returns its key
 */
function methodKey(method: SignInMethod): string {
  return `${method.kind}:${method.id}`;
}

/**
 * The page an invitation link opens, at `/join/<token>`: who invited the person, under which name they join, and the
 * one question "How do you want to sign in?".
 *
 * @remarks
 * The token never reaches a URL the server sees: the page sends it in a request body. The page answers in the
 * person's language before anything else, with the language switch in the corner, since a newcomer has chosen
 * nothing yet. With one way to sign in, the form follows at once; with several, the person picks one first.
 *
 * @returns the page
 */
export function JoinScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const { token = "" } = useParams();
  const state = usePendingLink(token);
  const returned = readProviderReturn(useLocation().search);
  // A provider that refused the invitation is chosen again, so its reason stands beside it.
  const [chosen, setChosen] = useState<string | null>(returned.provider === null ? null : `PROVIDER:${returned.provider}`);

  if (state.kind === "loading") {
    return <AccountFrame title={t("join.titleNoInviter")} intro={t("join.checking")} footer={null}><Loading /></AccountFrame>;
  }
  if (state.kind === "broken" || state.link.purpose !== "INVITE") {
    return <BrokenLink title={t("join.broken")} hint={t("join.brokenHint")} page="join" error={state.kind === "broken" ? state.error : new Error(t("join.brokenHint"))} />;
  }
  const { link } = state;
  const methods = link.methods.filter(knownMethod);
  const method = methods.length === 1 ? methods[0] : methods.find((candidate) => methodKey(candidate) === chosen);
  const methodLabel = (candidate: SignInMethod): string =>
    candidate.kind === "PASSWORD" ? t("join.methodPassword")
      : candidate.kind === "PASSKEY" ? t("join.methodPasskey")
        : t("join.methodProvider", { name: candidate.label });
  return (
    <AccountFrame
      legalLinks
      title={link.createdBy === null ? t("join.titleNoInviter") : t("join.title", { name: link.createdBy.displayName })}
      intro={t(methods.length > 1 ? "join.intro" : method?.kind === "PASSKEY" ? "joinPasskey.introOne" : method?.kind === "PROVIDER" ? "providerJoin.introOne" : "join.introOne",
        { displayName: link.user.displayName, username: link.user.username, name: method?.label ?? "" })}
      footer={<p>{t("join.expires", { time: absoluteTime(link.expiresAt, i18n.language) })}</p>}
    >
      <div className="flex flex-col gap-4">
        {returned.problem === null ? null : (
          <ProviderProblemMessage problem={returned.problem}
            name={link.methods.find((candidate) => candidate.kind === "PROVIDER" && candidate.id === returned.provider)?.label ?? t("providerSignIn.theProvider")} />
        )}
        {methods.length > 1 ? (
          <ChoiceCards label={t("join.method")} value={method === undefined ? null : methodKey(method)} onChange={setChosen}
            choices={methods.map((candidate) => ({
              value: methodKey(candidate),
              name: methodLabel(candidate),
              icon: candidate.kind === "PASSWORD" ? RectangleEllipsis : candidate.kind === "PASSKEY" ? Fingerprint : providerIcon(candidate.icon),
            }))} />
        ) : null}
        {method?.kind === "PASSWORD" ? (
          <PasswordForm token={token} link={link} fieldLabel={t("join.password")} hint={t("join.passwordHint")}
            submitLabel={t("join.submit")} offerRevoke={false} page="join" />
        ) : null}
        {method?.kind === "PASSKEY" ? <PasskeyJoinForm token={token} /> : null}
        {method?.kind === "PROVIDER" ? <ProviderJoinForm key={method.id} token={token} method={method} /> : null}
      </div>
    </AccountFrame>
  );
}

/**
 * The page a reset link opens, at `/reset/<token>`: a new password for the named account, optionally revoking its
 * API tokens, then signed in.
 *
 * @returns the page
 */
export function ResetScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const { token = "" } = useParams();
  const state = usePendingLink(token);

  if (state.kind === "loading") {
    return <AccountFrame title={t("reset.title")} intro={t("join.checking")} footer={null}><Loading /></AccountFrame>;
  }
  if (state.kind === "broken" || state.link.purpose === "INVITE") {
    return <BrokenLink title={t("reset.broken")} hint={t("reset.brokenHint")} page="reset" error={state.kind === "broken" ? state.error : new Error(t("reset.brokenHint"))} />;
  }
  const { link } = state;
  return (
    <AccountFrame
      legalLinks
      title={t("reset.title")}
      intro={t("reset.intro", { displayName: link.user.displayName, username: link.user.username })}
      footer={<p>{t("reset.expires", { time: absoluteTime(link.expiresAt, i18n.language) })}</p>}
    >
      <PasswordForm token={token} link={link} fieldLabel={t("reset.password")} hint={t("join.passwordHint")}
        submitLabel={t("reset.submit")} offerRevoke page="reset" />
    </AccountFrame>
  );
}
