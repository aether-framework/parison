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
 * The page of one sign-in provider, at `/server/sign-in/<key>`: test it, decide who may use it, map its groups to
 * teams, decide what signing out does, shape its button, keep its connection, turn it on or off, and remove it.
 *
 * @packageDocumentation
 */

import { buttonVariants, Button, Checkbox, ConfirmDialog, ErrorMessage, Input, Label, Loading, PaneError, Textarea } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Check, Circle, CircleCheck, CirclePause, LogOut, ShieldAlert, TriangleAlert } from "lucide-react";
import { useCallback, useId, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate, useParams } from "react-router";

import { adminKeys } from "@/api/admin";
import { ApiError } from "@/api/client";
import {
  changeProvider,
  deleteProvider,
  getProvider,
  providerKeys,
  type Provider,
  type ProviderChange,
  type ProviderTestResult,
} from "@/api/providers";
import { invalidate, setResource, useResource } from "@/data/resource";
import { PROVIDER_ICON_NAMES, providerIcon } from "@/lib/providerIcons";
import { PlacePage, Section } from "@/routes/project/places/parts";
import { ProviderIcon } from "@/routes/providers/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { ChoiceCards } from "@/routes/account/security/parts";
import { AddressList, ConnectionFields, Field, linesOf, SeenGroups, sharedTenant, type ConnectionValues } from "@/routes/server/signIn/fields";
import { GroupMappings } from "@/routes/server/signIn/GroupMappings";
import { useKeptForm } from "@/routes/server/signIn/keptForm";
import { TestSection, TestStart } from "@/routes/server/signIn/ProviderTest";
import { SaveRow, UnsavedChanges, useReleaseUnsaved, useUnsaved } from "@/routes/server/signIn/unsaved";

/** Runs a change of a provider, keeps the answer as the provider, gives up the typed values it sent, and tells what it did. */
type Change = (key: string, change: Omit<ProviderChange, "version">, done: string, settle?: () => void) => void;

/** Runs a sensitive action once the administrator confirmed who they are, when the server asks for that. */
type Guard = <T>(action: () => Promise<T>) => Promise<T>;

/**
 * Runs one change of a provider at a time and keeps its failure.
 *
 * @remarks
 * Changing a provider is sensitive: the server asks the administrator to confirm who they are when their last
 * sign-in is older than a few minutes, and the guard asks and runs the change once more. When someone else changed the
 * provider meanwhile, their version loads beside the failure, so the next save goes through.
 *
 * @param provider - the provider as loaded
 * @param guard - asks the administrator to confirm who they are when the server wants it
 * @returns the function that runs a change, the key of the running one, and the failure of a key as a message
 */
function useProviderChange(provider: Provider, guard: Guard): {
  change: Change;
  running: string | null;
  failed: (key: string) => ReactElement | null;
  collided: string | null;
} {
  const { t } = useTranslation();
  const [running, setRunning] = useState<string | null>(null);
  const [failure, setFailure] = useState<{ key: string; error: unknown } | null>(null);
  // The key of the change that someone else's save met, until the next change.
  const [collided, setCollided] = useState<string | null>(null);
  const change: Change = (key, values, done, settle) => {
    setFailure(null);
    setCollided(null);
    setRunning(key);
    guard(() => changeProvider(provider.key, { version: provider.version, ...values })).then((changed) => {
      setResource(providerKeys.one(provider.key), changed);
      settle?.();
      invalidate(providerKeys.all);
      invalidate(adminKeys.signIn);
      toastStore.show({ kind: "success", message: done });
    }, (error: unknown) => {
      const status = error instanceof ApiError ? error.status : 0;
      if (status === 409) {
        setCollided(key);
        invalidate(providerKeys.one(provider.key));
      }
      const shown = status === 404 ? new Error(t("providerDetail.gone")) : shownFailure(error);
      setFailure(shown === null ? null : { key, error: shown });
    }).finally(() => setRunning(null));
  };
  const failed = (key: string): ReactElement | null => (failure?.key === key ? <ErrorMessage error={failure.error} /> : null);
  return { change, running, failed, collided };
}

/**
 * The page of one provider.
 *
 * @remarks
 * The page follows the order in which an administrator sets a provider up: test it with their own account, decide who
 * may use it, map groups to teams, then turn it on, its one primary action while it is off. What signing out does,
 * the button, the connection with its machine ids and the removal follow. Each section saves on its own and says
 * when it holds changes that are not saved; leaving the page with such changes asks first. What is typed in a section
 * stays when another one is saved, when someone else changes the provider, and when they remove it. A window opened for a
 * test arrives at `?test=start` and goes on to the provider at once.
 *
 * @returns the page
 */
