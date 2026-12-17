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
 * The Japanese texts for the project switcher, the tabs, the path bar and the document screen.
 *
 * @packageDocumentation
 */

import type { FrameCatalog } from "../catalog.ts";

/**
 * The Japanese frame texts.
 *
 * @remarks
 * Japanese has no plural forms; i18next uses the `_other` key for every count, so `_one` only exists to match the
 * shape of the English texts.
 */
export const frame: FrameCatalog = {
  editor: {
    history: {
      undone: "元に戻しました",
      undoneLabel: "元に戻しました: {{label}}",
      redone: "やり直しました",
      redoneLabel: "やり直しました: {{label}}",
    },
    switchProjectCurrent: "{{project}}（プロジェクトを切り替える）",
    noProjects: "プロジェクトはまだありません。",
    chooseProject: "プロジェクトを選択",
    openDocuments: "開いているドキュメント",
    closeTab: "{{name}} を閉じる",
    closeThisTab: "タブを閉じる",
    documentNotFound: "このドキュメントは存在しないか、削除されました。",
    toProject: "プロジェクトに戻る",
    explorerWidth: "幅 {{width}} ピクセル",
    changed: "{{time}}に変更",
    changedBy: "{{time}}に{{name}}さんが変更",
    tabHint: "中クリックまたは Delete キーでタブを閉じます",
    previewTab: "プレビュー、次に開いた場所に置き換わります",
    previewHint: "ダブルクリックまたは Enter キーでこの場所を開いたままにします。そうしないと次に開いた場所に置き換わります",
    keepTab: "{{name}}を開いたままにする",
    resizeExplorer: "エクスプローラーの幅を変更",
    hideExplorer: "エクスプローラーを隠す",
    showExplorer: "エクスプローラーを表示",
    facetProgress: "{{name}}：{{total}} 件中 {{done}} 件完了",
    moreTabs_one: "ほか {{count}} 件",
    moreTabs_other: "ほか {{count}} 件",
    allTabs: "開いているすべてのタブ",
    tabFailed: "未保存",
    tabPinned: "固定済み",
    unpinTab: "{{name}}の固定を解除",
    tabMenu: {
      label: "{{name}}",
      close: "閉じる",
      closeOthers: "ほかのタブを閉じる",
      closeLeft: "左側のタブを閉じる",
      closeRight: "右側のタブを閉じる",
      closeSaved: "保存済みのタブを閉じる",
      closeAll: "すべて閉じる",
      closeAllButPinned: "固定したタブ以外をすべて閉じる",
      keep: "開いたままにする",
      pin: "タブを固定",
      unpin: "タブの固定を解除",
      reveal: "エクスプローラーで表示",
      copyName: "名前をコピー",
      copyLocation: "フォルダーのパスをコピー",
      copyLink: "リンクをコピー",
      copiedName: "名前をコピーしました",
      copiedLocation: "フォルダーのパスをコピーしました",
      copiedLink: "リンクをコピーしました",
      copyFailed: "このブラウザーではコピーが許可されませんでした。",
      noOthers: "ほかのタブはありません",
      othersPinned: "ほかのタブは固定されています",
      firstTab: "最初のタブです",
      leftPinned: "左側のタブは固定されています",
      lastTab: "最後のタブです",
      rightPinned: "右側のタブは固定されています",
      allPinned: "すべてのタブが固定されています",
      allUnsaved: "すべてのタブに未保存の変更があります",
      pinnedOrUnsaved: "どのタブも固定されているか、未保存の変更があります",
      atTop: "プロジェクトの最上位にあり、フォルダーに入っていません",
    },
    unsavedClose: {
      titleOne: "閉じる前に「{{name}}」を保存しますか？",
      titleMany: "閉じる前に {{count}} 件のドキュメントを保存しますか？",
      descriptionOne: "最新の変更はまだサーバーに届いていません。",
      descriptionMany: "最新の変更はまだサーバーに届いていません。",
      list: "未保存の変更があるドキュメント",
      conflictTitleOne: "競合を決める前に「{{name}}」を閉じますか？",
      conflictTitleMany: "競合を決める前に {{count}} 件のドキュメントを閉じますか？",
      conflictKeep: "閉じて後で決める",
      conflictDiscard: "自分の版を破棄",
      conflicts_one: "{{count}} 件の競合があなたの判断を待っています。閉じてもこのブラウザーに残り、次にドキュメントを開いたときに表示されます。",
      conflicts_other: "{{count}} 件の競合があなたの判断を待っています。閉じてもこのブラウザーに残り、次にドキュメントを開いたときに表示されます。",
      save: "保存して閉じる",
      discard: "変更を破棄",
      cancel: "キャンセル",
      saving: "保存しています…",
      stillUnsavedOne: "「{{name}}」を保存できなかったため、開いたままにしています。もう一度試すか、変更を破棄するか、キャンセルしてください。",
      stillUnsavedMany: "{{count}} 件のドキュメントを保存できなかったため、開いたままにしています。もう一度試すか、変更を破棄するか、キャンセルしてください。",
      undiscardedOne: "「{{name}}」は開いたままにしています。一部の変更はすでにサーバーへ送信中で、破棄できません。保存して閉じるか、キャンセルしてください。",
      undiscardedMany: "{{count}} 件のドキュメントは開いたままにしています。一部の変更はすでにサーバーへ送信中で、破棄できません。保存して閉じるか、キャンセルしてください。",
    },
  },
};
