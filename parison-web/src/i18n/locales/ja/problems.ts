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
 * The Japanese texts of what the server reports in typed form: paths beyond the limits on exported paths, and what an
 * import changed or left out.
 *
 * @packageDocumentation
 */

/**
 * The Japanese texts of typed problems and notes.
 */
export const problems = {
  problems: {
    path: {
      title: "Windows で展開できないパスがあります",
      intro: "次のパスは、エクスポートを Windows で展開するには深すぎるか長すぎます:",
      tooDeep: "{{value}}階層（上限 {{limit}}）",
      tooLong: "{{value}}文字（上限 {{limit}}）",
      more_one: "ほか {{count}} 件",
      more_other: "ほか {{count}} 件",
      exportAdvice: "名前を変えるか移動するか、プロジェクトの設定で上限を解除してから、もう一度エクスポートしてください。",
      changeAdvice: "短い名前か上の階層を選ぶか、プロジェクト管理者に上限の解除を頼んでください。",
    },
    notes: {
      title: "インポートで変わったこと",
      top: "プロジェクトの最上位",
      inFolder: "「{{path}}」",
      numbered: {
        folder: "{{place}}に「{{name}}」という名前のフォルダーが2つありました。後から来た方は「{{renamed}}」になりました。",
        document: "{{place}}に「{{name}}」という名前のドキュメントが2つありました。後から来た方は「{{renamed}}」になりました。",
        file: "{{place}}に「{{name}}」という名前のファイルが2つありました。後から来た方は「{{renamed}}」になりました。",
      },
      pinDropped: "「{{name}}」はアーカイブに含まれていないファイルの版を表示していました。そのため、アーカイブにある状態のファイルを表示します。",
      pathsUnresolved_one: "「{{name}}」はアップロードにないファイルを参照しています：{{paths}}。パスはそのまま残り、そこにファイルをアップロードすると表示されます。",
      pathsUnresolved_other: "「{{name}}」はアップロードにない{{count}}個のファイルを参照しています：{{paths}}。パスはそのまま残り、そこにファイルをアップロードすると表示されます。",
      referencesLeft_one: "「{{name}}」のテキストに、元のプロジェクトの項目が残っています：{{paths}}。参照を扱うモジュールが失敗したか、インストールされていません。正しい参照先を確認してください。",
      referencesLeft_other: "「{{name}}」のテキストに、元のプロジェクトの項目が{{count}}個残っています：{{paths}}。参照を扱うモジュールが失敗したか、インストールされていません。正しい参照先を確認してください。",
      restrictionDropped: "フォルダー「{{folder}}」は元のプロジェクトで制限されていました。このプロジェクトでフォルダーを制限できるのはオーナーと管理者だけなので、プロジェクトのロールどおりに公開されています。",
      accessLeftOut_one: "フォルダー「{{folder}}」は制限されたままですが、{{who}}はこのプロジェクトにロールがないため外されました。ロールを与えてから、フォルダーのアクセスに改めて追加してください。",
      accessLeftOut_other: "フォルダー「{{folder}}」は制限されたままですが、{{who}}はこのプロジェクトにロールがないため外されました。ロールを与えてから、フォルダーのアクセスに改めて追加してください。",
      team: "チーム「{{name}}」",
      person: "「{{name}}」",
    },
  },
};
