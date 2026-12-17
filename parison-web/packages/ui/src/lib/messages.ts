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
 * The kit's own strings, in English, German and Japanese, under the namespace `parison.ui`.
 *
 * @remarks
 * Internal to the kit: its components translate through {@link useUiT}. The catalogs are registered with the host
 * under {@link UI_NAMESPACE}, like a module's strings; until the host has them, and wherever a kit component renders
 * without a host at all (a module's isolated test, a page outside the shell), the kit translates them itself in the
 * language of the page, so a component never shows a raw key and never fails for want of a host.
 *
 * @packageDocumentation
 */

import { defineMessages, type MessageCatalogs, type MessageValues, type Messages, type Translate } from "@parison/module-sdk";
import { useMemo, useSyncExternalStore } from "react";

/** The namespace the kit's strings are registered under. */
export const UI_NAMESPACE = "parison.ui";

/**
 * The English catalog, the reference for every other language.
 *
 * @remarks
 * Flat keys, no plural families: the kit's strings are short labels and sentences without counts.
 */
const EN = {
  loading: "Loading…",
  retry: "Try again",
  unreachable: "The Parison server cannot be reached. Check that it is running, then try again.",
  failed: "Something went wrong. Try again; if it keeps happening, reload the page.",
  failedStatus: "The server could not do this (HTTP {{status}}). Try again in a moment.",
  cancel: "Cancel",
  close: "Close",
  dismiss: "Dismiss",
  notification: "Notification",
  notifications: "Notifications ({{hotkey}})",
  toastAction: "Press {{hotkey}} to reach “{{label}}”.",
  noMatches: "No matches",
  useTyped: "Use “{{text}}”",
  showChoices: "Show the choices",
  stateMissing: "Missing",
  stateInProgress: "In progress",
  stateAttention: "Needs attention",
  stateDraft: "Draft",
  stateReview: "Needs review",
  stateOutdated: "Outdated",
  stateProblem: "Problem",
  stateDone: "Done",
  stateApproved: "Approved",
  stateCount: "{{state}}: {{count}}",
  progressSummary: "{{total}} in all: {{parts}}",
  progressEmpty: "Nothing here yet",
  documentAtTop: "at the top",
  documentPlace: "{{name}} ({{place}})",
  entryBySomeone: "Someone deleted this while you were working on it.",
  entryRemoved: "{{person}} deleted this while you were working on it.",
  entryRemovedHint: "Your text stays here and goes on taking what you type. Nothing of it is saved until you choose.",
  entryKeep: "Keep it with my text",
  entryLetGo: "Leave it deleted",
  entryReturnedBySomeone: "Someone saved this too, in another version. You see yours here.",
  entryReturned: "{{person}} saved this too, in another version. You see yours here.",
  entryReturnedHint: "Your version goes on taking what you type. If you keep it, it replaces the other one. Nothing of it is saved until you choose.",
  entryKeepMine: "Keep mine",
  entryTake: "Take {{person}}’s",
  entryTakeSomeone: "Take theirs",
  graphZoomIn: "Zoom in",
  graphZoomOut: "Zoom out",
  graphFit: "Show everything",
  graphFold: "Fold “{{name}}”",
  graphUnfold: "Unfold “{{name}}”",
  graphBack: "goes back",
  graphInView: "{{shown}} of {{count}} in view",
  graphGoTo: "Go to “{{name}}”",
  graphEmpty: "Nothing to show yet.",
} as const;

/** The shape of the kit's catalog. */
export type UiCatalog = typeof EN;

/** A key of the kit's catalog. */
export type UiKey = keyof UiCatalog;

/** Translates a key of the kit's catalog into the interface language. */
export type UiTranslate = (key: UiKey, values?: MessageValues) => string;

/**
 * The kit's catalogs per language; German and Japanese are complete, which the compiler checks.
 */
export const UI_CATALOGS = {
  en: EN,
  de: {
    loading: "Wird geladen …",
    retry: "Erneut versuchen",
    unreachable: "Der Parison-Server ist nicht erreichbar. Prüfe, ob er läuft, und versuche es dann erneut.",
    failed: "Etwas ist schiefgegangen. Versuche es erneut; wenn es wieder passiert, lade die Seite neu.",
    failedStatus: "Der Server konnte das nicht ausführen (HTTP {{status}}). Versuche es gleich noch einmal.",
    cancel: "Abbrechen",
    close: "Schließen",
    dismiss: "Ausblenden",
    notification: "Benachrichtigung",
    notifications: "Benachrichtigungen ({{hotkey}})",
    toastAction: "Mit {{hotkey}} erreichst du „{{label}}“.",
    noMatches: "Keine Treffer",
    useTyped: "„{{text}}“ verwenden",
    showChoices: "Auswahl anzeigen",
    stateMissing: "Fehlt",
    stateInProgress: "In Arbeit",
    stateAttention: "Braucht Aufmerksamkeit",
    stateDraft: "Entwurf",
    stateReview: "Zu prüfen",
    stateOutdated: "Veraltet",
    stateProblem: "Problem",
    stateDone: "Fertig",
    stateApproved: "Freigegeben",
    stateCount: "{{state}}: {{count}}",
    progressSummary: "{{total}} insgesamt: {{parts}}",
    progressEmpty: "Noch nichts vorhanden",
    documentAtTop: "oberste Ebene",
    documentPlace: "{{name}} ({{place}})",
    entryBySomeone: "Jemand hat das gelöscht, während du daran gearbeitet hast.",
    entryRemoved: "{{person}} hat das gelöscht, während du daran gearbeitet hast.",
    entryRemovedHint: "Dein Text bleibt hier stehen, und du kannst weiterschreiben. Gespeichert wird er erst, wenn du dich entscheidest.",
    entryKeep: "Mit meinem Text behalten",
    entryLetGo: "Gelöscht lassen",
    entryReturnedBySomeone: "Jemand hat das auch gespeichert, in einer anderen Version. Du siehst hier deine.",
    entryReturned: "{{person}} hat das auch gespeichert, in einer anderen Version. Du siehst hier deine.",
    entryReturnedHint: "In deiner Version kannst du weiterschreiben. Behältst du sie, ersetzt sie die andere. Gespeichert wird sie erst, wenn du dich entscheidest.",
    entryKeepMine: "Meins behalten",
    entryTake: "Das von {{person}} nehmen",
    entryTakeSomeone: "Das andere nehmen",
    graphZoomIn: "Vergrößern",
    graphZoomOut: "Verkleinern",
    graphFit: "Alles zeigen",
    graphFold: "„{{name}}“ zuklappen",
    graphUnfold: "„{{name}}“ aufklappen",
    graphBack: "geht zurück",
    graphInView: "{{shown}} von {{count}} im Bild",
    graphGoTo: "Zu „{{name}}“ gehen",
    graphEmpty: "Noch nichts zu zeigen.",
  },
  ja: {
    loading: "読み込み中…",
    retry: "再試行",
    unreachable: "Parison サーバーに接続できません。サーバーが起動しているか確認してから、もう一度お試しください。",
    failed: "問題が発生しました。もう一度お試しください。繰り返し発生する場合は、ページを再読み込みしてください。",
    failedStatus: "サーバーがこの操作を実行できませんでした（HTTP {{status}}）。しばらくしてからもう一度お試しください。",
    cancel: "キャンセル",
    close: "閉じる",
    dismiss: "通知を閉じる",
    notification: "通知",
    notifications: "通知（{{hotkey}}）",
    toastAction: "{{hotkey}} キーで「{{label}}」に移動できます。",
    noMatches: "一致する項目がありません",
    useTyped: "「{{text}}」を使用",
    showChoices: "候補を表示",
    stateMissing: "未入力",
    stateInProgress: "作業中",
    stateAttention: "要確認",
    stateDraft: "下書き",
    stateReview: "要レビュー",
    stateOutdated: "要更新",
    stateProblem: "問題あり",
    stateDone: "完了",
    stateApproved: "承認済み",
    stateCount: "{{state}}：{{count}}",
    progressSummary: "全 {{total}} 件：{{parts}}",
    progressEmpty: "まだ項目がありません",
    documentAtTop: "最上位",
    documentPlace: "{{name}}（{{place}}）",
    entryBySomeone: "入力中に誰かがここを削除しました。",
    entryRemoved: "入力中に{{person}}さんがここを削除しました。",
    entryRemovedHint: "あなたの文章はここに残り、続けて入力できます。どちらかを選ぶまで保存されません。",
    entryKeep: "自分の文章で残す",
    entryLetGo: "削除のままにする",
    entryReturnedBySomeone: "ここは他の人も別の内容で保存しました。表示されているのはあなたの版です。",
    entryReturned: "ここは{{person}}さんも別の内容で保存しました。表示されているのはあなたの版です。",
    entryReturnedHint: "あなたの版には続けて入力できます。自分の版にすると、相手の版と置き換わります。どちらかを選ぶまで保存されません。",
    entryKeepMine: "自分の版にする",
    entryTake: "{{person}}さんの版にする",
    entryTakeSomeone: "相手の版にする",
    graphZoomIn: "拡大",
    graphZoomOut: "縮小",
    graphFit: "全体を表示",
    graphFold: "「{{name}}」を折りたたむ",
    graphUnfold: "「{{name}}」を開く",
    graphBack: "戻る",
    graphInView: "{{count}}件中{{shown}}件が表示中",
    graphGoTo: "「{{name}}」へ移動",
    graphEmpty: "まだ表示するものがありません。",
  },
} as const satisfies MessageCatalogs<UiCatalog>;

/** The kit's strings as the SDK defines them, created on first use. */
let messages: Messages<UiCatalog> | null = null;

/**
 * Returns the kit's strings as the SDK defines them, defining them on the first call.
 *
 * @remarks
 * Defined lazily rather than at import, so that importing the kit has no side effect and cannot fail.
 *
 * @returns the strings, with their `useT` hook
 */
export function uiMessages(): Messages<UiCatalog> {
  messages ??= defineMessages<UiCatalog>(UI_CATALOGS, { namespace: UI_NAMESPACE });
  return messages;
}

/**
 * Fills the `{{name}}` placeholders of a text; a placeholder without a value stays as it is.
 *
 * @param text - the text
 * @param values - the values by placeholder name
 * @returns the text with the values filled in
 */
function interpolate(text: string, values: MessageValues | undefined): string {
  return text.replace(/\{\{(\w+)\}\}/g, (placeholder: string, name: string) => {
    const value = values?.[name];
    return value === undefined ? placeholder : String(value);
  });
}

/**
 * Translates a key from the kit's own catalogs: the language itself, else its primary subtag, else English.
 *
 * @param key - the key
 * @param values - the values to fill in
 * @param language - the language tag, for example `de` or `ja-JP`
 * @returns the text
 */
export function translateLocally(key: UiKey, values: MessageValues | undefined, language: string): string {
  const catalogs: Readonly<Record<string, UiCatalogTexts>> = UI_CATALOGS;
  const catalog = catalogs[language] ?? catalogs[language.split("-")[0] ?? ""] ?? EN;
  return interpolate(catalog[key], values);
}

/** A catalog of the kit with any texts. */
type UiCatalogTexts = { readonly [K in UiKey]: string };

/**
 * Returns the kit's strings as the SDK defines them, or `null` where the SDK cannot define them.
 *
 * @remarks
 * The catalogs are fixed and their completeness is checked by the compiler and the kit's tests, so a failure here
 * means the SDK in the page cannot define strings at all; the kit then translates from its own catalogs. The result
 * is the same on every call, so the hooks that follow are called the same way on every render.
 *
 * @returns the strings, or `null`
 */
function definedMessages(): Messages<UiCatalog> | null {
  try {
    return uiMessages();
  } catch {
    return null;
  }
}

/**
 * Returns the host's translate function for the kit's strings, or `null` when there is no host to ask.
 *
 * @remarks
 * The SDK's `useOptionalT` gives `null` exactly where its `useT` would throw the SDK's `NO_HOST_CODE` error: with
 * no host's provider above the component. Any other failure is thrown on. Whether a provider is present does not
 * change during a component's life, so the same hooks run on every render.
 *
 * @returns the translate function, or `null`
 * @throws Error any error of the SDK's hook other than the missing host
 */
function useHostTranslate(): Translate<UiCatalog> | null {
  const defined = definedMessages();
  return defined === null ? null : defined.useOptionalT();
}

/**
 * Listens for changes of the page's language, the `lang` attribute of the document element.
 *
 * @param listener - called after each change
 * @returns a function that stops listening
 */
function subscribeToLanguage(listener: () => void): () => void {
  if (typeof document === "undefined" || typeof MutationObserver === "undefined") {
    return () => undefined;
  }
  const observer = new MutationObserver(listener);
  observer.observe(document.documentElement, { attributes: true, attributeFilter: ["lang"] });
  return () => observer.disconnect();
}

/**
 * Returns the page's language.
 *
 * @returns the `lang` attribute of the document element, or `en` when it is empty or there is no document
 */
function pageLanguage(): string {
  return typeof document === "undefined" ? "en" : document.documentElement.lang || "en";
}

/**
 * Returns the language of the page and renders again when it changes.
 *
 * @returns the `lang` attribute of the document element, `en` when it is empty
 */
export function usePageLanguage(): string {
  return useSyncExternalStore(subscribeToLanguage, pageLanguage, () => "en");
}

/**
 * Returns the translate function for the kit's strings in the interface language.
 *
 * @remarks
 * Asks the host first. When there is no host, or the host does not know the namespace (it returns the key), the kit
 * translates from its own catalogs in the language of the page, read from the `lang` attribute of the document
 * element, which the shell keeps in step with the interface language. A change of that attribute renders the
 * component again in the new language.
 *
 * @returns the translate function; stable while the host's function and the page language stay the same
 */
export function useUiT(): UiTranslate {
  const host = useHostTranslate();
  const language = usePageLanguage();
  return useMemo<UiTranslate>(
    () => (key, values) => {
      if (host !== null) {
        const text = host(key, values);
        if (text !== key) {
          return text;
        }
      }
      return translateLocally(key, values, language);
    },
    [host, language],
  );
}
