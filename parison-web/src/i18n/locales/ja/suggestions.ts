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
 * The Japanese texts of suggestions: the project's inbox of changes agents proposed, and the review in a document's
 * header.
 *
 * @packageDocumentation
 */

/**
 * The Japanese suggestion texts.
 */
export const suggestions = {
  suggestions: {
    title: "提案",
    purpose: "エージェントが{{project}}で変更したい内容です。誰かが承認するまで何も変わりません。",
    forDocument: "{{document}}への提案を表示しています。",
    showAll: "すべてのドキュメントを表示",
    empty: "待っている提案はありません",
    emptyHint: "エージェントが変更を直接行わずに提案すると、誰かが承認または却下するまでここで待ちます。",
    emptyDocument: "このドキュメントに待っている提案はありません。",
    failed: "提案を読み込めませんでした。何か変更があり次第、Parisonがもう一度試します。",
    retry: "再試行",
    readOnly: "提案は読むことができます。判断するのはドキュメントを編集できるメンバーです。",
    clearStale_one: "古い提案を消去（{{count}}件）",
    clearStale_other: "古い提案を消去（{{count}}件）",
    clearStaleHint: "古くなった提案は、元にした内容が変わったため承認できません。消去してもドキュメントは変わりません。",
    cleared_one: "古くなった提案を{{count}}件消去しました。",
    cleared_other: "古くなった提案を{{count}}件消去しました。",
    agent: {
      waiting_one: "{{count}}件待機中",
      waiting_other: "{{count}}件待機中",
      stale_one: "{{count}}件が古い",
      stale_other: "{{count}}件が古い",
    },
    run: {
      label: "{{when}}の変更",
      changes_one: "{{count}}件の変更",
      changes_other: "{{count}}件の変更",
      in: "対象：{{documents}}",
      more_one: "{{documents}}ほか{{count}}件",
      more_other: "{{documents}}ほか{{count}}件",
      why: "理由：{{reason}}",
      acceptAll_one: "承認",
      acceptAll_other: "{{count}}件すべて承認",
      rejectAll_one: "却下",
      rejectAll_other: "すべて却下",
      rejectTitle_one: "{{agent}}の提案を却下しますか？",
      rejectTitle_other: "{{agent}}の提案{{count}}件を却下しますか？",
      rejectText: "ドキュメントは変わりません。提案は削除され、元に戻せません。",
      rejectConfirm_one: "却下",
      rejectConfirm_other: "すべて却下",
    },
    item: {
      accept: "承認",
      reject: "却下",
      clear: "消去",
      acceptNamed: "承認：{{change}}",
      rejectNamed: "却下：{{change}}",
      clearNamed: "消去：{{change}}",
      stale: "古くなっています：エージェントが読んだ後に変更されたため、承認できません。",
      before: "現在",
      after: "提案",
      open: "{{document}}を開く",
      newDocument: "新しいドキュメント",
    },
    outcome: {
      accepted: "承認しました：{{change}}",
      stale: "適用されませんでした：提案が古くなっていました。何も変わっていません。",
      refused: "適用されませんでした：{{reason}}",
      rejected: "却下しました：{{change}}",
      failed: "うまくいきませんでした：{{reason}}",
      runAccepted_one: "{{count}}件の変更を承認しました。",
      runAccepted_other: "{{count}}件の変更を承認しました。",
      runStale_one: "{{count}}件は古くなっていたため、そのままにしました。",
      runStale_other: "{{count}}件は古くなっていたため、そのままにしました。",
      runRefused_one: "{{count}}件は適用されませんでした：{{reason}}",
      runRefused_other: "{{count}}件は適用されませんでした：{{reason}}",
      runRejected_one: "{{count}}件の提案を却下しました。",
      runRejected_other: "{{count}}件の提案を却下しました。",
    },
    value: {
      nothing: "なし",
      on: "オン",
      off: "オフ",
      items_one: "{{count}}項目",
      items_other: "{{count}}項目",
      fields_one: "{{count}}フィールド",
      fields_other: "{{count}}フィールド",
      point: "{{x}}, {{y}}",
    },
    change: {
      add: "{{place}}を追加",
      change: "{{place}}を変更",
      remove: "{{place}}を削除",
      wholeDocument: "ドキュメント全体",
      aDocument: "ドキュメント",
      aLayer: "レイヤー",
      objectAdd: "{{layer}}にオブジェクトを追加",
      objectAddNamed: "{{layer}}に「{{name}}」を追加",
      objectDelete: "{{layer}}のオブジェクトを削除",
      objectDeleteNamed: "{{layer}}の「{{name}}」を削除",
      objectMove: "{{layer}}のオブジェクトを移動",
      objectMoveNamed: "{{layer}}の「{{name}}」を移動",
      objectChange: "{{layer}}のオブジェクトを変更",
      objectChangeNamed: "{{layer}}の「{{name}}」を変更",
      paint_one: "{{layer}}に{{count}}タイルを描画",
      paint_other: "{{layer}}に{{count}}タイルを描画",
      erase_one: "{{layer}}の{{count}}タイルを消去",
      erase_other: "{{layer}}の{{count}}タイルを消去",
      cellAt: "{{x}}列{{y}}行",
      cellsInRow: "{{y}}行、{{fromX}}〜{{toX}}列",
      cellsInColumn: "{{x}}列、{{fromY}}〜{{toY}}行",
      cellsInArea: "{{fromX}}〜{{toX}}列、{{fromY}}〜{{toY}}行",
      documentCreate: "ドキュメント「{{name}}」を作成",
      inFolder: "場所：{{folder}}",
      top: "プロジェクトの最上位",
      documentDelete: "「{{document}}」を削除",
      documentRename: "「{{document}}」の名前を変更",
      documentMove: "「{{document}}」を別のフォルダーへ移動",
      elsewhere: "現在のフォルダー",
      unknown: "このバージョンのParisonでは表示できない変更",
    },
    header: {
      button_one: "提案{{count}}件",
      button_other: "提案{{count}}件",
      title: "エージェントがここで変更したい内容",
      text: "承認するまで何も変わりません。各変更は提案どおりに適用されるか、まったく適用されないかのどちらかです。",
      inView: "このエディターでは、提案がそれぞれの場所に表示されます。",
      openInbox: "プロジェクトのすべての提案",
    },
  },
};
