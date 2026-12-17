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
 * The Japanese texts of what changed: the page of what's new, the start page's line, the changelog, the switch under
 * Your account, and Server → Modules.
 *
 * @remarks
 * Japanese has no plural forms; i18next uses the `_other` key for every count, so `_one` only exists to match the
 * English keys.
 *
 * @packageDocumentation
 */

/**
 * The Japanese news texts.
 */
export const news = {
  news: {
    menu: "新着情報",
    pageTitle: "あなたの作業に関する新着情報",
    pageIntro: "前回の訪問以降、{{owners}}が変わりました。{{project}}での作業に関わる新しい点です。",
    pageIntroMore_one: "前回の訪問以降、{{owners}}が変わりました。{{project}}での作業に関わる新しい点です。ほかに {{count}} 件の変更が一覧にあります。",
    pageIntroMore_other: "前回の訪問以降、{{owners}}が変わりました。{{project}}での作業に関わる新しい点です。ほかに {{count}} 件の変更が一覧にあります。",
    continue: "{{project}}へ進む",
    showAll: "すべての変更",
    showMe: "見てみる",
    showMeAbout: "見てみる: {{title}}",
    documentation: "{{host}} のドキュメント",
    newTab: "（新しいタブで開きます）",
    kind: {
      NEW: "新機能",
      IMPROVED: "改善",
      FIXED: "修正",
      CHANGED: "変更",
      SECURITY: "セキュリティ",
      ACTION_NEEDED: "対応が必要",
    },
    kinds: {
      NEW: "新機能",
      IMPROVED: "改善",
      FIXED: "修正",
      CHANGED: "変更",
      SECURITY: "セキュリティ",
      ACTION_NEEDED: "対応が必要",
    },
    changelogTitle: "新着情報",
    changelogPurpose: "Parison とそのモジュールの変更を、バージョンごとに。",
    changelogPurposeIn: "Parison とそのモジュールの変更を、バージョンごとに。{{project}}でのあなたの作業に関するものが先に並びます。",
    filter: "変更の対象",
    everything: "すべて",
    noOwner: "表示するものはありません",
    noOwnerHint: "このモジュールはサーバーで動いていないか、リリースノートがありません。",
    running: "このサーバーではバージョン {{version}} が動いています。",
    runningSince: "このサーバーでは {{date}} からバージョン {{version}} が動いています。",
    before: "以前は {{version}} でした。",
    noReleases: "リリースノートはまだありません。",
    withoutNotes: "{{owners}}のリリースノートはまだありません。",
    version: "バージョン {{version}}",
    noneForYouAll_one: "このバージョンにはあなたの作業に関する変更はありません。",
    noneForYouAll_other: "これらのバージョンにはあなたの作業に関する変更はありません。",
    noneForYouIn_one: "バージョン {{versions}} にはあなたの作業に関する変更はありません。",
    noneForYouIn_other: "バージョン {{versions}} にはあなたの作業に関する変更はありません。",
    sinceVisit: "前回の訪問以降の新着",
    also_one: "このバージョンのその他の変更：{{count}} 件",
    also_other: "このバージョンのその他の変更：{{count}} 件",
    lineLead: "前回の訪問以降：",
    lineCount_one: "：{{count}} 件の変更",
    lineCount_other: "：{{count}} 件の変更",
    lineAction: "新着情報",
    backTo: "{{project}}に戻る",
    settingTitle: "新着情報",
    settingLabel: "アップデート後に新着情報を表示する",
    settingHint: "アップデートであなたの作業に関する新しい機能が加わると、プロジェクトに入るときに短いページで一度だけお知らせします。オフにしても、プロジェクトのスタートページには変更点が表示されます。",
    settingLink: "新着情報",
    story: {
      pause: "一時停止",
      play: "再生",
      playSize: "再生（{{size}}）",
      controlAbout: "{{words}}：{{name}}",
      enlarge: "拡大：{{name}}",
      close: "閉じる",
      clipFacts_one: "動画・{{count}}秒・音声なし",
      clipFacts_other: "動画・{{count}}秒・音声なし",
      transcript: "内容の説明",
      steps: "手順",
      more: "このバージョンのその他の変更",
      otherArea: "その他",
      areaLead: "{{area}}：",
      showAll_one: "{{count}}件すべて表示",
      showAll_other: "{{count}}件すべて表示",
      showFewer: "表示を減らす",
      readRelease: "バージョン{{version}}を読む",
      contents: "このページの内容",
      readStory: "詳しく読む",
      readStoryAbout: "詳しく読む：{{title}}",
    },
  },
  serverModules: {
    place: "モジュール",
    title: "モジュール",
    purpose: "サーバーで動いているもの、前回の再起動で変わったこと、アップデートが求める作業。",
    actions: "あなたの対応が必要",
    actionsHint: "アップデートがこれらの作業を求めています。サーバー管理者が完了にするまで、ここに残ります。",
    actionsNone: "アップデートが求めた作業はすべて完了しています。",
    doneEarlier_one: "完了済み（{{count}}）",
    doneEarlier_other: "完了済み（{{count}}）",
    quoted: "「{{text}}」",
    lacks: "には{{languages}}の文がありません。",
    changelogOf: "{{owner}}の新着情報",
    markDone: "完了にする",
    markedDone: "完了にしました。",
    doneBy: "{{name}} が完了にしました（{{time}}）",
    doneAt: "完了にしました（{{time}}）",
    restart: "前回の再起動以降",
    restartAt: "起動：{{time}}",
    noChanges: "前回の再起動では何も変わっていません。以前と同じバージョンが動いています。",
    change: {
      INSTALLED: "をインストールしました（バージョン {{to}}）",
      UPDATED: "を {{from}} から {{to}} に更新しました",
      DOWNGRADED: "を {{from}} から {{to}} に戻しました",
      REMOVED: "を削除しました（バージョン {{from}} が動いていました）",
    },
    changelog: "新着情報",
    data: "変換されるデータ",
    dataHint: "古いデータバージョンの文書は、開いたときに変換されます。一度保存すると、古いバージョンのモジュールでは読めなくなります。",
    dataNote_one: "{{count}} 件の文書が、開いたときにデータバージョン {{version}} に変換されます。",
    dataNote_other: "{{count}} 件の文書が、開いたときにデータバージョン {{version}} に変換されます。",
    security: "セキュリティ",
    securityHint: "インストール済みのバージョンのセキュリティ変更すべて。対応が不要なものも含みます。",
    installed: "インストール済み",
    failed: "読み込めませんでした",
    removed: "削除済み",
    since: "{{time}} から動いています。",
    previous: "以前は {{version}} でした。",
    warnings: "警告",
    untranslated_one: "翻訳のないリリース文 {{count}} 件",
    untranslated_other: "翻訳のないリリース文 {{count}} 件",
  },
};
