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
 * The Sign-in place of the Server area, at `/server/sign-in`: "How do people get in, and who may?".
 *
 * @packageDocumentation
 */

import { Button, Checkbox, ConfirmDialog, ErrorMessage, Label, Loading } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { ChevronRight, CircleCheck, CirclePause, Fingerprint, LogIn, RectangleEllipsis } from "lucide-react";
import { useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, Navigate, useLocation } from "react-router";

import { adminKeys, changeServerSettings, getPeople, getServerSettings, type LocalLogin, type Person } from "@/api/admin";
import { getProviders, providerKeys, readProviderReturn, type Provider } from "@/api/providers";
import { invalidate, useResource } from "@/data/resource";
import { ProviderIcon } from "@/routes/providers/parts";
import { Empty, PlacePage, PlainList, Section } from "@/routes/project/places/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";

/**
 * The Sign-in place: every way to sign in to this server, with whether it is on and how many people use it, and the
 * way to add a provider.
 *
 * @remarks
 * The password comes first, with the server's rule on who may still use one, then passkeys, which work once the
 * server has its public address. Each provider leads to its own page,
 * where it is tested, limited and turned on. A test sign-in comes back to this address
 * (`?provider=<key>&test=done`), and the place passes it on to the provider's page.
 *
 * @returns the place
 */
export function SignInScreen(): ReactElement {
  const { t } = useTranslation();
  const location = useLocation();
  const returned = readProviderReturn(location.search);
  const providers = useResource(providerKeys.all, getProviders);
  if (returned.testDone && returned.provider !== null) {
    return <Navigate to={`/server/sign-in/${encodeURIComponent(returned.provider)}${location.search}`} replace />;
  }
  return (
    <PlacePage icon={LogIn} title={t("serverSignIn.place")} purpose={t("serverSignIn.purpose")}
      action={<Button asChild><Link to="/server/sign-in/new">{t("serverSignIn.add")}</Link></Button>}>
      <Section title={t("serverSignIn.methods")} hint={t("serverSignIn.methodsHint")}>
        <PlainList>
          <PasswordRow />
          <PasskeyRow />
          {(providers.data ?? []).map((provider) => <ProviderRow key={provider.key} provider={provider} />)}
        </PlainList>
        {providers.status === "loading" ? <Loading /> : null}
        {providers.status === "error" ? <ErrorMessage error={providers.error} onRetry={() => invalidate(providerKeys.all)} /> : null}
        {providers.data?.length === 0 ? <Empty title={t("serverSignIn.none")} hint={t("serverSignIn.noneHint")} /> : null}
      </Section>
    </PlacePage>
  );
}

/** How many names the question about the provider rule lists before it counts the rest. */
const NAMES_SHOWN = 5;

/**
 * Lists the people the rule "people who connected a provider must sign in with it" takes a way in from: active
 * accounts that are no administrators, have connected a provider and can still sign in with a password or a passkey.
 *
 * @remarks
 * Administrators keep their password under the rule, so they are left out; people without a provider are not
 * touched by it.
 *
 * @param people - everyone with an account
 * @returns the people it affects, by display name
 */
export function affectedByProviderRule(people: readonly Person[]): Person[] {
  return people
    .filter((person) => person.state === "ACTIVE" && !person.administrator
      && person.signInMethods.some((method) => method.kind === "PROVIDER")
      && person.signInMethods.some((method) => method.kind === "PASSWORD" || method.kind === "PASSKEY"))
    .sort((a, b) => a.displayName.localeCompare(b.displayName));
}

/**
 * The password: who may use one, and the rule that people who connected a provider must use the provider.
 *
 * @returns the row
 */