export function ProviderScreen(): ReactElement {
  const { t } = useTranslation();
  const { key = "" } = useParams();
  const location = useLocation();
  const provider = useResource(providerKeys.one(key), () => getProvider(key));
  if (provider.data === undefined) {
    if (provider.status === "error") {
      return provider.error instanceof ApiError && provider.error.status === 404
        ? <PaneError error={new Error(t("serverSignIn.notFound"))} />
        : <PaneError error={provider.error} onRetry={() => invalidate(providerKeys.one(key))} />;
    }
    return <Loading />;
  }
  if (new URLSearchParams(location.search).get("test") === "start") {
    return <TestStart provider={provider.data} />;
  }
  return <ProviderPage key={provider.data.key} provider={provider.data} />;
}

/**
 * The sections of a loaded provider.
 *
 * @param props - the provider
 * @returns the page
 */
function ProviderPage({ provider }: { provider: Provider }): ReactElement {
  const { t } = useTranslation();
  const { guard, dialog } = useConfirmIdentity();
  const { change, running, failed, collided } = useProviderChange(provider, guard);
  const [tested, setTested] = useState<ProviderTestResult | null>(null);
  const [asking, setAsking] = useState(false);
  const onResult = useCallback((result: ProviderTestResult) => setTested(result), []);
  const name = provider.label;
  // Until a test went through, testing is the page's one primary action; turning on follows it.
  const passed = tested !== null && tested.problem === null;
  const toggle = (): void => change("enabled", { enabled: !provider.enabled },
    provider.enabled ? t("providerDetail.turnedOff", { name }) : t("providerDetail.turnedOn", { name }));
  const steps: { done: boolean; text: string; target: string }[] = [
    { done: passed, text: passed ? t("providerDetail.stepTested") : t("providerDetail.stepTest"), target: "#provider-test" },
    {
      done: true,
      text: provider.allowNewAccounts ? t("providerDetail.stepWhoNew") : t("providerDetail.stepWhoExisting"),
      target: "#provider-who",
    },
  ];
  return (
    <UnsavedChanges>
    <PlacePage icon={providerIcon(provider.icon)} title={name} purpose={t("providerDetail.purpose", { type: t(`serverSignIn.typeNames.${provider.type}`) })}
      action={(
        <Button variant={provider.enabled || !passed ? "secondary" : "primary"} aria-busy={running === "enabled"} disabled={running !== null}
          onClick={provider.enabled ? toggle : () => setAsking(true)}>
          {provider.enabled ? t("providerDetail.turnOff") : t("providerDetail.turnOn")}
        </Button>
      )}>
      <div className="-mt-2 flex flex-col gap-3">
        <p className="flex items-start gap-2 text-ui text-pretty">
          {provider.enabled
            ? <CircleCheck aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />
            : <CirclePause aria-hidden className="mt-0.5 size-4 shrink-0 text-muted-foreground" />}
          {provider.enabled ? t("providerDetail.stateOn", { name }) : t("providerDetail.stateOff")}
        </p>
        {failed("enabled")}
        {provider.enabled ? null : (
          <div className="flex flex-col gap-1.5">
            <p className="text-ui font-medium">{t("providerDetail.steps")}</p>
            <ul className="flex flex-col gap-1 text-ui">
              {steps.map((step) => (
                <li key={step.target} className="flex items-start gap-2">
                  {step.done
                    ? <CircleCheck aria-hidden className="mt-0.5 size-4 shrink-0 text-state-done-text" />
                    : <Circle aria-hidden className="mt-0.5 size-4 shrink-0 text-muted-foreground" />}
                  <a className="text-pretty underline-offset-4 hover:underline" href={step.target}>{step.text}</a>
                </li>
              ))}
              <li className="flex items-start gap-2 text-text-secondary">
                <Circle aria-hidden className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
                <a className="text-pretty underline-offset-4 hover:underline" href="#provider-groups">{t("providerDetail.stepGroups")}</a>
              </li>
            </ul>
          </div>
        )}
      </div>
      <div id="provider-test" className="scroll-mt-4"><TestSection provider={provider} onResult={onResult} primary={!provider.enabled && !passed} guard={guard} /></div>
      <div id="provider-who" className="scroll-mt-4"><WhoSection provider={provider} change={change} running={running} failed={failed} /></div>
      <div id="provider-groups" className="scroll-mt-4">
        <GroupsSection provider={provider} change={change} running={running} failed={failed} suggestions={tested?.groups ?? []} />
      </div>
      <SecondFactorSection provider={provider} change={change} running={running} failed={failed} />
      <SignOutSection provider={provider} change={change} running={running} failed={failed} />
      <ButtonSection provider={provider} change={change} running={running} failed={failed} />
      <ConnectionSection provider={provider} change={change} running={running} failed={failed} collided={collided} />
      <RemoveSection provider={provider} guard={guard} />
      {dialog}
      <ConfirmDialog
        request={asking ? {
          title: t("providerDetail.turnOnTitle", { name }),
          description: provider.allowNewAccounts ? t("providerDetail.turnOnNew", { name }) : t("providerDetail.turnOnExisting", { name }),
          consequence: passed ? t("providerDetail.turnOnTested") : t("providerDetail.turnOnUntested"),
          confirmLabel: t("providerDetail.turnOn"),
        } : null}
        onResolve={(confirmed) => {
          setAsking(false);
          if (confirmed) {
            toggle();
          }
        }}
      />
    </PlacePage>
    </UnsavedChanges>
  );
}

