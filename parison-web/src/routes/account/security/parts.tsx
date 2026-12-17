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
 * The pieces the sign-in card and the account page share for second factors: the code field, setting up an
 * authenticator app, the name of a new passkey, and the quiet line a canceled passkey leaves.
 *
 * @packageDocumentation
 */

import { Button, cn, ErrorMessage, Input, Label } from "@parison/ui";
import { Check, CircleSlash, ExternalLink, type LucideIcon } from "lucide-react";
import { useId, useRef, useState, type FormEvent, type KeyboardEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { TotpSetup } from "@/api/security";
import { CopyField } from "@/components/CopyField";
import { QrCode, qrCodeOf } from "@/components/QrCode";
import { deviceOf } from "@/lib/passkeys";

/** Where a field sits: on the sign-in card, with its larger fields, or on a place of the frame. */
export type FieldSize = "card" | "place";

/** The classes of a field of each size. */
const FIELD: Record<FieldSize, string> = {
  card: "h-11 rounded-[12px] bg-background/45 px-3.5",
  place: "h-9 text-ui",
};

/**
 * Groups a Base32 key in fours, the way people read and type it.
 *
 * @example
 * ```ts
 * groupKey("JBSWY3DPEHPK3PXP"); // "JBSW Y3DP EHPK 3PXP"
 * ```
 *
 * @param key - the key without spaces
 * @returns the key in groups of four, separated by spaces
 */
export function groupKey(key: string): string {
  return (key.match(/.{1,4}/g) ?? []).join(" ");
}

/**
 * Keeps the digits of a typed or pasted code, at most six.
 *
 * @param typed - what the person typed
 * @returns the digits
 */
export function codeDigits(typed: string): string {
  return typed.replace(/\D/g, "").slice(0, 6);
}

/**
 * The properties of {@link CodeField}.
 */
export interface CodeFieldProps {
  /** The field's id. */
  readonly id: string;
  /** The label, already translated. */
  readonly label: string;
  /** The value. */
  readonly value: string;
  /** Called with the new value: only digits for an authenticator code. */
  readonly onChange: (value: string) => void;
  /** `totp` for the six digits of an authenticator app, `recovery` for a recovery code. */
  readonly kind: "totp" | "recovery";
  /** Where the field sits. */
  readonly size: FieldSize;
  /** A sentence beneath the field, already translated. */
  readonly hint?: string;
  /** Whether the field takes the focus when it appears. */
  readonly autoFocus?: boolean;
}

/**
 * The field a person types a code into: the six digits of an authenticator app, which phones offer to fill in from
 * a message, or a recovery code.
 *
 * @param props - the field, its kind and its size
 * @returns the field
 */
export function CodeField({ id, label, value, onChange, kind, size, hint, autoFocus = false }: CodeFieldProps): ReactElement {
  const totp = kind === "totp";
  return (
    <div className="flex flex-col gap-2">
      <Label htmlFor={id} className={size === "card" ? "text-[0.8125rem] text-foreground" : "text-ui font-medium"}>{label}</Label>
      <Input
        id={id}
        name={id}
        className={cn(FIELD[size], "font-mono tracking-[0.12em]", totp && "figures", totp && size === "place" && "max-w-48")}
        inputMode={totp ? "numeric" : "text"}
        autoComplete={totp ? "one-time-code" : "off"}
        autoCapitalize="characters"
        spellCheck={false}
        autoFocus={autoFocus}
        aria-describedby={hint === undefined ? undefined : `${id}-hint`}
        value={value}
        onChange={(event) => onChange(totp ? codeDigits(event.target.value) : event.target.value)}
      />
      {hint === undefined ? null : <p id={`${id}-hint`} className="text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{hint}</p>}
    </div>
  );
}

/**
 * The name a new passkey is offered, such as "Chrome on Windows", from the browser it is made in.
 *
 * @param userAgent - the browser's user agent text
 * @param combine - joins a browser and a system in the interface language
 * @returns the name, or an empty text when the browser does not say
 */
export function suggestedPasskeyLabel(userAgent: string, combine: (browser: string, system: string) => string): string {
  const { browser, system } = deviceOf(userAgent);
  if (browser !== null && system !== null) {
    return combine(browser, system);
  }
  return browser ?? system ?? "";
}

/**
 * Returns the state of a new passkey's name, starting with the suggestion for this browser.
 *
 * @returns the name and how to change it
 */
export function usePasskeyLabel(): [string, (label: string) => void] {
  const { t } = useTranslation();
  return useState(() => suggestedPasskeyLabel(navigator.userAgent, (browser, system) => t("factors.deviceLabel", { browser, system })));
}

/**
 * The field for the name of a new passkey.
 *
 * @param props - the field's id, the value, how to change it, where it sits, and whether it takes the focus when it
 *   appears
 * @returns the field
 */
export function PasskeyLabelField({ id, value, onChange, size, autoFocus = false }: {
  id: string;
  value: string;
  onChange: (value: string) => void;
  size: FieldSize;
  autoFocus?: boolean;
}): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="flex flex-col gap-2">
      <Label htmlFor={id} className={size === "card" ? "text-[0.8125rem] text-foreground" : "text-ui font-medium"}>{t("factors.passkeyName")}</Label>
      <Input id={id} name={id} className={FIELD[size]} autoComplete="off" maxLength={64} placeholder={t("factors.passkeyNamePlaceholder")}
        autoFocus={autoFocus} aria-describedby={`${id}-hint`} value={value} onChange={(event) => onChange(event.target.value)} />
      <p id={`${id}-hint`} className="text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{t("factors.passkeyNameHint")}</p>
    </div>
  );
}

