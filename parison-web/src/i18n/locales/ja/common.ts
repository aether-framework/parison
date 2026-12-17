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
 * The Japanese texts for shared texts: the app name, buttons, theme and language names, roles, and time words.
 *
 * @packageDocumentation
 */

import type { CommonCatalog } from "../catalog.ts";

/**
 * The Japanese common texts.
 *
 * @remarks
 * Japanese has no plural forms; i18next uses the `_other` key for every count, so `_one` only exists to match the
 * shape of the English texts.
 */
export const common: CommonCatalog = {
  common: {
    breadcrumb: "現在地",
    activeNow_one: "{{count}} 人が作業中",
    activeNow_other: "{{count}} 人が作業中",
    activeNowHint: "過去 15 分以内に変更したメンバー",
    activeNowProjectHint: "過去 15 分以内にこのプロジェクトで変更したメンバー",
    themeLight: "ライト",
    themeDark: "ダーク",
    themeSystem: "システムに合わせる",
    appName: "Parison",
    loading: "読み込み中…",
    retry: "再試行",
    cancel: "キャンセル",
    listSeparator: "、",
    signOut: "サインアウト",
    language: "言語",
    machineTranslated: "機械翻訳",
    machineTranslatedNote: "機械翻訳：ネイティブスピーカーによる確認はまだ済んでいません。誤りのご指摘をいただけますと幸いです。",
    unreachable: "Parison サーバーに接続できません。サーバーが起動しているか確認してから、もう一度お試しください。",
    notFound: "このページは存在しません。",
    toProjects: "プロジェクト一覧に戻る",
    tagline: "ゲームの素材データのための工房",
    showPassword: "パスワードを表示",
    hidePassword: "パスワードを隠す",
    signedInAs: "{{name}} としてサインイン中",
    account: "アカウント",
    menu: "メニュー",
    closeMenu: "メニューを閉じる",
    mainNavigation: "メインナビゲーション",
  },
  roles: {
    administrator: "サーバー管理者",
    VIEWER: "閲覧者",
    COMMENTER: "コメント者",
    EDITOR: "編集者",
    ADMIN: "管理者",
    OWNER: "オーナー",
  },
  time: {
    never: "なし",
  },
};