/**
 * Names what a section keeps of the typed values.
 *
 * @param provider - the provider
 * @param section - the section
 * @returns the name
 */
function formName(provider: Provider, section: string): string {
  return `sign-in-provider/${provider.key}/${section}`;
}

/** What every form section of the page gets. */
interface FormSectionProps {
  /** The provider as loaded. */
  readonly provider: Provider;
  /** Runs a change. */
  readonly change: Change;
  /** The key of the running change. */
  readonly running: string | null;
  /** The failure of a change, as a message. */
  readonly failed: (key: string) => ReactElement | null;
}

/**
 * Tells whether people without an account may be let in with these conditions: the server refuses it without one.
 *
 * @param provider - the provider, for its kind and its Entra ID tenants
 * @param conditions - the conditions as they would be saved
 * @returns whether at least one condition names who may come in
 */
export function guarded(provider: Pick<Provider, "type" | "allowedTenants">, conditions: { domains: readonly string[]; group: string; guild: string }): boolean {
  return conditions.domains.length > 0 || conditions.group !== "" || conditions.guild !== ""
    || (provider.type === "ENTRA" && provider.allowedTenants.length > 0);
}

/**
 * "Who may use it": people who already have an account (and those invited), or also people without one, and the
 * conditions everyone who signs in must meet.
 *
 * @remarks
 * Letting in people without an account needs a condition, as the server insists; the section says so before saving
 * and does not offer the save until one is named. Entra ID never verifies addresses, so it has no email domains; its
 * allowed tenants are its condition. Discord has servers and roles instead of groups.
 *
 * @param props - the provider and the page's runner
 * @returns the section
 */