/**
 * The quiet line a canceled passkey leaves: nothing went wrong, nothing changed.
 *
 * @param props - the sentence
 * @returns the line, a status for screen readers
 */
export function QuietNote({ children }: { children: string }): ReactElement {
  return (
    <p role="status" className="flex items-start gap-2 text-[0.8125rem] leading-5 text-pretty text-text-secondary">
      <CircleSlash aria-hidden className="mt-0.5 size-4 shrink-0" />
      {children}
    </p>
  );
}

/**
 * The heading of a step of a setup: a second level on the sign-in card, whose title is the first; a third level on a
 * place, under the section's heading.
 *
 * @param props - whether it sits on the card, and the words
 * @returns the heading
 */
function StepHeading({ card, children }: { card: boolean; children: string }): ReactElement {
  return card
    ? <h2 className="text-sm leading-5 font-semibold">{children}</h2>
    : <h3 className="text-ui font-semibold">{children}</h3>;
}

/** One choice of a {@link ChoiceCards} group. */
export interface Choice<T extends string> {
  /** What choosing it yields. */
  readonly value: T;
  /** Its icon, if any. */
  readonly icon?: LucideIcon;
  /** Its name. */
  readonly name: string;
  /** A sentence on what it means, if any. */
  readonly text?: string;
}

/**
 * A group of choices as cards, of which one is chosen: a radio group, with the arrow keys moving between the cards
 * and the chosen card in the selection color with a check.
 *
 * @param props - the group's name, the choices, the chosen value and what choosing does
 * @returns the group
 */
export function ChoiceCards<T extends string>({ label, choices, value, onChange }: {
  label: string;
  choices: readonly Choice<T>[];
  value: T | null;
  onChange: (value: T) => void;
}): ReactElement {
  const group = useRef<HTMLDivElement>(null);
  const move = (event: KeyboardEvent, index: number): void => {
    const step = event.key === "ArrowDown" || event.key === "ArrowRight" ? 1 : event.key === "ArrowUp" || event.key === "ArrowLeft" ? -1 : 0;
    if (step === 0) {
      return;
    }
    event.preventDefault();
    const next = (index + step + choices.length) % choices.length;
    const choice = choices[next];
    if (choice !== undefined) {
      onChange(choice.value);
      group.current?.querySelectorAll<HTMLElement>("[role=radio]")[next]?.focus();
    }
  };
  const focusable = value ?? choices[0]?.value;
  return (
    <div ref={group} role="radiogroup" aria-label={label} className="flex flex-col gap-2">
      {choices.map(({ value: candidate, icon: Icon, name, text }, index) => {
        const selected = value === candidate;
        return (
          <button key={candidate} type="button" role="radio" aria-checked={selected} tabIndex={candidate === focusable ? 0 : -1}
            onClick={() => onChange(candidate)} onKeyDown={(event) => move(event, index)}
            className={cn(
              "flex items-start gap-3 rounded-[12px] border px-3.5 py-3 text-start outline-none transition-colors focus-visible:ring-2 focus-visible:ring-ring",
              selected ? "border-primary bg-glass-selected" : "border-foreground/15 hover:bg-glass-hover",
            )}>
            {Icon === undefined ? null : <Icon aria-hidden className="mt-0.5 size-5 shrink-0 text-text-secondary" />}
            <span className="flex min-w-0 flex-1 flex-col gap-0.5">
              <span className="text-sm font-medium">{name}</span>
              {text === undefined ? null : <span className="text-[0.8125rem] leading-5 text-pretty text-muted-foreground">{text}</span>}
            </span>
            {selected ? <Check aria-hidden className="mt-0.5 size-4 shrink-0 text-accent-text" /> : null}
          </button>
        );
      })}
    </div>
  );
}

