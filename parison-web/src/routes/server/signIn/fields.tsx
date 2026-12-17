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
 * The pieces the Sign-in place and the setup of a provider share: a labeled field, the addresses to paste into a
 * provider, the connection fields of each kind of provider, and reading lists typed one per line.
 *
 * @packageDocumentation
 */

import { buttonVariants, Input, Label, Textarea } from "@parison/ui";
import { Building2, Gamepad2, KeyRound, TriangleAlert, UsersRound, type LucideIcon } from "lucide-react";
import { useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import type { ProviderAddresses, ProviderType } from "@/api/providers";
import { CopyField } from "@/components/CopyField";
import type { FieldValue } from "@/routes/server/signIn/keptForm";

/** The icon that stands for each kind of provider in the setup's choice. */
export const TYPE_ICONS: Readonly<Record<ProviderType, LucideIcon>> = {
  OIDC: KeyRound,
  ENTRA: Building2,
  DISCORD: Gamepad2,
};

/**
 * Reads a list typed one value per line, or separated by commas: trimmed, without empty entries or repeats.
 *
 * @example
 * ```ts
 * linesOf("studio.example\n, art.example\n\nstudio.example"); // ["studio.example", "art.example"]
 * ```
 *
 * @param text - what was typed
 * @returns the values in the order typed
 */
export function linesOf(text: string): string[] {
  return [...new Set(text.split(/[\n,]/).map((line) => line.trim()).filter((line) => line !== ""))];
}

/**
 * A labeled field with a hint beneath it.
 *
 * @param props - the field's id, label, hint and control
 * @returns the field
 */
export function Field({ id, label, hint, moved, changed = false, children }: { id: string; label: string; hint?: ReactNode; moved?: FieldValue; changed?: boolean; children: ReactNode }): ReactElement {
  const { t } = useTranslation();
  const shown = moved === undefined ? null : typeof moved === "boolean" ? t(moved ? "providerDetail.movedOn" : "providerDetail.movedOff") : (Array.isArray(moved) ? moved.join(", ") : String(moved).trim().replace(/\s*\n\s*/g, ", ")) || t("providerDetail.movedNone");
  const warning = changed ? t("providerDetail.movedSecret") : shown === null ? null : t("providerDetail.moved", { value: shown });
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <Label htmlFor={id} className="text-ui font-medium">{label}</Label>
      {children}
      {warning === null ? null : <p id={`${id}-moved`} role="status" className="flex items-start gap-2 text-caption text-pretty text-state-outdated-text"><TriangleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" />{warning}</p>}
      {hint === undefined ? null : <p id={`${id}-hint`} className="text-caption text-pretty text-muted-foreground">{hint}</p>}
    </div>
  );
}

/**
 * A heading of a step of a sequence, with its number: the order is the information, so it is shown.
 *
 * @param props - the number, the heading's id and its words
 * @returns the heading
 */
export function StepHeading({ number, id, children }: { number: number; id?: string; children: string }): ReactElement {
  return (
    <h2 id={id} className="flex items-center gap-2.5 text-heading">
      <span aria-hidden className="figures inline-flex size-6 shrink-0 items-center justify-center rounded-full bg-foreground/[0.08] text-caption font-semibold text-text-secondary">
        {number}
      </span>
      {children}
    </h2>
  );
}

/**
 * The addresses to paste into a provider, each with a copy button and where it goes there; or, while the server's
 * public address is not set, why there are none and the way to Server settings.
 *
 * @param props - the addresses and the kind of provider
 * @returns the list
 */
export function AddressList({ addresses, type }: { addresses: ProviderAddresses; type: ProviderType }): ReactElement {
  const { t } = useTranslation();
  if (addresses.redirectUri === null) {
    return (
      <div className="flex flex-col items-start gap-2">
        <p className="flex items-start gap-2 text-ui text-pretty text-state-outdated-text">
          <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
          {t("addresses.noPublicUrl")}
        </p>
        <Link to="/server/settings" className={buttonVariants({ variant: "secondary", size: "sm" })}>{t("addresses.toSettings")}</Link>
      </div>
    );
  }
  const shown: { label: string; hint: string; value: string }[] = [
    { label: t("addresses.redirect"), hint: t(`addresses.redirectHint.${type}`), value: addresses.redirectUri },
  ];
  if (addresses.backChannelLogoutUri !== null) {
    shown.push({ label: t("addresses.backChannel"), hint: t("addresses.backChannelHint"), value: addresses.backChannelLogoutUri });
  }
  if (addresses.signOutReturnUri !== null && type !== "DISCORD") {
    shown.push({ label: t("addresses.signOutReturn"), hint: t("addresses.signOutReturnHint"), value: addresses.signOutReturnUri });
  }
  return (
    <ul className="flex flex-col gap-4">
      {shown.map((address) => (
        <li key={address.label} className="flex flex-col gap-1">
          <CopyField label={address.label} text={address.value} copyLabel={t("addresses.copy")} copiedLabel={t("addresses.copied")} />
          <p className="text-caption text-pretty text-muted-foreground">{address.hint}</p>
        </li>
      ))}
    </ul>
  );
}

/**
 * The groups the last test sign-in showed, as buttons that put one into a field, so a group is picked rather than
 * typed again.
 *
 * @param props - the groups, the field's current value and what picking does
 * @returns the buttons, or nothing without groups
 */
export function SeenGroups({ groups, value, onPick }: { groups: readonly string[]; value: string; onPick: (group: string) => void }): ReactElement | null {
  const { t } = useTranslation();
  if (groups.length === 0) {
    return null;
  }
  return (
    <div className="flex flex-wrap items-center gap-1.5">
      <span className="text-caption text-muted-foreground">{t("groups.seen")}</span>
      {groups.map((group) => (
        <button key={group} type="button" aria-pressed={value === group} onClick={() => onPick(group)}
          className="inline-flex h-7 items-center gap-1.5 rounded-[7px] border border-foreground/15 bg-foreground/[0.06] px-2 text-caption font-medium outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring aria-pressed:border-primary aria-pressed:bg-glass-selected">
          <UsersRound aria-hidden className="size-3.5 text-text-secondary" />
          {group}
        </button>
      ))}
    </div>
  );
}

/** The values of the connection form, as typed. */
export interface ConnectionValues {
  /** The issuer, authority or base address. */
  readonly issuer: string;
  /** The client id. */
  readonly clientId: string;
  /** The client secret; empty keeps a stored one. */
  readonly clientSecret: string;
  /** Entra ID: the tenant. */
  readonly tenant: string;
  /** Entra ID: the allowed tenant ids, one per line. */
  readonly allowedTenants: string;
}

/** The values of an empty connection form. */
export const NO_CONNECTION: ConnectionValues = { issuer: "", clientId: "", clientSecret: "", tenant: "", allowedTenants: "" };

/** The tenants of Entra ID that let in people of several organizations. */
const SHARED_TENANTS = ["organizations", "common"];

/**
 * Tells whether an Entra ID tenant lets in people of several organizations, so it needs a list of allowed tenants.
 *
 * @param tenant - the tenant as typed
 * @returns whether it is `organizations` or `common`
 */
export function sharedTenant(tenant: string): boolean {
  return SHARED_TENANTS.includes(tenant.trim().toLowerCase());
}

/**
 * The fields of a provider's connection for its kind: the issuer of OpenID Connect; the tenant, its allowed tenants
 * and an optional other sign-in address of Entra ID; an optional other address of Discord; and the client id and
 * secret of all three.
 *
 * @param props - the kind, the values, how to change them, the field ids' prefix, and whether a secret is stored
 * @returns the fields
 */
export function ConnectionFields({ type, values, onChange, id, secretSet = false, moved, secretMoved = false }: {
  type: ProviderType;
  values: ConnectionValues;
  onChange: (values: ConnectionValues) => void;
  id: string;
  secretSet?: boolean;
  /** Fields whose stored value someone else changed since the person typed, with what is stored now. */
  moved?: Partial<ConnectionValues>;
  /** Whether someone else saved the connection meanwhile, so the secret may differ too. */
  secretMoved?: boolean;
}): ReactElement {
  const { t } = useTranslation();
  const set = (field: keyof ConnectionValues) => (value: string): void => onChange({ ...values, [field]: value });
  const machine = "h-9 font-mono text-ui";
  // Opened at first when another address is stored; afterwards the person opens and closes it.
  const [otherOpen] = useState(values.issuer !== "");
  const otherAddress = (
    <details open={otherOpen}>
      <summary className="w-fit cursor-pointer rounded-md text-ui font-medium text-accent-text outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
        {t("connection.otherAddress")}
      </summary>
      <div className="mt-3">
        <Field id={`${id}-issuer`} moved={moved?.issuer} label={type === "ENTRA" ? t("connection.authority") : t("connection.base")}
          hint={type === "ENTRA" ? t("connection.authorityHint") : t("connection.baseHint")}>
          <Input id={`${id}-issuer`} type="url" className={machine} spellCheck={false} autoComplete="off" value={values.issuer}
            aria-describedby={`${id}-issuer-hint`} onChange={(event) => set("issuer")(event.target.value)} />
        </Field>
      </div>
    </details>
  );
  return (
    <div className="flex flex-col gap-4">
      {type === "OIDC" ? (
        <Field id={`${id}-issuer`} moved={moved?.issuer} label={t("connection.issuer")} hint={t("connection.issuerHint")}>
          <Input id={`${id}-issuer`} type="url" className={machine} spellCheck={false} autoComplete="off" required
            placeholder="https://id.example.com/realms/studio" value={values.issuer} aria-describedby={`${id}-issuer-hint`}
            onChange={(event) => set("issuer")(event.target.value)} />
        </Field>
      ) : null}
      {type === "ENTRA" ? (
        <>
          <Field id={`${id}-tenant`} moved={moved?.tenant} label={t("connection.tenant")} hint={t("connection.tenantHint")}>
            <Input id={`${id}-tenant`} className={machine} spellCheck={false} autoComplete="off" value={values.tenant}
              placeholder="contoso.onmicrosoft.com" aria-describedby={`${id}-tenant-hint`} onChange={(event) => set("tenant")(event.target.value)} />
          </Field>
          {sharedTenant(values.tenant) || values.allowedTenants !== "" ? (
            <Field id={`${id}-tenants`} moved={moved?.allowedTenants} label={t("connection.allowedTenants")} hint={t("connection.allowedTenantsHint")}>
              <Textarea id={`${id}-tenants`} className="font-mono text-ui" spellCheck={false} rows={2} value={values.allowedTenants}
                aria-describedby={`${id}-tenants-hint`} onChange={(event) => set("allowedTenants")(event.target.value)} />
            </Field>
          ) : null}
        </>
      ) : null}
      <div className="grid gap-4 sm:grid-cols-2">
        <Field id={`${id}-client`} moved={moved?.clientId} label={t("connection.clientId")} hint={t("connection.clientIdHint")}>
          <Input id={`${id}-client`} className={machine} spellCheck={false} autoComplete="off" required value={values.clientId}
            aria-describedby={`${id}-client-hint`} onChange={(event) => set("clientId")(event.target.value)} />
        </Field>
        <Field id={`${id}-secret`} changed={secretMoved} label={t("connection.secret")} hint={secretSet ? t("connection.secretStored") : t(`connection.secretHint.${type}`)}>
          <Input id={`${id}-secret`} type="password" className={machine} autoComplete="new-password" value={values.clientSecret}
            placeholder={secretSet ? "••••••••" : undefined} aria-describedby={`${id}-secret-hint`}
            onChange={(event) => set("clientSecret")(event.target.value)} />
        </Field>
      </div>
      {type === "OIDC" ? null : otherAddress}
    </div>
  );
}