function WhoSection({ provider, change, running, failed }: FormSectionProps): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const name = provider.label;
  const { values, moved, set, settle, discard } = useKeptForm(formName(provider, "who"), {
    newAccounts: provider.allowNewAccounts,
    domains: provider.allowedDomains.join("\n"),
    group: provider.requiredGroup ?? "",
    guild: provider.guildId ?? "",
    role: provider.requiredRole ?? "",
  });
  const { newAccounts, domains, group, guild, role } = values;
  const entra = provider.type === "ENTRA";
  const discord = provider.type === "DISCORD";
  const domainList = entra ? [] : linesOf(domains);
  const safe = !newAccounts || guarded(provider, { domains: domainList, group: discord ? "" : group.trim(), guild: discord ? guild.trim() : "" });
  const dirty = newAccounts !== provider.allowNewAccounts || domains !== provider.allowedDomains.join("\n")
    || group !== (provider.requiredGroup ?? "") || guild !== (provider.guildId ?? "") || role !== (provider.requiredRole ?? "");
  useUnsaved(t("who.title"), dirty, discard);
  const save = (event: FormEvent): void => {
    event.preventDefault();
    if (!safe) {
      return;
    }
    change("who", {
      allowNewAccounts: newAccounts,
      ...(entra ? {} : { allowedDomains: domainList }),
      ...(discord ? { guildId: guild.trim(), requiredRole: role.trim() } : { requiredGroup: group.trim() }),
    }, t("who.saved", { name }), () => settle(values));
  };
  return (
    <Section title={t("who.title")} hint={t("who.hint", { name })}>
      <form className="flex flex-col gap-4" onSubmit={save} noValidate>
        <div className="max-w-xl">
          <ChoiceCards label={t("who.choice", { name })} value={newAccounts ? "new" : "existing"} onChange={(value) => set({ newAccounts: value === "new" })}
            choices={[
              { value: "existing", name: t("who.existing"), text: t("who.existingText") },
              { value: "new", name: t("who.newAccounts"), text: t("who.newAccountsText") },
            ]} />
        </div>
        <div className="grid max-w-xl gap-4">
          {entra ? <p className="text-ui text-pretty text-text-secondary">{t("who.domainsEntra")}</p> : (
            <Field id={`${id}-domains`} moved={moved.domains} label={t("who.domains")} hint={t("who.domainsHint")}>
              <Textarea id={`${id}-domains`} className="font-mono text-ui" spellCheck={false} rows={2} placeholder="studio.example" value={domains}
                aria-describedby={`${id}-domains-hint`} onChange={(event) => set({ domains: event.target.value })} />
            </Field>
          )}
          {discord ? (
            <div className="grid gap-4 sm:grid-cols-2">
              <Field id={`${id}-guild`} moved={moved.guild} label={t("who.guild")} hint={t("who.guildHint")}>
                <Input id={`${id}-guild`} inputMode="numeric" className="figures h-9 font-mono text-ui" autoComplete="off" value={guild}
                  aria-describedby={`${id}-guild-hint`} onChange={(event) => set({ guild: event.target.value.replace(/\D/g, "") })} />
              </Field>
              <Field id={`${id}-role`} moved={moved.role} label={t("who.role")} hint={t("who.roleHint")}>
                <Input id={`${id}-role`} inputMode="numeric" className="figures h-9 font-mono text-ui" autoComplete="off" value={role}
                  aria-describedby={`${id}-role-hint`} onChange={(event) => set({ role: event.target.value.replace(/\D/g, "") })} />
              </Field>
            </div>
          ) : (
            <Field id={`${id}-group`} moved={moved.group} label={t("who.group")} hint={t("who.groupHint")}>
              <Input id={`${id}-group`} className="h-9 text-ui" autoComplete="off" spellCheck={false} value={group}
                aria-describedby={`${id}-group-hint`} onChange={(event) => set({ group: event.target.value })} />
            </Field>
          )}
        </div>
        {safe ? null : (
          <p role="status" className="flex max-w-xl items-start gap-2 text-ui text-pretty text-state-outdated-text">
            <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
            {t("who.needsCondition")}
          </p>
        )}
        <SaveRow label={t("who.save")} running={running === "who"} busy={running !== null} dirty={dirty}
          blocked={safe ? null : t("who.blocked")} failure={failed("who")} />
      </form>
    </Section>
  );
}

/**
 * "Groups and teams": which claim carries the groups, whether people leave a team with its group, the teams groups
 * fill, and the administrator group behind its own switch.
 *
 * @param props - the provider, the page's runner, and groups a test just showed, to offer when mapping
 * @returns the section
 */
