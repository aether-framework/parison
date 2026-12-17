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
 * The Japanese texts for save states, banners, and module load and failure notices.
 *
 * @packageDocumentation
 */

import type { NoticesCatalog } from "../catalog.ts";

/**
 * The Japanese notices texts.
 *
 * @remarks
 * Japanese has no plural forms; i18next uses the `_other` key for every count, so `_one` only exists to match the
 * shape of the English texts.
 */
export const notices: NoticesCatalog = {
  moduleView: {
    signedOut: "サインアウトしています。もう一度サインインするまで何も送信されません。",
    network: "サーバーに接続できません。",
    malformed: "サーバーから Parison が読み取れない応答が返されました。",
    tooLarge: "ドキュメントが大きすぎるため、サーバーが受け付けません。",
    tooMany: "サーバーが混み合っています。Parison はまもなく再試行します。",
    serverStatus: "サーバーがリクエストを処理できませんでした（ステータス {{status}}）。",
    loading: "エディターを読み込んでいます…",
    preferencesTooLarge: "{{name}} に保存された設定が多すぎるため、最後の変更は保存されませんでした。",
    preferencesRefused: "サーバーが {{name}} の設定の変更を受け付けませんでした。保存済みの設定に戻しました。",
    unavailable: "このコンテンツ領域のモジュールを利用できません",
    unavailableText: "{{name}} がインストールされていないか、読み込めませんでした。ドキュメント自体はサーバーに保存されています。",
    migrationFailed: "このドキュメントを最新の状態にできませんでした",
    migrationFailedText: "{{name}} はドキュメントを現在のデータバージョンに変換できませんでした。ドキュメント自体はサーバーに保存されています。",
    askAdmin: "このサーバーの管理者にモジュールの確認を依頼してください。",
    adminDetail: "サーバーからのメッセージ",
    toModules: "プロジェクトのモジュールを開く",
    loadFailed: "{{name}} のエディターを読み込めませんでした",
    newerParison: "このモジュールは新しいバージョンの Parison 向けにビルドされています。Parison を更新するか、このバージョン向けのモジュールをインストールしてください。",
    unreachable: "ファイルを取得できませんでした。Parison が更新された可能性があります。再読み込みすると解決することがあります。",
    ownReact: "このモジュールは独自の React を含んでいるため、Parison 内では動作しません。Parison のプリセットで再ビルドする必要があります。",
    invalid: "モジュールのエディターが起動中に失敗しました。",
    viewFailed: "{{name}} のエディターが停止しました",
    viewFailedText: "これまでの変更は保持されています。もう一度試すか、ドキュメントのデータを確認してください。",
    retry: "再試行",
    showData: "データを表示",
    showEditor: "エディターに戻る",
    technical: "技術的な詳細",
    dataView: "データ（読み取り専用）",
    noEditor: "{{name}} にはこの種類のドキュメント用のエディターがまだありません。",
    offText: "このプロジェクトでは {{name}} がオフになっているため、このドキュメントは閲覧のみできます。{{name}} をオンに戻すと再び編集できます。内容は失われません。",
    otherDataVersion: "このエディターは別のデータバージョン向けにビルドされているため、データを表示しています。Parison を再読み込みすると解決することがあります。",
    updatedVersion: "Parison が {{version}} に更新されました。新しいバージョンを使うには再読み込みしてください。",
    updatedModules: "このサーバーのモジュールが更新されました。新しいバージョンを使うには再読み込みしてください。",
    updatedKept: "未保存の変更は保持されます。",
    reconnected: "再接続しました。",
    reload: "再読み込み",
    development_one: "開発モード：{{names}} はローカルフォルダーから配信されています。",
    development_other: "開発モード：{{names}} はローカルフォルダーから配信されています。",
    contributionOff: "{{name}} がここに追加している部分でエラーが繰り返し起きたため、再読み込みするまでオフにしています。",
    contributionDetails: "詳細を表示",
  },
  save: {
    saved: "保存済み",
    savedHint: "すべてサーバーに保存されています。",
    pending: "未保存",
    pendingHint: "変更はまもなく保存されます。",
    saving: "保存中…",
    savingHint: "変更を保存しています。",
    review: "要確認",
    reviewHint: "ほかの人の変更と統合した結果、解決が必要な問題があります。",
    failed: "保存できませんでした",
    failedHint: "変更はこのブラウザーに保持されています。問題が解決したら、もう一度保存してください。",
    failedRetryingHint: "Parison が自動で再試行します。その間、変更はこのブラウザーに保持されます。",
    retry: "再試行",
    failedToast: "「{{name}}」は保存されませんでした。{{reason}}",
    offline: "オフライン — 変更はこのブラウザーに保持されています",
    offlineHint: "接続が戻ると保存されます。",
    countsSaved: "{{progress}} 保存済みの版から数えています。未保存の変更はまだ含まれていません。",
    signedOut: "サインアウト済み",
    signedOutHint: "変更は保持されています。保存するには再度サインインしてください。",
    readOnly: "読み取り専用",
    roleHint: "このプロジェクトでのあなたのロールでは変更できません。",
    moduleUpdated: "モジュール更新済み",
    moduleUpdatedHint: "モジュールが更新されました。編集を続けるには Parison を再読み込みしてください。変更は保持されます。",
    gone: "削除済み",
    goneHint: "このドキュメントは削除されました。必要な内容をコピーしてください。",
    moduleUnavailable: "モジュール利用不可",
    moduleUnavailableHint: "このドキュメントのモジュールは現在利用できません。",
    otherTab: "別のタブで編集中",
    otherTabHint: "このブラウザーの別のタブがこのドキュメントを編集しています。",
    actions: "ドキュメントの操作",
    saveNow: "今すぐ保存",
    revert: "保存済みの状態に戻す",
    revertTitle: "「{{name}}」を保存済みの状態に戻しますか？",
    revertText: "未保存の変更と元に戻す履歴は破棄されます。",
    revertConfirm: "元に戻す",
    unsavedTab: "未保存の変更あり",
    otherTabNotice: "このドキュメントはこのブラウザーの別のタブで編集中のため、ここでは読み取り専用です。",
    otherTabChangesNotice: "このドキュメントはこのブラウザーの別のタブで編集中のため、ここでは読み取り専用です。このタブの未保存の変更は、そちらのタブで復元できます。",
    editHere: "ここで編集",
    goneNotice: "このドキュメントは削除されました。あなたの版は引き続き表示されています。閉じる前に必要な内容をコピーしてください。",
    backupNotice: "このブラウザーに{{time}}の未保存の変更が見つかりました。",
    backupConflicts_one: "判断を待つ競合が {{count}} 件含まれています。復元すると再び表示されます。",
    backupConflicts_other: "判断を待つ競合が {{count}} 件含まれています。復元すると再び表示されます。",
    backupMigrates: "古いバージョンのモジュールで行われた変更のため、先に変換されます。",
    backupMore_one: "続いて、古いバックアップ {{count}} 件が順に表示されます。",
    backupMore_other: "続いて、古いバックアップ {{count}} 件が順に表示されます。",
    restore: "復元",
    discard: "破棄",
    reviewTitle: "統合された変更を確認",
    reviewText: "あなたの変更とほかの人の変更を統合した結果、問題が見つかりました。エディターで修正するか、相手の版を採用して競合するあなたの変更を破棄してください。",
    rejected: "サーバーが統合後の内容を受け付けませんでした：{{reason}}",
    takeTheirs: "相手の版を採用",
    retrySave: "もう一度保存",
    fixInEditor: "エディターで修正",
    announce: "{{label}}。{{explanation}}",
    announceEllipsis: "{{label}} {{explanation}}",
    signOutTitle: "サインアウトして未保存の変更を破棄しますか？",
    signOutText_one: "{{count}} 件のドキュメントの未保存の変更は、このブラウザーにしか残っていません。サインアウトすると削除されます。",
    signOutText_other: "{{count}} 件のドキュメントの未保存の変更は、このブラウザーにしか残っていません。サインアウトすると削除されます。",
    signOutTexts_one: "{{count}} か所に入力した未保存の内容は、このブラウザーにしか残っていません。サインアウトすると削除されます。",
    signOutTexts_other: "{{count}} か所に入力した未保存の内容は、このブラウザーにしか残っていません。サインアウトすると削除されます。",
    otherPerson: "このブラウザーで別のユーザーがサインインしたため、{{name}} はここではサインアウトされました。{{name}} の未保存の内容はこのブラウザーに残り、{{name}} がもう一度サインインすると送信されます。",
    signOutConfirm: "サインアウトして破棄",
    signOutKeep: "サインインしたままにする",
    signOutFailed: "サインアウトできませんでした。接続を確認して、もう一度お試しください。",
    reviewAction: "確認",
    conflicts_one: "競合 {{count}} 件",
    conflicts_other: "競合 {{count}} 件",
    conflictsTitle: "変更が他の人の変更と重なった箇所を決める",
    conflictsText: "ほかはすべて保存済みです。選ぶまでこれらの箇所は保存済みの版のままで、あなたの版はこのブラウザーで待っています。そのためタブには未保存の印が残ります。",
    conflictsTextPending: "これらの箇所は選ぶまで保存済みの版のままで、あなたの版はここで待っています。",
    conflictChanged: "あなたが変更している間に {{person}}が {{place}} を変更しました。",
    conflictRemovedByThem: "あなたが変更している間に {{person}}が {{place}} を削除しました。",
    conflictRemovedByYou: "あなたが削除した {{place}} を {{person}}が変更しました。",
    conflictSaved: "保存済み",
    conflictYours: "あなたの版",
    conflictNone: "削除済み",
    conflictKeep: "自分の版にする",
    conflictTake: "{{person}}の版にする",
    conflictTakeSomeone: "相手の版にする",
    conflictKeepEffect: "「自分の版にする」は{{effect}}。",
    conflictSomeone: "誰か",
    conflictRefused: "{{place}} を変更する権限がないため、あなたの値は保存されませんでした。選ぶまでここに残ります。",
    conflictsTitleRefused: "変更する権限がない箇所の変更を決める",
    conflictCopy: "自分の値をコピー",
    conflictCopied: "{{place}} のあなたの値をコピーしました。",
    conflictCopyFailed: "{{place}} のあなたの値をコピーできませんでした。このブラウザーではここでのコピーが許可されていません。",
    conflictUseSaved: "保存済みの値にする",
    conflictTryMine: "自分の値をもう一度試す",
  },
};
