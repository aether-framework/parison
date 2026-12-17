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
 * The Japanese texts of the welcome pages.
 *
 * @packageDocumentation
 */

import type { OnboardingCatalog } from "../catalog.ts";

/**
 * The Japanese welcome texts.
 */
export const onboarding: OnboardingCatalog = {
  welcome: {
    back: "戻る",
    later: "あとで",
    continue: "次へ",
    step: "ステップ {{index}} / {{count}}",
    emptyTitle: "まだプロジェクトがありません",
    emptyIntro: "プロジェクトには、ゲームを形づくるものがすべて入ります。準備ができたら作成してください。",
    createProject: "プロジェクトを作成",
    inTitle: "ようこそ、{{name}}さん",
    inIntro: "まだどのプロジェクトにも追加されていません。",
    whoCan: "このサーバーのサーバー管理者か、プロジェクトのオーナーがあなたを追加できます。追加されると、そのプロジェクトがここで開きます。",
    checkAgain: "もう一度確認",
    stillNothing: "今確認しましたが、まだありません。このページは自動で確認を続けます。",
    ownProject: "自分のプロジェクトを作成",
    signedInAs: "{{name}}としてサインインしています。",
  },
  motion: {
    pauseLabel: "動きを止める",
    playLabel: "動きを再生",
  },
  onboarding: {
    confirm: "これで合っています",
    turnedOn: "{{name}} をオンにしました。",
    turnedOnWith: "{{name}} を {{modules}} と一緒にオンにしました。",
    turnedOnCreated: "{{documents}} を作成しました。ここが終わったら、「モジュール」のページからリンクで開けます。",
    start: "始める",
    activitiesTitle: "{{project}}では何をしますか？",
    activitiesIntro: "自分に当てはまるものをすべて選んでください。担当する領域が先に開き、あなたの作業が先頭に並びます。ほかのものもワンクリックで開けます。「ここでの私の働き方」でいつでも変更できます。",
    newTitle: "新しく追加：{{modules}}",
    newIntro: "{{project}}でこれに関わりますか？当てはまるものを選ぶか、あとで決めてください。",
    prefillCreated: "今はおそらくすべてを担当しているはずです。当てはまらないものは外してください。",
    prefillSuggestion: "あなたを追加した人がこれを提案しました。合わなければ変更してください。",
    prefillTeam: "チーム「{{team}}」がこれを提案しました。合わなければ変更してください。",
    prefillPrevious: "{{project}}ではこれを担当しています。ここでも同じですか？",
    chooseAll: "すべて担当する",
    chooseNone: "選択を解除",
    languageTitle: "どの言語で作業しますか？",
    languageIntro: "この言語での作業が先頭に並びます。いつでも切り替えられます。",
    readTitle: "{{project}}をどの言語で読みますか？",
    sourceLanguage: "ゲームの原文",
    readIntro: "プロジェクトの進み具合が、まずこの言語で表示されます。",
    moduleTitle: "{{module}}についていくつか",
    moduleIntro: "必要なものが最初から手元にそろうように。",
    noDocuments: "まだ選べるものがありません。あとで「ここでの私の働き方」から設定できます。",
    pinned: "すぐ開けるようにします",
    yes: "はい",
    no: "いいえ",
    pageFailed: "{{module}}のこの部分を表示できませんでした。このまま進めます。失われるものはありません。",
    previewTitle: "{{project}}はこのように準備されました",
    previewIntro: "一度確認してください。どの項目もここで、またはあとで「ここでの私の働き方」で変更できます。",
    previewWork: "まずはあなたの作業",
    previewNothingOpen: "今あなたの未完了の作業はありません。",
    previewNothingYet: "プロジェクトにはまだ何もありません。作成したものがここに最初に表示されます。",
    languageNeeded: "続けるには言語を選んでください。",
    previewAreas: "エクスプローラーで開くもの",
    previewAllAreas: "担当を選ぶまでは、すべて開きます。",
    previewNoAreas: "特にありません。どの領域もワンクリックで開けます。",
    previewLanguage: "あなたの言語",
    previewPinned: "すぐ開けるもの",
    previewPlaces: "あなたのドキュメントがあるフォルダーを最初に開きます: {{places}}",
    previewPlacesMore_one: "ほか{{count}}件のフォルダー",
    previewPlacesMore_other: "ほか{{count}}件のフォルダー",
    previewTop: "プロジェクトの最上位",
    previewLater: "あとで決めること：{{items}}。プロジェクトのスタートページでもう一度お聞きします。",
    laterLanguage: "あなたの言語",
    change: "変更",
    changeLabel: "変更：{{part}}",
  },
  firstProject: {
    context: "新しいプロジェクト",
    firstTitle: "最初のプロジェクトを準備しましょう",
    firstIntro: "名前を付けて、ゲームが何でできているかを教えてください。合うものを Parison がオンにして準備します。",
    title: "新しいプロジェクト",
    intro: "名前を付けて、ゲームが何でできているかを選ぶか、名前だけで作成してください。",
    notNow: "今はしない",
    cancel: "キャンセル",
    name: "プロジェクト名",
    nameMissing: "プロジェクトに名前を付けてください。",
    justName: "名前だけで作成",
    import: "アーカイブをインポート",
    modulesTitle: "{{project}}には何が入りますか？",
    modulesIntro: "ゲームに必要なものをすべて選んでください。選んだ領域がオンになります。領域はあとから追加も削除もできます。",
    create: "プロジェクトを作成",
    needs: "{{names}} が必要なので、一緒に選ばれます。",
    createEmpty: "まだ何も選ばれていません。プロジェクトは空で始まり、領域はあとからオンにできます。",
    languagesTitle: "{{project}}はどの言語で出しますか？",
    languagesIntro: "ゲームを書く言語と、翻訳する言語です。",
    source: "書く言語",
    others: "ほかに出す言語",
    othersChosen: "ほかに出す言語の一覧",
    removeLanguage: "{{language}}を削除",
    addLanguage: "言語を追加",
    languagesHint: "言語はプロジェクトの「言語」ページでいつでも追加・削除できます。",
  },
};
