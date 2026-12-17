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
 * The Japanese texts of files: uploading them, a file's tab with its revisions, and the picker modules open.
 *
 * @packageDocumentation
 */

/**
 * The Japanese texts of files.
 */
export const files = {
  files: {
    upload: {
      unreadableMany_other: "{{count}}個のファイルは名前どおりの画像として読めないため、通常のファイルとして保管します。",
      unreadableMany_one: "{{count}}個のファイルは名前どおりの画像として読めないため、通常のファイルとして保管します。",
      unreadable: "「{{name}}」は{{kind}}画像として読めないため、通常のファイルとして保管します。",
      foldersSkipped_other: "{{count}}個のフォルダーは除外しました。中のファイルをドロップしてください。",
      foldersSkipped_one: "{{count}}個のフォルダーは除外しました。中のファイルをドロップしてください。",
      tooMuch: "これらのファイルは合計で1回のアップロードの上限（1 GB）を超えています。分けてアップロードしてください。",
      tooMany: "{{count}}個のファイルは1回のアップロードの上限（{{max}}個）を超えています。分けてアップロードしてください。",
      canceled: "{{where}}へのアップロードをキャンセルしました。何も追加されていません。",
      cancelNamed: "{{what}}のアップロードをキャンセル",
      cancel: "キャンセル",
      notInTypes: "種類別の表示にはアップロード先のフォルダーがありません。ファイルをドロップするにはフォルダー表示に切り替えてください。",
      commandMenuTop: "最上位にファイルをアップロード…",
      command: "ファイルをアップロード",
      commandIn: "{{folder}}にファイルをアップロード",
      commandMenu: "ここにファイルをアップロード…",
      dropHere: "ドロップすると{{folder}}にアップロードします",
      cannotHere: "{{folder}}にはファイルを追加できません",
      top: "プロジェクトの最上位",
      listLabel: "アップロード",
      files_one: "{{count}} 個のファイル",
      files_other: "{{count}} 個のファイル",
      sending: "{{what}}を{{where}}にアップロードしています",
      checking: "{{where}}で{{what}}を確認しています…",
      show: "表示",
      doneOne: "「{{name}}」を{{where}}にアップロードしました。",
      doneMany_one: "{{count}} 個のファイルを{{where}}にアップロードしました。",
      doneMany_other: "{{count}} 個のファイルを{{where}}にアップロードしました。",
      refused: "「{{name}}」はアップロードされなかったため、何も追加されていません。{{why}}",
      failed: "アップロードできませんでした。接続を確認して、もう一度お試しください。",
    },
    drop: {
      notHere: "ファイルをドロップするには、ドキュメントかファイルを開くか、エクスプローラーのフォルダーにドロップしてください。",
      cannotReplace: "「{{name}}」は置き換えられません。",
      upload: "ドロップすると{{where}}にアップロードします",
      replaceOne: "「{{name}}」を置き換えるにはファイルを1つだけドロップしてください。",
      replace: "ドロップすると「{{name}}」を置き換えます",
    },
    view: {
      backFailed: "「{{name}}」を元に戻せませんでした。{{why}}",
      backAgain: "「{{name}}」の第{{number}}版が再び現在の版になりました。",
      downloadNamed: "第{{number}}版をダウンロード",
      restoreNamed: "第{{number}}版を現在の版にする",
      compareNamed: "第{{number}}版を現在の版と比較",
      uploadedAs: "{{name}}としてアップロード",
      sameAs: "第{{number}}版と同じ",
      notFound: "このファイルは存在しないか、表示する権限がありません。",
      changed: "{{time}}に変更",
      replace: "置き換え…",
      play: "再生",
      pause: "一時停止",
      stageRegion: "画像",
      stageSound: "サウンド",
      length: "長さ",
      notPlayable: "このリビジョンは再生できるサウンドではありません。ダウンロードはできます。",
      aside: "このファイルについて",
      details: "詳細",
      where: "フォルダー",
      pixels: "サイズ",
      frames: "フレーム数",
      size: "ファイルサイズ",
      kind: "種類",
      kinds: {
        svg: "ベクター画像（SVG）",
        png: "PNG 画像",
        jpeg: "JPEG 画像",
        gif: "GIF 画像",
        webp: "WebP 画像",
        wav: "サウンド（WAV）",
        ogg: "サウンド（Ogg）",
        mp3: "サウンド（MP3）",
        extension: "{{extension}} ファイル",
        other: "ファイル",
      },
      usedIn: "使っているドキュメント",
      revisionsCommand: "版…",
      loadingRevisions: "版を読み込んでいます…",
      revision: "第 {{number}} 版",
      currentRevision: "第 {{number}} 版（現在）",
      addedBy: "{{name}}、{{time}}",
      someone: "以前のメンバー",
      show: "{{revision}}を表示",
      compare: "比較",
      restore: "現在の版にする",
      restored: "「{{name}}」の第 {{number}} 版を新しい版として現在の版に戻しました。",
      showing: "{{count}} 版のうち第 {{number}} 版を表示しています。",
      backToCurrent: "現在の版に戻る",
      compareHow: "比較の方法",
      sideBySide: "並べて表示",
      swipeMode: "スワイプ",
      endCompare: "比較を終了",
      swipe: "版の間をスワイプ",
      swipeValue: "{{first}} {{percent}} %、残りは{{second}}",
      zoomIn: "拡大",
      zoomOut: "縮小",
      fit: "ウィンドウに合わせる",
      actualSize: "実際のサイズ",
      zoomIs: "ズーム",
      zoomKeys: "+ と − で拡大縮小、0 で全体表示、1 で実際のサイズ",
      stage: "{{name}}（{{zoom}}）",
      otherText: "Parison はこのファイルを版ごとに保管し、そのままエクスポートしますが、表示はできません。",
      svgText: "SVG ファイルはダウンロードで提供します。Parison は版ごとに保管し、そのままエクスポートします。",
    },
    picker: {
      px: "{{width}} × {{height}} px",
      svg: "SVG（ダウンロードのみ）",
      titleImage: "画像を選択",
      titleSound: "サウンドを選択",
      descriptionSound: "{{module}} 用: このプロジェクトのサウンド（WAV、Ogg、MP3）。使えないファイルは理由とともに表示されます。",
      notSound: "再生できるサウンドではありません",
      titleFile: "ファイルを選択",
      descriptionImage: "{{module}}用：このプロジェクトの画像です。使えないファイルは理由とともに表示します。",
      descriptionFile: "{{module}}用：このプロジェクトのファイルです。",
      search: "ファイルを検索",
      searchPlaceholder: "プロジェクト全体を検索",
      upload: "アップロード…",
      where: "フォルダー",
      top: "プロジェクト",
      results: "検索結果",
      listLabel: "{{place}}のファイル",
      found_one: "「{{query}}」に一致するファイルが {{count}} 個あります。",
      found_other: "「{{query}}」に一致するファイルが {{count}} 個あります。",
      noMatch: "「{{query}}」に一致するファイルはありません。",
      empty: "まだ何もありません。",
      emptyUpload: "まだ何もありません。このフォルダーにファイルをアップロードするか、別のフォルダーを開いてください。",
      folder: "フォルダー",
      current: "現在",
      notImage: "画像ではありません",
      wrongType: "この欄では使えない種類です",
      cancel: "キャンセル",
      choose: "選択",
      chooseNamed: "「{{name}}」を選択",
    },
  },
};
