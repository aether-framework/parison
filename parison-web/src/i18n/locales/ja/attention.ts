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
 * The Japanese texts of what needs attention: the problems checks found in a project's documents, in the project's
 * view, in a document's header and beside each document in the explorer.
 *
 * @packageDocumentation
 */

/**
 * The Japanese texts of what needs attention.
 */
export const attention = {
  attention: {
    title: "要確認",
    purpose: "{{project}}のドキュメントで見つかった問題です。保存のたびにチェックされます。ドキュメントで直すと、この一覧から消えます。",
    severity: {
      error: "エラー",
      warning: "警告",
      info: "メモ",
    },
    count_one: "問題 {{count}}件",
    count_other: "問題 {{count}}件",
    errors_one: "エラー {{count}}件",
    errors_other: "エラー {{count}}件",
    warnings_one: "警告 {{count}}件",
    warnings_other: "警告 {{count}}件",
    notes_one: "メモ {{count}}件",
    notes_other: "メモ {{count}}件",
    mark: "要確認：{{summary}}",
    checking: "最新の変更をチェックしています…",
    failed: "一覧を読み込めませんでした。最新ではない可能性があります。",
    retry: "再読み込み",
    empty: "確認が必要なものはありません",
    emptyHint: "チェックでドキュメントに問題が見つかると、こことドキュメントの横に表示されます。",
    open: "{{document}}を開く",
    at: "場所：{{place}}",
    header: {
      title: "このドキュメントの要確認",
      text: "このドキュメントを最後に保存したときのチェック結果です。",
      showAll: "要確認をすべて表示",
    },
  },
};