function GroupsSection({ provider, change, running, failed, suggestions }: FormSectionProps & { suggestions: readonly string[] }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const name = provider.label;
  const discord = provider.type === "DISCORD";
  const { values, moved, set, settle, discard } = useKeptForm(formName(provider, "groups"), {
    claim: provider.groupsClaim ?? "",
    removeOnLoss: provider.removeOnLoss,
    adminOn: provider.administratorGroup !== null,
    adminGroup: provider.administratorGroup ?? "",
  });
  const { claim, removeOnLoss, adminOn, adminGroup } = values;
  const [asking, setAsking] = useState(false);
  const dirty = claim !== (provider.groupsClaim ?? "") || removeOnLoss !== provider.removeOnLoss
    || adminOn !== (provider.administratorGroup !== null) || (adminOn && adminGroup !== (provider.administratorGroup ?? ""));
  useUnsaved(t("groups.title"), dirty, discard);
  const newAdministrators = adminOn && adminGroup.trim() !== "" && adminGroup.trim() !== provider.administratorGroup;
  const store = (): void => {
    change("groups", {
      ...(discord ? {} : { groupsClaim: claim.trim() }),
      removeOnLoss,
      administratorGroup: adminOn ? adminGroup.trim() : "",
    }, t("groups.saved", { name }), () => settle(values));
  };
  const save = (event: FormEvent): void => {
    event.preventDefault();
    // Making a group administrators is the widest grant on the page, so it is confirmed on its own.
    if (newAdministrators) {
      setAsking(true);
    } else {
      store();
    }
  };
  return (
    <Section title={t("groups.title")} hint={t("groups.hint")}>
      <GroupMappings provider={provider} suggestions={suggestions} />
      <form className="flex max-w-xl flex-col gap-4 border-t border-border/70 pt-4" onSubmit={save} noValidate>
        {discord ? null : (
          <Field id={`${id}-claim`} moved={moved.claim} label={t("groups.claim")} hint={t("groups.claimHint", { default: "groups" })}>
            <Input id={`${id}-claim`} className="h-9 font-mono text-ui sm:max-w-64" spellCheck={false} autoComplete="off" placeholder="groups"
              value={claim} aria-describedby={`${id}-claim-hint`} onChange={(event) => set({ claim: event.target.value })} />
          </Field>
        )}
        <CheckField id={`${id}-loss`} checked={removeOnLoss} onChange={(removeOnLoss) => set({ removeOnLoss })} label={t("groups.removeOnLoss")} hint={t("groups.removeOnLossHint")} />
        <CheckField id={`${id}-admin`} checked={adminOn} onChange={(adminOn) => set({ adminOn })} label={t("groups.admin")} hint={t("groups.adminHint", { name })} />
        {adminOn ? (
          <div className="flex flex-col gap-3 ps-7">
            <p className="flex items-start gap-2 text-ui text-pretty text-state-outdated-text">
              <ShieldAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
              <span className="text-foreground">{t("groups.adminWarning", { name })}</span>
            </p>
            <Field id={`${id}-admin-group`} moved={moved.adminGroup} label={t("groups.adminGroup")}>
              <Input id={`${id}-admin-group`} className="h-9 text-ui sm:max-w-64" spellCheck={false} autoComplete="off" value={adminGroup}
                aria-describedby={`${id}-admin-group-hint`} onChange={(event) => set({ adminGroup: event.target.value })} />
            </Field>
            <SeenGroups groups={suggestions} value={adminGroup} onPick={(adminGroup) => set({ adminGroup })} />
            {adminGroup.trim() === "" ? <p id={`${id}-admin-group-hint`} className="text-caption text-muted-foreground">{t("groups.adminGroupNeeded")}</p> : null}
          </div>
        ) : null}
        <SaveRow label={t("groups.save")} running={running === "groups"} busy={running !== null} dirty={dirty}
          blocked={adminOn && adminGroup.trim() === "" ? t("groups.blocked") : null} failure={failed("groups")} />
      </form>
      <ConfirmDialog
        request={asking ? {
          title: t("groups.adminConfirmTitle", { group: adminGroup.trim() }),
          consequence: t("groups.adminWarning", { name }),
          confirmLabel: t("groups.adminConfirm"),
          destructive: true,
        } : null}
        onResolve={(confirmed) => {
          setAsking(false);
          if (confirmed) {
            store();
          }
        }}
      />
    </Section>
  );
}

/**
 * A checkbox with its label and a hint beneath.
 *
 * @param props - the id, whether it is checked, what changing does, the label and the hint
 * @returns the field
 */
function CheckField({ id, checked, onChange, label, hint }: { id: string; checked: boolean; onChange: (checked: boolean) => void; label: string; hint: string }): ReactElement {
  return (
    <div className="flex items-start gap-2.5">
      <Checkbox id={id} className="mt-0.5" checked={checked} aria-describedby={`${id}-hint`} onCheckedChange={onChange} />
      <div className="flex flex-col gap-0.5">
        <Label htmlFor={id} className="text-ui">{label}</Label>
        <p id={`${id}-hint`} className="text-caption text-pretty text-muted-foreground">{hint}</p>
      </div>
    </div>
  );
}

/**
 * "Second factor": whether the provider checks a second factor itself, or Parison asks for the person's own after
 * the provider's sign-in.
 *
 * @remarks
 * With the switch on, the server refuses a sign-in whose ID token shows no second factor (an `amr` or `acr` value
 * among the ones named here, or the usual ones); with it off, a sign-in through the provider is a first step like a
 * password. Discord never says whether it checked one, so its page explains that instead of offering the switch.
 *
 * @param props - the provider and the page's runner
 * @returns the section
 */
