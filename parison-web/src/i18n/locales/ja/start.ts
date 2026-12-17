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
 * The Japanese texts for the empty editor and the home screen without a project.
 *
 * @packageDocumentation
 */

import type { StartCatalog } from "../catalog.ts";

/**
 * The Japanese start texts.
 *
 * @remarks
 * Japanese has no plural forms; i18next uses the `_other` key for every count, so `_one` only exists to match the
 * shape of the English texts.
 */
export const start: StartCatalog = {
  editor: {},
  start: {
    continueHeading: "前回の続き",
    later: "あとで決めること：{{items}}。",
    laterLanguage: "あなたの言語",
    laterAnswer: "今決める",
    chooseHeading: "{{project}}で何をしますか？",
    chooseText: "選ぶまでは、プロジェクトのすべての未完了の作業があなたの作業として表示されます。担当することを選ぶと、こことエクスプローラーで自分の作業が先に表示されます。",
    choose: "担当することを選ぶ",
    continue: "続ける",
    continueIn: "{{document}}で続ける",
    lastOpened: "{{time}}に開きました",
    workIn: "{{language}}のあなたの作業",
    work: "あなたの作業",
    openWork: "未完了の作業",
    nothingOpenIn: "{{language}}で未完了の作業はありません。",
    nothingOpen: "あなたの未完了の作業はありません。",
    nothingYet: "{{project}} にはまだドキュメントがありません。",
    createFirst: "最初のドキュメントを作成",
    chooseAreas: "{{project}} に含めるものを選ぶ",
    inviteText: "ほかの人と作業しますか？メンバーを追加して、それぞれの作業を提案できます。",
    invite: "チームを招待",
    workFailed: "未完了の作業を読み込めませんでした。",
    openDocument: "{{document}}を開く",
    moreDocuments_one: "ほか {{count}} 件を表示",
    moreDocuments_other: "ほか {{count}} 件を表示",
    fewerDocuments: "表示を減らす",
    doneDocuments_one: "{{count}} 件のドキュメントが完了",
    doneDocuments_other: "{{count}} 件のドキュメントが完了",
    otherWork: "その他の作業",
    since: "前回の訪問以降",
    sinceVisit: "前回の訪問（{{time}}）以降",
    changesFailed: "ほかの人の変更を読み込めませんでした。",
    changed: "{{name}}さんが{{document}}を変更しました",
    tree: {
      movedToTop: "{{name}}さんが「{{document}}」をプロジェクトの最上位に移動しました",
      movedManyToTop_one: "{{name}}さんがドキュメント{{count}}件をプロジェクトの最上位に移動しました",
      movedManyToTop_other: "{{name}}さんがドキュメント{{count}}件をプロジェクトの最上位に移動しました",
      folderMovedToTop: "{{name}}さんがフォルダー「{{folder}}」をプロジェクトの最上位に移動しました",
      moved: "{{name}}さんが「{{document}}」を移動しました",
      movedTo: "{{name}}さんが「{{document}}」を{{place}}に移動しました",
      movedMany_one: "{{name}}さんがドキュメント{{count}}件を移動しました",
      movedMany_other: "{{name}}さんがドキュメント{{count}}件を移動しました",
      movedManyTo_one: "{{name}}さんがドキュメント{{count}}件を{{place}}に移動しました",
      movedManyTo_other: "{{name}}さんがドキュメント{{count}}件を{{place}}に移動しました",
      renamed: "{{name}}さんが「{{before}}」の名前を「{{document}}」に変更しました",
      deleted: "{{name}}さんが「{{document}}」を削除しました",
      restored: "{{name}}さんが「{{document}}」を復元しました",
      folderCreated: "{{name}}さんがフォルダー「{{folder}}」を作成しました",
      folderRenamed: "{{name}}さんがフォルダー「{{before}}」の名前を「{{folder}}」に変更しました",
      folderMoved: "{{name}}さんがフォルダー「{{folder}}」を移動しました",
      folderMovedTo: "{{name}}さんがフォルダー「{{folder}}」を{{place}}に移動しました",
      folderDeleted: "{{name}}さんがフォルダー「{{folder}}」を削除しました",
      folderRestored: "{{name}}さんがフォルダー「{{folder}}」を復元しました",
      fileAdded: "{{name}}さんがファイル「{{file}}」を追加しました",
      fileReplaced: "{{name}}さんがファイル「{{file}}」を置き換えました",
      fileRenamed: "{{name}}さんがファイル「{{before}}」の名前を「{{file}}」に変更しました",
      fileMoved: "{{name}}さんがファイル「{{file}}」を移動しました",
      fileMovedToTop: "{{name}}さんがファイル「{{file}}」をプロジェクトの最上位に移動しました",
      fileMovedTo: "{{name}}さんがファイル「{{file}}」を{{place}}に移動しました",
      fileDeleted: "{{name}}さんがファイル「{{file}}」を削除しました",
      commentAdded: "{{name}}さんが{{document}}にコメントしました",
      commentReplied: "{{name}}さんが{{document}}のコメントに返信しました",
      commentResolved: "{{name}}さんが{{document}}のコメントを解決しました",
      commentReopened: "{{name}}さんが{{document}}のコメントを再開しました",
    },
    formerMember: "元メンバー",
    nothingChanged: "それ以降、ほかの人による変更はありません。",
    moreChanges_one: "ほか {{count}} 件を表示",
    moreChanges_other: "ほか {{count}} 件を表示",
    team: "チーム",
    teamText: "担当者を問わず、すべての言語でプロジェクトの未完了の作業です。",
    status: "プロジェクトの進み具合",
    statusIn: "{{language}}でのプロジェクトの進み具合",
    statusText: "ここではすべてのドキュメントを閲覧できます。それぞれの進み具合です。",
    statusFailed: "ドキュメントの進み具合を読み込めませんでした。",
    statusNone: "進み具合を報告しているドキュメントはまだありません。",
    complete_one: "{{total}} 件中 {{count}} 件が完了",
    complete_other: "{{total}} 件中 {{count}} 件が完了",
    documentComplete: "完了",
    documentDone: "{{percent}} 完了",
  },
  home: {
    firstTitle: "まだプロジェクトがありません",
    firstText: "プロジェクトを作成するか、別の Parison サーバーからエクスポートしたアーカイブをインポートしてください。",
  },
};
