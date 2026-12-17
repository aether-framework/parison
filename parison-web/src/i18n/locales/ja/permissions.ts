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
 * The Japanese texts of what a person or a team may do in a project, module by module, and of what agents may do
 * there.
 *
 * @remarks
 * Japanese has no plural forms; i18next uses the `_other` key for every count, so `_one` only exists to match the
 * English keys.
 *
 * @packageDocumentation
 */

/**
 * The Japanese permission texts.
 */
export const permissions = {
  permissions: {
    can: {
      ask: "{{name}} はここで何ができる？",
      askTeam: "チーム {{team}} はここで何ができる？",
      role: "{{name}} はこのプロジェクトで{{role}}として作業しています。",
      roleTeam: "このチームは{{role}}として作業しています。",
      exempt: "{{role}}として、{{name}} はここですべてを行えます。ルールはオーナーと管理者を制限しません。",
      exemptTeam: "{{role}}として、このチームはここですべてを行えます。ルールはオーナーと管理者を制限しません。",
      noModules: "このプロジェクトではまだモジュールがオンになっていません。",
      kinds: {
        change: "変更できる",
        read: "閲覧のみ",
        none: "見えない",
      },
      only: "{{values}} のみ",
      onlyScope: "{{scope}}：{{values}} のみ",
      teamsToo_one: "{{name}} はチーム {{teams}} を通じても作業しています。チームが与える権限は「チーム」でチームごとに制限します。",
      teamsToo_other: "{{name}} はチーム {{teams}} を通じても作業しています。チームが与える権限は「チーム」でチームごとに制限します。",
      teamMore: "メンバー自身のロールや別のチームが、より多くを与えることがあります。",
    },
    narrow: {
      title: "制限する",
      hint: "ルールは取り除くだけです。各ルールは、{{name}} 自身のロール（{{role}}）が1つのモジュールで与える権限を狭めます。",
      hintTeam: "ルールは取り除くだけです。各ルールは、チームのロール（{{role}}）がメンバーに1つのモジュールで与える権限を狭めます。",
      exempt: "オーナーと管理者は制限できません。{{name}} を制限するには、先に低いロールにしてください。",
      viaTeamsOnly: "{{name}} はチームを通じてのみ作業しているため、「チーム」でチームごとに制限します。",
      moduleOf: "{{module}} で {{name}} ができること",
      options: {
        change: "変更できる",
        changeHint: "ロールが許す範囲で",
        see: "見える",
        seeHint: "ロールが許す範囲で",
        read: "閲覧のみ",
        readHint: "すべて開けるが、何も変更しない",
        none: "見えない",
        noneHint: "このモジュールのドキュメントは表示されません",
      },
      languages: "言語",
      limit: "特定の{{scope}}のみ",
      limitHint: "{{module}} はすべて閲覧でき、変更は選んだものだけです。",
      values: "{{name}} が {{module}} で変更できる{{scope}}",
      empty: "何も選ばないと、{{name}} は {{module}} を閲覧のみになります。",
      noValues: "{{module}} にはまだ選べるものがありません。",
      changed: {
        CHANGE: "{{name}} は再び {{module}} を変更できます。",
        READ: "{{name}} は {{module}} を閲覧のみになりました。",
        NONE: "{{name}} には {{module}} が見えなくなりました。",
      },
      undo: "元に戻す",
      busy: "別の変更を保存中です。",
    },
    agentPolicy: {
      title: "エージェント",
      hint: "エージェントは1人のユーザーのために働き、そのユーザー以上のことは決してできません。ここでの設定は、ユーザーが何を許可していても、このプロジェクトのすべてのエージェントに適用されます。",
      off: "このプロジェクトではエージェントがオフです。ここでの設定はオンになったときに適用されます。",
      ownersOnly: "これを変更できるのはプロジェクトのオーナーだけです。",
      mode: "エージェントがここで何かを変更するとき",
      modes: {
        ACCEPT_ALL: {
          label: "ユーザーが決める",
          hint: "エージェントは接続が許す範囲で保存し、接続が求める場合のみ提案します。",
        },
        SUGGEST_PER_AREA: {
          label: "削除は常に承認待ち",
          hint: "削除は提案になります。それ以外は接続ごとに領域単位で決まります。",
        },
        SUGGEST_DELICATE: {
          label: "新規追加のみ保存",
          hint: "追加は保存されます。既存のものの変更や削除は提案になります。",
        },
        SUGGEST_FIRST: {
          label: "エージェントは提案のみ",
          hint: "誰かが承認するまで何も変わりません。",
        },
      },
      actionsTitle: "エージェントがここでできること",
      actions: {
        READ: "閲覧",
        ADD: "追加",
        CHANGE: "変更",
        DELETE: "削除",
        COMMENT: "コメント",
      },
      actionHints: {
        READ: "常に有効：エージェントは作業対象を見る必要があります。",
        ADD: "新しいドキュメント、エントリー、オブジェクト。",
        CHANGE: "既存のものを編集します。",
        DELETE: "ドキュメント、エントリー、オブジェクトを削除します。",
        COMMENT: "人に向けてコメントを残します。",
      },
      verbs: {
        READ: "閲覧",
        ADD: "追加",
        CHANGE: "変更",
        DELETE: "削除",
        COMMENT: "コメント",
      },
      mayDo: "エージェントはここで{{actions}}ができます。",
      acceptByOther: "エージェントの提案は別の人が承認する",
      acceptByOtherHint: "エージェントの背後にいるユーザーは、その提案を自分で承認できません。",
      acceptByOtherOn: "エージェントの提案は、そのユーザー以外の人が承認します。",
      newWriteTools: "モジュールが後から追加する書き込みツールをすぐ使えるようにする",
      newWriteToolsHint: "オフ：新しい書き込みツールは、各エージェントのユーザーが許可するまで待ちます。読み取りツールは常に使えます。",
      newWriteToolsOn: "モジュールが後から追加する書き込みツールは、すべてのエージェントですぐに使えます。",
      saved: "{{project}} のエージェント：{{mode}}。",
      undo: "元に戻す",
    },
  },
};