function SecondFactorSection({ provider, change, running, failed }: FormSectionProps): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const name = provider.label;
  const form = useKeptForm(formName(provider, "factor"), { checks: provider.checksSecondFactor, values: provider.secondFactorValues.join("\n") });
  const { checks, values } = form.values;
  const discord = provider.type === "DISCORD";
  const dirty = !discord && (checks !== provider.checksSecondFactor || values !== provider.secondFactorValues.join("\n"));
  useUnsaved(t("providerFactor.title"), dirty, form.discard);
  const save = (event: FormEvent): void => {
    event.preventDefault();
    change("factor", { checksSecondFactor: checks, secondFactorValues: linesOf(values) }, t("providerFactor.saved", { name }), () => form.settle(form.values));
  };
  return (
    <Section title={t("providerFactor.title")} hint={t("providerFactor.hint", { name })}>
      {discord ? (
        <p className="flex max-w-xl items-start gap-2 text-ui text-pretty text-text-secondary">
          <ShieldAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
          {t("providerFactor.discord")}
        </p>
      ) : (
        <form className="flex max-w-xl flex-col gap-4" onSubmit={save} noValidate>
          <CheckField id={`${id}-checks`} checked={checks} onChange={(checks) => form.set({ checks })} label={t("providerFactor.checks", { name })}
            hint={t(checks ? "providerFactor.checksOn" : "providerFactor.checksOff", { name })} />
          {checks ? (
            <Field id={`${id}-values`} moved={form.moved.values} label={t("providerFactor.values")} hint={t("providerFactor.valuesHint", { defaults: SECOND_FACTOR_DEFAULTS.join(", ") })}>
              <Textarea id={`${id}-values`} className="font-mono text-ui" spellCheck={false} rows={2} placeholder={SECOND_FACTOR_DEFAULTS[0]} value={values}
                aria-describedby={`${id}-values-hint`} onChange={(event) => form.set({ values: event.target.value })} />
            </Field>
          ) : null}
          <SaveRow label={t("providerFactor.save")} running={running === "factor"} busy={running !== null} dirty={dirty} failure={failed("factor")} />
        </form>
      )}
    </Section>
  );
}

/** The amr values the server accepts as a second factor when the administrator named none. */
const SECOND_FACTOR_DEFAULTS = ["mfa", "otp", "hwk", "swk", "fido", "sc"] as const;

/**
 * "Signing out": what happens at the provider when someone signs out here, and here when someone signs out there.
 *
 * @remarks
 * Signing out of the provider too needs the provider's sign-out address; without one the section says so instead of
 * offering a switch that cannot work. A provider that tells Parison about sign-outs there (back-channel logout) ends
 * the person's sessions here once its address is pasted into the provider; Discord tells nothing.
 *
 * @param props - the provider and the page's runner
 * @returns the section
 */
function SignOutSection({ provider, change, running, failed }: FormSectionProps): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const name = provider.label;
  const { values, set, settle, discard } = useKeptForm(formName(provider, "sign-out"), { logout: provider.providerLogout });
  const { logout } = values;
  const dirty = provider.providerLogoutAvailable && logout !== provider.providerLogout;
  useUnsaved(t("signOut.title"), dirty, discard);
  const save = (event: FormEvent): void => {
    event.preventDefault();
    change("sign-out", { providerLogout: logout }, t("signOut.saved", { name }), () => settle(values));
  };
  return (
    <Section title={t("signOut.title")} hint={t("signOut.hint", { name })}>
      <div className="flex max-w-xl flex-col gap-4">
        <p className="text-ui text-pretty text-text-secondary">
          {provider.addresses.backChannelLogoutUri === null && provider.type !== "DISCORD"
            ? t("signOut.backChannelNoAddress", { name })
            : provider.type === "DISCORD" ? t("signOut.backChannelDiscord") : t("signOut.backChannel", { name })}
        </p>
        {provider.providerLogoutAvailable ? (
          <form className="flex flex-col gap-4" onSubmit={save} noValidate>
            <CheckField id={`${id}-logout`} checked={logout} onChange={(logout) => set({ logout })} label={t("signOut.logout", { name })} hint={t("signOut.logoutHint")} />
            <SaveRow label={t("signOut.save")} running={running === "sign-out"} busy={running !== null} dirty={dirty} failure={failed("sign-out")} />
          </form>
        ) : (
          <p className="flex items-start gap-2 text-ui text-pretty text-text-secondary">
            <LogOut aria-hidden className="mt-0.5 size-4 shrink-0" />
            {t("signOut.unavailable", { name })}
          </p>
        )}
      </div>
    </Section>
  );
}

/**
 * "Button": its text and icon, with a preview of how it looks on the sign-in page.
 *
 * @param props - the provider and the page's runner
 * @returns the section
 */