/**
 * The properties of {@link TotpEnrollment}.
 */
export interface TotpEnrollmentProps {
  /** The secret the server made. */
  readonly setup: TotpSetup;
  /** Turns the app on with the code it shows; a rejection is shown under the field. */
  readonly onConfirm: (code: string) => Promise<void>;
  /** The words of the button that turns it on. */
  readonly submitLabel: string;
  /** Where the form sits. */
  readonly size: FieldSize;
  /** Stops setting it up; without it there is no cancel button. */
  readonly onCancel?: () => void;
  /**
   * Whether the code field takes the focus when the form appears, as when it opens inside a page after a click.
   *
   * @defaultValue false
   */
  readonly autoFocus?: boolean;
}

/**
 * Sets up an authenticator app in two steps: scan the code (or type the key, or open the link on the phone itself),
 * then type the six digits the app shows.
 *
 * @remarks
 * Nothing is turned on until the code is accepted, so a person who scans and walks away leaves no half-made factor
 * behind. The key is shown in groups of four and copied without the spaces.
 *
 * @param props - the secret, what confirming does and the words of its button
 * @returns the form
 */
export function TotpEnrollment({ setup, onConfirm, submitLabel, size, onCancel, autoFocus = false }: TotpEnrollmentProps): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [code, setCode] = useState("");
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const submit = (event: FormEvent): void => {
    event.preventDefault();
    setFailure(null);
    setRunning(true);
    onConfirm(code).catch((reason: unknown) => setFailure(reason)).finally(() => setRunning(false));
  };
  const card = size === "card";
  // A secret link too long for a QR code leaves the key and the link, which carry the same secret.
  const drawable = qrCodeOf(setup.uri) !== null;
  return (
    <form className="flex flex-col gap-5" onSubmit={submit} noValidate>
      <div className="flex flex-col gap-3">
        <StepHeading card={card}>{drawable ? t("factors.scanStep") : t("factors.typeStep")}</StepHeading>
        <div className={cn("flex flex-col gap-4", !card && "sm:flex-row sm:items-start")}>
          {drawable ? <QrCode text={setup.uri} label={t("factors.qrLabel")} className={card ? "self-center" : undefined} /> : null}
          <div className="flex min-w-0 flex-1 flex-col gap-3">
            <CopyField label={drawable ? t("factors.keyLabel") : t("factors.keyOnlyLabel")} text={setup.secret} shown={groupKey(setup.secret)}
              copyLabel={t("factors.keyCopy")} copiedLabel={t("factors.keyCopied")} bare={card} />
            <a href={setup.uri} className="inline-flex items-center gap-1.5 self-start rounded-md text-ui font-medium text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
              <ExternalLink aria-hidden className="size-3.5" />
              {t("factors.openInApp")}
            </a>
          </div>
        </div>
      </div>
      <div className="flex flex-col gap-3">
        <StepHeading card={card}>{t("factors.codeStep")}</StepHeading>
        <CodeField id={`${id}-code`} label={t("factors.code")} value={code} onChange={setCode} kind="totp" size={size} autoFocus={autoFocus} />
        {failure === null ? null : <ErrorMessage error={failure} />}
        <div className={cn("flex flex-wrap gap-2", card && "flex-col")}>
          <Button type="submit" size={card ? "lg" : "default"} className={card ? "h-11 w-full rounded-[12px] font-semibold" : undefined}
            aria-busy={running} disabled={running || code.length !== 6}>
            {submitLabel}
          </Button>
          {onCancel === undefined ? null : <Button type="button" variant="tertiary" onClick={onCancel}>{t("common.cancel")}</Button>}
        </div>
      </div>
    </form>
  );
}
