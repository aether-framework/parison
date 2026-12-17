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
 * The Japanese texts for second factors and passkeys.
 *
 * @packageDocumentation
 */

import type { SecurityCatalog } from "../catalog.ts";

/**
 * The Japanese security texts.
 */
export const security: SecurityCatalog = {
  secondStep: {
    title: "本人確認",
    intro: "{{name}} としてサインインしています。",
    ended: "サインインに時間がかかりすぎたか、間違ったコードが多すぎました。もう一度パスワードを入力してください。",
    notYou: "別の人ですか？",
    startOver: "最初からやり直す",
    totpLabel: "認証アプリのコード",
    totpHint: "6 桁の数字です。アプリは 30 秒ごとに新しいコードを表示します。",
    recoveryLabel: "リカバリーコード",
    recoveryHint: "各コードは 1 回だけ使えます。ハイフンはあってもなくてもかまいません。",
    passkeyText: "このデバイスかスマートフォンのパスキーを使います。",
    canceled: "キャンセルしました。もう一度試すか、下から別の方法を選んでください。",
    usePasskey: "パスキーを使う",
    submit: "サインイン",
    switch: {
      TOTP: "認証アプリを使う",
      PASSKEY: "パスキーを使う",
      RECOVERY_CODE: "リカバリーコードを使う",
    },
    lostAll: "どれも手元にない場合は、このサーバーの管理者が 2段階認証を削除できます。",
  },
  setUpStep: {
    title: "2段階認証を設定する",
    intro: "{{name}} としてサインインしています。このサーバーではパスワードに加えて 2段階認証が必要です。設定は 1 分ほどで終わります。",
    choose: "2段階認証の方法を選ぶ",
    nothingPossible: "このブラウザーでは、このサーバーが受け付ける 2段階認証を設定できません。別のブラウザーをお試しください。",
    TOTP: {
      name: "認証アプリ",
      text: "スマートフォンのアプリに表示される 6 桁のコード。",
    },
    PASSKEY: {
      name: "パスキー",
      text: "指紋、顔、またはデバイスの PIN。このデバイスでもスマートフォンでも使えます。",
    },
    totpSubmit: "オンにしてサインイン",
    passkeySubmit: "パスキーを作成してサインイン",
    codesTitle: "リカバリーコードを保管してください",
    codesIntro: "スマートフォンやパスキーをなくしたときは、リカバリーコードでサインインできます。",
    codesNote: "このコードが表示されるのは今だけです。新しいコードは「あなたのアカウント」で作成できます。",
    continue: "Parison に進む",
    change: "変更",
  },
  factors: {
    deviceLabel: "{{system}} の {{browser}}",
    passkeyName: "パスキーの名前",
    passkeyNamePlaceholder: "例：仕事用ノート PC",
    passkeyNameHint: "あとでパスキーを見分けられるようにするためです。",
    canceled: "キャンセルしました。何も変更されていません。",
    nothingSaved: "キャンセルしました。何も保存されていません。",
    scanStep: "1. 認証アプリでこのコードを読み取る",
    typeStep: "1. このキーを認証アプリに追加",
    keyOnlyLabel: "キー",
    qrLabel: "認証アプリ用の QR コード",
    keyLabel: "またはこのキーを入力",
    keyCopy: "コピー",
    keyCopied: "コピーしました",
    openInApp: "このスマートフォンで見ていますか？ 認証アプリで開く",
    codeStep: "2. アプリに表示されたコードを入力",
    code: "6 桁のコード",
    codesFileHeading: "Parison リカバリーコード",
    codesIntro_one: "コードは 1 回だけ使えます。サインインに使うスマートフォンではなく、パスワードと同じ場所に保管してください。",
    codesIntro_other: "{{count}} 個のコードはそれぞれ 1 回だけ使えます。サインインに使うスマートフォンではなく、パスワードと同じ場所に保管してください。",
    codesLabel: "リカバリーコード",
    codesCopy: "すべてコピー",
    codesCopied: "コピーしました",
    codesSave: "テキストファイルとして保存",
    codesSaved: "保存しました",
  },
  confirmIdentity: {
    title: "本人確認",
    description: "重要な変更なので、Parison はもう一度本人かどうかを確認します。",
    wrong: "一致しませんでした。もう一度お試しください。",
    usePasskey: "パスキーを使う",
    confirm: "確認",
    password: "パスワード",
    passkeyText: "このデバイスかスマートフォンのパスキーを使います。",
    switch: {
      passkey: "パスキーを使う",
      password: "パスワードを使う",
      code: "認証アプリのコードを使う",
    },
  },
  accountSecurity: {
    title: "サインインとセキュリティ",
    hint: "2段階認証があれば、パスワードを知られてもアカウントは守られます。",
    standing: {
      due: "{{time}} までに 2段階認証を設定してください。それ以降はサインイン時に設定を求められます。",
      required: "このサーバーの求めどおり、アカウントに 2段階認証が設定されています。",
      protected: "アカウントに 2段階認証が設定されています。パスワードだけではサインインできません。",
      passwordOnly: "アカウントを守っているのはパスワードだけです。",
    },
    totp: "認証アプリ",
    totpOn: "オン",
    totpSince: "{{time}} からオン",
    totpOff: "パスワードのあとに、スマートフォンのアプリに表示される 6 桁のコードを入力します。",
    totpSetUp: "設定",
    totpTurnOn: "オンにする",
    totpTurnedOn: "認証アプリをオンにしました",
    totpRemoveTitle: "認証アプリをオフにしますか？",
    totpRemoveText: "サインイン時にアプリのコードを求められなくなります。",
    totpRemoveConfirm: "オフにする",
    totpRemoved: "認証アプリをオフにしました",
    passkeys: "パスキー",
    passkeysNone: "パスワードを入力する代わりに、指紋、顔、またはデバイスの PIN でサインインできます。",
    passkeyAdd: "パスキーを追加",
    passkeysUnavailable: "パスキーにはこのサーバーのアドレスが必要です。管理者が「サーバー設定」で設定します。",
    passkeysUnsupported: "このブラウザーではパスキーを作成できません。",
    passkeyCreate: "パスキーを作成",
    passkeyAdded: "{{name}} を追加しました",
    passkeyRemoveTitle: "{{name}} を削除しますか？",
    passkeyRemoveText: "{{name}} でサインインできなくなります。",
    passkeyRemoveConfirm: "パスキーを削除",
    passkeyRemoved: "{{name}} を削除しました",
    passkeyRemovedUnnamed: "パスキーを削除しました",
    passkeyLine: "追加 {{added}} · 最終使用 {{used}}",
    passkeyUsed: "最終使用 {{used}}",
    neverUsed: "なし",
    rename: "名前を変更",
    renameNamed: "{{name}} の名前を変更",
    remove: "削除",
    removeNamed: "{{name}} を削除",
    codes: "リカバリーコード",
    codesNone: "まだありません。スマートフォンやパスキーをなくしてもサインインできるように作成してください。",
    codesLater: "最初の 2段階認証を設定すると作成されます。",
    codesFew_one: "{{total}} 個中、残りは {{count}} 個だけです。なくなる前に新しいコードを作成してください。",
    codesFew_other: "{{total}} 個中、残りは {{count}} 個だけです。なくなる前に新しいコードを作成してください。",
    codesLeft_one: "{{total}} 個中 {{count}} 個が残っています（{{made}}に作成）",
    codesLeft_other: "{{total}} 個中 {{count}} 個が残っています（{{made}}に作成）",
    codesMake: "コードを作成",
    codesNew: "新しいコードを作成",
    codesNewTitle: "新しいリカバリーコードを作成しますか？",
    codesNewText: "今のリカバリーコードはすぐに使えなくなります。",
    codesNewConfirm: "新しいコードを作成",
    codesKept: "保管しました",
  },
  secondFactorNotice: {
    text: "このサーバーでは、{{time}} までに 2段階認証の設定が必要です。",
    setUp: "設定する",
  },
  secondFactorRemoval: {
    action: "2段階認証を削除…",
    title: "{{name}} さんの 2段階認証を削除しますか？",
    text: "スマートフォンやパスキーをなくし、リカバリーコードも残っていない人のための操作です。本当に {{name}} さん本人からの依頼か確かめてください。",
    consequence: "認証アプリ、リカバリーコード、パスキーが削除されます。パスワードでサインインし、新しい 2段階認証を設定できます。",
    consequenceNoPassword: "認証アプリ、リカバリーコード、パスキーが削除されます。パスワードがないため、サインインにはリセットリンクが必要です。続けてリンクを作成します。",
    confirm: "2段階認証を削除",
    done: "{{name}} さんの 2段階認証を削除しました",
    confirmAndLink: "削除してリンクを作成",
  },
  secondFactorPolicy: {
    title: "2段階認証",
    hint: "パスワードに加えて、認証アプリまたはパスキーを必須にするかどうか。",
    who: "必須にする対象",
    options: {
      NOBODY: "なし",
      ADMINISTRATORS: "管理者",
      EVERYONE: "全員",
    },
    descriptions: {
      NOBODY: "各自が自分のアカウントでオンにできます。",
      ADMINISTRATORS: "サーバーの管理者は設定が必要です。",
      EVERYONE: "全員が設定する必要があります。",
    },
    grace: "設定までの猶予（時間）",
    graceHint_one: "{{count}} 時間後から、サインイン時に設定を求めます。",
    graceHint_other: "{{count}} 時間後から、サインイン時に設定を求めます。",
    graceInvalid: "0 から 720 時間で入力してください。",
    graceBlocked: "先に設定までの時間を直してください。",
    providers: "会社のシングルサインオンなどのプロバイダーでサインインする人は、代わりにそのプロバイダーの 2段階認証を使います。",
    save: "ルールを保存",
    saved: "2段階認証のルールを保存しました",
    graceNow: "次回のサインインから求めます。",
    affects_one: "2段階認証のない {{count}} 人が対象です：{{names}}。",
    affects_other: "2段階認証のない {{count}} 人が対象です：{{names}}。",
    affectsMore_one: "ほか {{count}} 人",
    affectsMore_other: "ほか {{count}} 人",
    you: "あなた",
    affectsNobody: "対象の全員がすでに 2段階認証を設定しています。",
    youOnly: "対象はあなただけです。あなたはまだ 2段階認証を設定していません。",
    youToo: "あなたもまだ設定していません。",
    setUpYours: "アカウントで設定する",
    affectsNow: "次のサインインで設定を求めます。",
    affectsGrace_one: "次のサインインから {{count}} 時間の猶予があります。",
    affectsGrace_other: "次のサインインから {{count}} 時間の猶予があります。",
  },
  passkeySignIn: {
    button: "パスキーでサインイン",
    canceled: "キャンセルしました。パスワードでサインインするか、もう一度パスキーをお試しください。",
    failed: "このパスキーは、このサーバーのどのアカウントにも属していません。",
  },
  joinPasskey: {
    text: "ブラウザーがパスキーを作成し、このデバイスかスマートフォンに保存します。指紋、顔、またはデバイスの PIN でサインインします。",
    submit: "パスキーを作成して参加",
    introOne: "{{displayName}} として、ログイン名 {{username}} で参加します。パスキーを作成して参加を完了してください。",
  },
};