function ButtonSection({ provider, change, running, failed }: FormSectionProps): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const { values, moved, set, settle, discard } = useKeptForm(formName(provider, "button"), { label: provider.label, icon: provider.icon });
  const { label, icon } = values;
  const dirty = label !== provider.label || icon !== provider.icon;
  useUnsaved(t("button.title"), dirty, discard);
  const save = (event: FormEvent): void => {
    event.preventDefault();
    change("button", { label: label.trim(), icon }, t("button.saved"), () => settle(values));
  };
  return (
    <Section title={t("button.title")} hint={t("button.hint")}>
      <form className="flex max-w-xl flex-col gap-4" onSubmit={save} noValidate>
        <Field id={`${id}-label`} moved={moved.label} label={t("newProvider.label")}>
          <Input id={`${id}-label`} className="h-9 text-ui" maxLength={60} value={label} onChange={(event) => set({ label: event.target.value })} />
        </Field>
        <div className="flex flex-col gap-1.5">
          <span id={`${id}-icon`} className="text-ui font-medium">{t("button.icon")}</span>
          <IconChoice labelledBy={`${id}-icon`} value={icon} onChange={(icon) => set({ icon })} />
        </div>
        <div className="flex flex-col gap-1.5">
          <span className="text-caption font-medium text-text-secondary">{t("button.preview")}</span>
          <div aria-hidden className={buttonVariants({ variant: "secondary", size: "lg", className: "pointer-events-none h-11 w-full max-w-[22rem] rounded-[12px]" })}>
            <ProviderIcon name={icon} className="size-4" />
            {t("providerSignIn.button", { name: label.trim() === "" ? provider.label : label.trim() })}
          </div>
        </div>
        <SaveRow label={t("button.save")} running={running === "button"} busy={running !== null} dirty={dirty}
          blocked={label.trim() === "" ? t("button.blocked") : null} failure={failed("button")} />
      </form>
    </Section>
  );
}

/**
 * The icons a button can have, as a row of choices of which one is chosen.
 *
 * @param props - the id of the label, the chosen name and what choosing does
 * @returns the group
 */
function IconChoice({ labelledBy, value, onChange }: { labelledBy: string; value: string; onChange: (value: string) => void }): ReactElement {
  const { t } = useTranslation();
  const focusable = (PROVIDER_ICON_NAMES as readonly string[]).includes(value) ? value : PROVIDER_ICON_NAMES[0];
  const move = (index: number, step: number): void => {
    const next = PROVIDER_ICON_NAMES[(index + step + PROVIDER_ICON_NAMES.length) % PROVIDER_ICON_NAMES.length] ?? PROVIDER_ICON_NAMES[0];
    onChange(next);
    document.getElementById(`${labelledBy}-${next}`)?.focus();
  };
  return (
    <div role="radiogroup" aria-labelledby={labelledBy} className="flex flex-wrap gap-1.5">
      {PROVIDER_ICON_NAMES.map((name, index) => {
        const selected = value === name;
        return (
          <button key={name} id={`${labelledBy}-${name}`} type="button" role="radio" aria-checked={selected} tabIndex={name === focusable ? 0 : -1}
            aria-label={t(`button.iconNames.${name}`)} title={t(`button.iconNames.${name}`)} onClick={() => onChange(name)}
            onKeyDown={(event) => {
              const step = event.key === "ArrowRight" || event.key === "ArrowDown" ? 1 : event.key === "ArrowLeft" || event.key === "ArrowUp" ? -1 : 0;
              if (step !== 0) {
                event.preventDefault();
                move(index, step);
              }
            }}
            className={`relative inline-flex size-10 items-center justify-center rounded-[10px] border outline-none transition-colors focus-visible:ring-2 focus-visible:ring-ring ${
              selected ? "border-primary bg-glass-selected text-foreground" : "border-foreground/15 text-text-secondary hover:bg-glass-hover"}`}>
            <ProviderIcon name={name} className="size-[18px]" />
            {selected ? <Check aria-hidden className="absolute -top-1.5 -right-1.5 size-4 rounded-full bg-primary p-0.5 text-primary-foreground" /> : null}
          </button>
        );
      })}
    </div>
  );
}

/**
 * "Connection": the machine ids Parison talks to the provider with, and the addresses to paste into the provider.
 *
 * @param props - the provider and the page's runner
 * @returns the section
 */
