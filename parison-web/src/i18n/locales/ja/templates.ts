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
 * The Japanese texts of folder templates: the Server place and the step of creating a project.
 *
 * @packageDocumentation
 */

/**
 * The Japanese folder template texts.
 */
export const templates = {
  templates: {
  "place": "テンプレート",
  "title": "フォルダーテンプレート",
  "purpose": "新しいプロジェクトが最初に持てるフォルダー。アップロードしたものと、モジュールに含まれるもの。",
  "upload": "テンプレートをアップロード",
  "uploaded": "{{name}} をアップロードしました。新しいプロジェクトに提供されます。",
  "replaced": "{{name}} を更新しました。",
  "deleted": "{{name}} を削除しました。これから始めたプロジェクトのフォルダーはそのまま残ります。",
  "readAgain": "もう一度読み込む",
  "otherFile": "別のファイルを選ぶ",
  "dismiss": "閉じる",
  "uploadedTitle": "アップロード済み",
  "noneUploaded": "アップロードされたテンプレートはまだありません",
  "noneUploadedHint": "プロジェクトの最初のフォルダーを書いた YAML ファイルを作って、アップロードしてください。",
  "shippedTitle": "モジュールから",
  "shippedHint": "モジュールに含まれるテンプレートです。削除はできませんが、提供をやめられます。",
  "fromModule": "{{module}} から",
  "changedAt": "{{time}} に変更",
  "changedBy": "{{name}} が {{time}} に変更",
  "folderCount_one": "フォルダー {{count}} 個",
  "folderCount_other": "フォルダー {{count}} 個",
  "offered": "提供中",
  "notOffered": "提供していません",
  "turnOff": "提供をやめる",
  "turnOn": "提供する",
  "turnOffNamed": "{{name}} の提供をやめる",
  "turnOnNamed": "{{name}} を提供する",
  "replace": "置き換える",
  "replaceNamed": "{{name}} を別のファイルで置き換える",
  "delete": "削除",
  "deleteNamed": "{{name}} を削除",
  "deleteTitle": "{{name}} を削除しますか？",
  "deleteText": "新しいプロジェクトはこのテンプレートから始められなくなります。これから始めたプロジェクトのフォルダーはそのまま残ります。",
  "writing": "テンプレートの書き方",
  "writingHint": "この行をファイルの先頭に置くと、YAML プラグインを入れた VS Code や IntelliJ IDEA が書いている間にチェックします。",
  "schemaLine": "テンプレートの 1 行目",
  "copy": "コピー",
  "copied": "コピーしました",
  "writingMore": "スキーマにはすべての項目とそのルールがあります。",
  "schemaLink": "スキーマを開く",
  "more_one": "ほかにフォルダー {{count}} 個",
  "more_other": "ほかにフォルダー {{count}} 個",
  "problems_one": "このテンプレートはまだ使えません：問題 {{count}} 件",
  "problems_other": "このテンプレートはまだ使えません：問題 {{count}} 件",
  "problemsIn_one": "{{file}} はまだ使えません：問題 {{count}} 件",
  "problemsIn_other": "{{file}} はまだ使えません：問題 {{count}} 件",
  "at": "{{line}} 行 {{column}} 列",
  "type": {
    "mapping": "項目",
    "list": "リスト",
    "text": "テキスト",
    "number": "数値",
    "yes-no": "はい／いいえ",
    "nothing": "空",
    "tagged": "独自のタグ付きの値"
  },
  "problem": {
    "syntax": "ここは正しい YAML ではありません（{{detail}}）。インデントとコロンを確認してください。",
    "encoding": "ファイルが UTF-8 で保存されていません。UTF-8 で保存して、もう一度読み込んでください。",
    "too-large": "ファイルは {{bytes}} バイトです。テンプレートは {{max}} バイトまでです。",
    "empty": "ファイルにテンプレートがありません。少なくとも名前とフォルダーを書いてください。",
    "anchor": "テンプレートではアンカーとエイリアス（& と *）は使えません。必要な場所に値を書いてください。",
    "wrong-type": "ここには{{expected}}が必要ですが、{{found}}があります。",
    "wrong-type-quote": "ここには{{expected}}が必要ですが、{{found}}があります。値を引用符で囲んでください。",
    "unknown-field": "{{field}} はテンプレートの項目ではありません。ここで使える項目：{{allowed}}",
    "unknown-field-suggestion": "{{field}} はテンプレートの項目ではありません。{{suggestion}} のことですか？",
    "missing-field": "ここに {{field}} がありません。必須の項目です。",
    "duplicate-field": "{{field}} が 2 回書かれています。{{firstLine}} 行目にすでにあります。",
    "format-unsupported": "この Parison が読めるのは形式 {{supported}} で、{{found}} ではありません。",
    "list-empty": "テンプレートにフォルダーがありません。folders の下に少なくとも 1 つ書いてください。",
    "text-blank": "このテキストは空です。何か書くか、項目を消してください。",
    "text-too-long": "このテキストは {{length}} 文字です。ここでは {{max}} 文字までです。",
    "text-control": "このテキストに改行かタブがあります。1 行で書いてください。",
    "name-space-at-end": "フォルダー名の最初と最後に空白は使えません。",
    "name-separator": "フォルダー名に {{character}} は使えません。フォルダーの区切りになるためです。内側のフォルダーは folders の下に書いてください。",
    "name-dots": "フォルダー名をドットだけにはできません。",
    "name-taken": "「{{name}}」はここですでに {{firstLine}} 行目のフォルダーが使っています。同じ場所の名前は大文字と小文字以外でも違う必要があります。",
    "name-taken-language": "{{language}} では「{{name}}」はここですでに {{firstLine}} 行目のフォルダーが使っています。",
    "language-tag": "「{{tag}}」は言語タグではありません。de、ja、pt-BR のようなタグを使ってください。",
    "language-duplicate": "{{first}} と {{tag}} は同じ言語です。1 つだけ残してください。",
    "translation-empty": "この翻訳には何もありません。名前か説明、または両方を書いてください。",
    "translation-without-default": "この翻訳には説明がありますが、テンプレートに翻訳元の説明がありません。テンプレートに説明を書いてください。",
    "too-deep": "このフォルダーは {{depth}} 階層の深さです。Windows でもエクスポートが使えるよう、テンプレートは {{max}} 階層までです。",
    "too-many-folders": "テンプレートのフォルダーは {{max}} 個までです。",
    "module-id": "「{{id}}」はモジュール ID ではありません。モジュール ID は acme.tilemap のような形です。",
    "module-duplicate": "{{id}} が 2 回書かれています。{{firstLine}} 行目にすでにあります。",
    "too-many-modules": "1 つのフォルダーに書けるモジュールは {{max}} 個までです。",
    "path-too-long": "このフォルダーのパスはエクスポートで {{length}} 文字になります。プロジェクトでは {{max}} 文字までです。途中の名前を短くしてください。",
    "path-too-long-language": "{{language}} では、このフォルダーのパスはエクスポートで {{length}} 文字になります。プロジェクトでは {{max}} 文字までです。"
  },
  "step": {
    "title": "{{project}} はどのフォルダーから始めますか？",
    "intro": "空から始めて必要に応じてフォルダーを作るか、チームですでに使っている構成から始めます。",
    "empty": "空から始める",
    "emptyHint": "まだフォルダーはありません。必要になったらエクスプローラーで作れます。",
    "own": "自分のテンプレートファイル",
    "ownHint": "フォルダーを書いた YAML ファイル。このプロジェクト専用です",
    "chooseFile": "ファイルを選ぶ",
    "ownMissing": "テンプレートファイルを選ぶか、空から始めてください。",
    "ownAbout": "ファイルはこのプロジェクトにだけ使われます。エディターで直したら、ここでもう一度読み込んでください。",
    "fromFile": "テンプレートファイルから始める"
  }
},
};
