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
 * The Japanese texts for the explorer tree, its menus and its empty states.
 *
 * @packageDocumentation
 */

import type { ExplorerCatalog } from "../catalog.ts";

/**
 * The Japanese explorer texts.
 *
 * @remarks
 * Japanese has no plural forms; i18next uses the `_other` key for every count, so `_one` only exists to match the
 * shape of the English texts.
 */
export const explorer: ExplorerCatalog = {
  editor: {
    keyDelete: "Delete",
    newDocumentIn: "{{folder}} に新規ドキュメント",
    loadingTree: "プロジェクトツリーを読み込んでいます…",
    emptyTree: "コンテンツ領域がまだありません。",
    emptyTreeAction: "モジュールを選択",
    contentHeading: "コンテンツ",
    placesHeading: "プロジェクト",
    contentsOf: "{{project}} のコンテンツ",
    collapseAll: "すべて折りたたむ",
    open: "開く",
    rename: "名前を変更",
    delete: "削除",
    changedSince: "前回の訪問以降に{{name}}さんが変更",
    unsavedHere: "このブラウザーに未保存の変更があります",
    workingIn: "作業言語",
    noLanguageFocus: "すべての言語",
    accountMenu: "{{name}}（アカウント）",
    interfaceLanguage: "表示言語",
    theme: "テーマ",
    howIWorkIn: "{{project}} での作業スタイル",
    facetShare: "{{total}} 件中 {{done}} 件完了",
    shareDone: "{{percent}} 完了",
    sourceLanguage: "{{language}}（原文）",
  },
  presence: {
    person: "{{name}}さん",
    openBy: "{{names}}が開いています",
    here_one: "{{names}}がいます",
    here_other: "{{names}}がいます",
    offline: "再接続中…",
    offlineHint: "ライブ接続が切れました。接続が戻ると、ほかに誰がいるかが再び表示されます。",
    waiting: "保存待ち…",
    waitingHint: "サーバーが混み合っています。変更は保持されており、サーバーが受け付けられるようになると保存されます。",
  },
};