function PasswordRow(): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const settings = useResource(adminKeys.settings, getServerSettings);
  const people = useResource(adminKeys.people, getPeople);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [asking, setAsking] = useState(false);
  // Turning the rule on takes a way in from real people, so the question names them, as the second-factor rule does.
  const affected = people.data === undefined ? null : affectedByProviderRule(people.data);
  const affects = affected === null ? null : affected.length === 0 ? t("serverSignIn.passwordRuleAffectsNobody")
    : t("serverSignIn.passwordRuleAffects", {
      count: affected.length,
      names: new Intl.ListFormat(i18n.language, { type: "conjunction" }).format([
        ...affected.slice(0, NAMES_SHOWN).map((person) => person.displayName),
        ...(affected.length > NAMES_SHOWN ? [t("secondFactorPolicy.affectsMore", { count: affected.length - NAMES_SHOWN })] : []),
      ]),
    });
  // A confirmation through a provider comes back here and carries the chosen rule on.
  const { guard, dialog } = useConfirmIdentity({
    onResume: (name) => change(name === "password-rule:on" ? "NOT_FOR_PROVIDER_ACCOUNTS" : "EVERYONE"),
    resumes: (name) => name === "password-rule:on" || name === "password-rule:off",
  });
  const policy = settings.data?.localLogin;
  function change(localLogin: LocalLogin): void {
    setFailure(null);
    setRunning(true);
    guard(() => changeServerSettings({ localLogin }), localLogin === "EVERYONE" ? "password-rule:off" : "password-rule:on").then(() => {
      invalidate(adminKeys.settings);
      toastStore.show({ kind: "success", message: t("serverSignIn.passwordRuleSaved") });
    }, (error: unknown) => setFailure(shownFailure(error))).finally(() => setRunning(false));
  }
  return (
    <li className="flex flex-col gap-3 py-3">
      <div className="flex items-center gap-3">
        <RectangleEllipsis aria-hidden className="size-4 shrink-0 text-text-secondary" />
        <div className="flex min-w-0 flex-1 flex-col gap-0.5">
          <span className="text-ui font-medium">{t("serverSignIn.password")}</span>
          <span className="text-caption text-pretty text-muted-foreground">
            {policy === "NOT_FOR_PROVIDER_ACCOUNTS" ? t("serverSignIn.passwordRestricted") : t("serverSignIn.passwordEveryone")}
          </span>
        </div>
      </div>
      {policy === undefined ? null : (
        <div className="flex items-start gap-2.5 ps-7">
          <Checkbox id={`${id}-rule`} className="mt-0.5" checked={policy === "NOT_FOR_PROVIDER_ACCOUNTS"} disabled={running}
            aria-describedby={`${id}-rule-hint`} onCheckedChange={(checked) => (checked ? setAsking(true) : change("EVERYONE"))} />
          <div className="flex flex-col gap-0.5">
            <Label htmlFor={`${id}-rule`} className="text-ui">{t("serverSignIn.passwordRule")}</Label>
            <p id={`${id}-rule-hint`} className="text-caption text-pretty text-muted-foreground">{t("serverSignIn.passwordRuleHint")}</p>
          </div>
        </div>
      )}
      {failure === null ? null : <div className="ps-7"><ErrorMessage error={failure} /></div>}
      <ConfirmDialog
        request={asking ? {
          title: t("serverSignIn.passwordRuleConfirmTitle"),
          consequence: affects === null ? t("serverSignIn.passwordRuleConfirmText") : `${t("serverSignIn.passwordRuleConfirmText")} ${affects}`,
          confirmLabel: t("serverSignIn.passwordRuleConfirm"),
          destructive: true,
        } : null}
        onResolve={(confirmed) => {
          setAsking(false);
          if (confirmed) {
            change("NOT_FOR_PROVIDER_ACCOUNTS");
          }
        }}
      />
      {dialog}
    </li>
  );
}

/**
 * Passkeys: on wherever the server knows its public address, since a passkey belongs to that address; otherwise the
 * row says what is missing and links to where it is set. People add their passkeys themselves under Your account.
 *
 * @returns the row
 */
function PasskeyRow(): ReactElement | null {
  const { t } = useTranslation();
  const settings = useResource(adminKeys.settings, getServerSettings);
  const data = settings.data;
  if (data === undefined) {
    return null;
  }
  const on = data.publicUrl !== null;
  return (
    <li className="flex items-center gap-3 py-3">
      <Fingerprint aria-hidden className="size-4 shrink-0 text-text-secondary" />
      <span className="flex min-w-0 flex-1 flex-col gap-0.5">
        <span className="text-ui font-medium">{t("serverSignIn.passkeys")}</span>
        <span className="text-caption text-pretty text-muted-foreground">
          {!on ? t("serverSignIn.passkeysNeedAddress")
            : data.localLogin === "NOT_FOR_PROVIDER_ACCOUNTS" ? t("serverSignIn.passkeysRestricted") : t("serverSignIn.passkeysEveryone")}
        </span>
        {on ? null : (
          <Link to="/server/settings" className="w-fit rounded-md text-caption font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
            {t("serverSignIn.passkeysSetAddress")}
          </Link>
        )}
      </span>
      {on ? (
        <span className="inline-flex shrink-0 items-center gap-1.5 text-caption text-foreground">
          <CircleCheck aria-hidden className="size-3.5 text-text-secondary" />
          {t("serverSignIn.on")}
        </span>
      ) : (
        <span className="inline-flex shrink-0 items-center gap-1.5 text-caption text-muted-foreground">
          <CirclePause aria-hidden className="size-3.5" />
          {t("serverSignIn.off")}
        </span>
      )}
    </li>
  );
}

/**
 * One provider: its button's icon and text, its kind, whether it is on and how many people connected it; the whole
 * row opens its page.
 *
 * @param props - the provider
 * @returns the row
 */
function ProviderRow({ provider }: { provider: Provider }): ReactElement {
  const { t } = useTranslation();
  return (
    <li>
      <Link to={`/server/sign-in/${encodeURIComponent(provider.key)}`}
        className="-mx-2 flex items-center gap-3 rounded-[8px] px-2 py-3 outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring">
        <ProviderIcon name={provider.icon} className="size-4 shrink-0 text-text-secondary" />
        <span className="flex min-w-0 flex-1 flex-col gap-0.5">
          <span className="truncate text-ui font-medium">{provider.label}</span>
          <span className="text-caption text-muted-foreground">
            {t(`serverSignIn.typeNames.${provider.type}`)}
            {" · "}
            {provider.connectedPeople === 0 ? t("serverSignIn.nobody") : t("serverSignIn.people", { count: provider.connectedPeople })}
          </span>
        </span>
        {provider.enabled ? (
          <span className="inline-flex shrink-0 items-center gap-1.5 text-caption text-foreground">
            <CircleCheck aria-hidden className="size-3.5 text-text-secondary" />
            {t("serverSignIn.on")}
          </span>
        ) : (
          <span className="inline-flex shrink-0 items-center gap-1.5 text-caption text-muted-foreground">
            <CirclePause aria-hidden className="size-3.5" />
            {t("serverSignIn.off")}
          </span>
        )}
        <ChevronRight aria-hidden className="size-4 shrink-0 text-muted-foreground rtl:-scale-x-100" />
      </Link>
    </li>
  );
}