function ConnectionSection({ provider, change, running, failed, collided }: FormSectionProps & { collided: string | null }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const defaultIssuer = provider.type === "ENTRA" ? "https://login.microsoftonline.com" : provider.type === "DISCORD" ? "https://discord.com" : "";
  const { values: typed, moved, set, settle, discard } = useKeptForm(formName(provider, "connection"), {
    issuer: provider.issuer === defaultIssuer ? "" : provider.issuer,
    clientId: provider.clientId,
    tenant: provider.tenant ?? "",
    allowedTenants: provider.allowedTenants.join("\n"),
  });
  // A secret stays on the page only: it is never written to the browser's storage.
  const [clientSecret, setClientSecret] = useState("");
  // The version the provider had when the secret was first typed: a save that met a colleague's change elsewhere moved it.
  const [secretFrom, setSecretFrom] = useState<number | null>(null);
  const values: ConnectionValues = { ...typed, clientSecret };
  const setValues = ({ clientSecret: next, ...change }: ConnectionValues): void => {
    setClientSecret(next);
    setSecretFrom((from) => (next === "" ? null : (from ?? provider.version)));
    set(change);
  };
  const save = (event: FormEvent): void => {
    event.preventDefault();
    const issuer = values.issuer.trim();
    const secret = values.clientSecret.trim();
    change("connection", {
      issuer: issuer === "" && defaultIssuer !== "" ? defaultIssuer : issuer,
      clientId: values.clientId.trim(),
      ...(secret === "" ? {} : { clientSecret: secret }),
      ...(provider.type === "ENTRA" ? { tenant: values.tenant.trim(), allowedTenants: linesOf(values.allowedTenants) } : {}),
    }, t("connection.saved"), () => {
      settle(typed);
      setClientSecret((now) => (now === clientSecret ? "" : now));
      setSecretFrom((from) => (clientSecret === "" ? from : null));
    });
  };
  const missing = values.clientId.trim() === "" ? t("connection.blockedClientId")
    : provider.type === "OIDC" && values.issuer.trim() === "" ? t("connection.blockedIssuer")
      : provider.type === "ENTRA" && sharedTenant(values.tenant) && linesOf(values.allowedTenants).length === 0
        ? t("connection.blockedTenants") : null;
  const dirty = values.issuer !== (provider.issuer === defaultIssuer ? "" : provider.issuer) || values.clientId !== provider.clientId
    || values.clientSecret !== "" || values.tenant !== (provider.tenant ?? "") || values.allowedTenants !== provider.allowedTenants.join("\n");
  useUnsaved(t("connection.title"), dirty, discard);
  return (
    <Section title={t("connection.title")} hint={t("connection.hint")}>
      <form className="flex max-w-xl flex-col gap-4" onSubmit={save} noValidate>
        <ConnectionFields type={provider.type} id={`${id}-connection`} values={values} onChange={setValues} secretSet={provider.secretSet} moved={moved}
          secretMoved={clientSecret !== "" && (collided === "connection" || (collided !== null && secretFrom !== null && secretFrom !== provider.version))} />
        <SaveRow label={t("connection.save")} running={running === "connection"} busy={running !== null} dirty={dirty}
          blocked={missing} failure={failed("connection")} />
      </form>
      <div className="flex max-w-xl flex-col gap-3 border-t border-border/70 pt-4">
        <h3 className="text-ui font-semibold">{t("newProvider.addressesStep", { target: t(`newProvider.targets.${provider.type}`) })}</h3>
        <AddressList addresses={provider.addresses} type={provider.type} />
      </div>
    </Section>
  );
}

/**
 * Removing the provider: what is lost, confirmed in a dialog; the server refuses while someone signs in with it alone,
 * and says who.
 *
 * @param props - the provider, and the guard that asks the administrator to confirm who they are
 * @returns the section
 */
function RemoveSection({ provider, guard }: { provider: Provider; guard: Guard }): ReactElement {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const release = useReleaseUnsaved();
  const [asking, setAsking] = useState(false);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const name = provider.label;
  const remove = (): void => {
    setFailure(null);
    setRunning(true);
    guard(() => deleteProvider(provider.key)).then(() => {
      invalidate(providerKeys.all);
      invalidate(adminKeys.signIn);
      toastStore.show({ kind: "info", message: t("providerDetail.removed", { name }) });
      release();
      void navigate("/server/sign-in", { replace: true });
    }, (error: unknown) => {
      setFailure(shownFailure(error));
      setRunning(false);
    });
  };
  return (
    <section className="flex flex-col items-start gap-2 border-t border-border/70 pt-6">
      <Button variant="destructive-inline" className="-ms-3" aria-busy={running} disabled={running} onClick={() => setAsking(true)}>
        {t("providerDetail.remove")}
      </Button>
      <p className="text-caption text-pretty text-muted-foreground">{t("providerDetail.removeHint")}</p>
      {failure === null ? null : <ErrorMessage error={failure} />}
      <ConfirmDialog
        request={asking ? {
          title: t("providerDetail.removeTitle", { name }),
          consequence: t("providerDetail.removeText", { count: provider.connectedPeople }),
          confirmLabel: t("providerDetail.removeConfirm"),
          destructive: true,
        } : null}
        onResolve={(confirmed) => {
          setAsking(false);
          if (confirmed) {
            remove();
          }
        }}
      />
    </section>
  );
}
