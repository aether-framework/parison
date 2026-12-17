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
 * The Japanese texts for first-run setup and sign-in screens.
 *
 * @packageDocumentation
 */

import type { AccountCatalog } from "../catalog.ts";

/**
 * The Japanese account texts.
 *
 * @remarks
 * Japanese has no plural forms; i18next uses the `_other` key for every count, so `_one` only exists to match the
 * shape of the English texts.
 */
export const account: AccountCatalog = {
  setup: {
    title: "Parison のセットアップ",
    intro: "このサーバーにはまだアカウントがありません。最初の管理者を作成してください。ほかのメンバーはその後で招待できます。",
    username: "ログイン名",
    displayName: "表示名",
    password: "パスワード",
    submit: "管理者を作成",
    note: "次に、パスワードを失ったときに戻るためのコマンドを表示します。",
    displayNameHint: "あなたの変更の横に、チームに表示される名前です。",
    usernameHint: "サインインのときに入力します。名前から作られます。変えてもかまいません。",
    passwordHint: "12 文字以上。覚えやすい短い文がおすすめです。",
    publicUrlLocal: "このアドレスはこのコンピューターでしか開けません。招待リンクが届くよう、チームがアクセスできるアドレスにしてください。",
    publicUrl: "このサーバーのアドレス",
    publicUrlHint: "チームが Parison を開くアドレスです。招待リンクはこのアドレスで始まります。後から変更できます。",
    problems: {
      displayName: { missing: "チームに表示される名前を入力してください。" },
      username: {
        missing: "ログイン名を入力してください。",
        invalid: "英小文字、数字、「.」「_」「-」で 3〜32 文字にし、英小文字か数字で始めてください。",
      },
      password: { missing: "パスワードを決めてください。", short: "12 文字以上にしてください。" },
    },
  },
  recovery: {
    title: "戻るための手段を保管してください",
    intro: "サインインできなくなったときは、Parison を動かしているコンピューターでこのコマンドを実行してください。"
      + "新しいパスワードを設定できる一度限りのリンクが表示されます。このコマンドが表示されるのは今だけです。",
    stop: "内蔵データベースを使っている場合は、実行する前に Parison を停止してください。",
    copyFailed: "コピーできませんでした。コマンドを選択したので、Ctrl+C または ⌘C を押してください。",
    command: "復旧コマンド",
    copy: "コピー",
    copied: "コピーしました",
    note: "このサーバーに関するほかのメモと一緒に、1 年後でも見つかる場所に保管してください。",
    continue: "Parison へ進む",
  },
  login: {
    title: "Parison にサインイン",
    intro: "招待を受けたときに決めたログイン名とパスワードを入力してください。",
    username: "ログイン名",
    password: "パスワード",
    submit: "サインイン",
    help: "サインインできませんか？",
    noAccount: "アカウントがない場合：参加は招待制です。このサーバーの管理者に追加を頼んでください。",
    failed: "ログイン名またはパスワードが正しくないか、アカウントが無効になっています。",
  },
};
