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
 * The Japanese texts for the dialogs for documents and projects, and the data view.
 *
 * @packageDocumentation
 */

import type { DialogsCatalog } from "../catalog.ts";

/**
 * The Japanese dialogs texts.
 *
 * @remarks
 * Japanese has no plural forms; i18next uses the `_other` key for every count, so `_one` only exists to match the
 * shape of the English texts.
 */
export const dialogs: DialogsCatalog = {
  editor: {
    nameTaken: "「{{name}}」はこのフォルダーにすでにあります。",
    newDocument: "新規ドキュメント",
    newDocumentOf: "新規{{type}}",
    createsIn: "{{project}}の{{place}}に追加されます。",
    deleteTitle: "「{{name}}」を削除しますか？",
    deleteKind: "{{area}}の{{type}}です。直後に表示される通知から元に戻せます。",
    deleteKindOnly: "直後に表示される通知から元に戻せます。",
    deleteLostIn_one: "{{languages}}の{{count}} 件も一緒に削除されます。",
    deleteLostIn_other: "{{languages}}の{{count}} 件も一緒に削除されます。",
    deleteLostItems_one: "{{count}} 件も一緒に削除されます。",
    deleteLostItems_other: "{{count}} 件も一緒に削除されます。",
    deleteLostAll: "中身もすべて一緒に削除されます。",
    deleteAction: "「{{name}}」を削除",
    newName: "新しい名前",
    contentArea: "コンテンツ領域",
    documentType: "作成するもの",
    documentName: "名前",
    create: "作成",
    createOf: "{{type}}を作成",
    alreadyThere: "作成済み",
    onlyOne: "{{type}}はプロジェクトに1つだけです。このプロジェクトにはすでに「{{name}}」があります。",
    onlyOneInTrash: "{{type}}はプロジェクトに1つだけです。このプロジェクトの「{{name}}」はゴミ箱にあり、ゴミ箱を空にするまでその場所を保ちます。",
    onlyOneHidden: "{{type}}はプロジェクトに1つだけです。このプロジェクトには、あなたが開けない場所にすでにあります。",
    openExisting: "「{{name}}」を開く",
  },
  newProject: {
    importOr: "またはアーカイブから始める",
  },
  dataView: {
    noEditorTitle: "この内容にはまだエディターがありません",
    otherVersionTitle: "エディターがこのドキュメントにまだ合っていません",
    insteadTitle: "エディターの代わりにデータを表示しています",
    offTitle: "モジュールがオフの間は閲覧のみ",
    reason: "Parison にはこの種類の内容のエディターがないため、ここでは読むだけで、変更はできません。",
    headOnly: "ここにはヘッドだけが表示されます。このドキュメントはパーツに分けて保存されており、パーツはここでは省略されています。",
    showAs: "データの表示形式",
    outline: "アウトライン",
    json: "JSON",
    fields_one: "{{count}} 個のフィールド",
    fields_other: "{{count}} 個のフィールド",
    items_one: "{{count}} 件",
    items_other: "{{count}} 件",
    noFields: "フィールドなし",
    noItems: "項目なし",
    single: "単一の値",
    item: "項目 {{number}}",
    yes: "はい",
    no: "いいえ",
    empty: "空",
    emptyText: "空のテキスト",
    more_one: "残り {{total}} 件中 {{count}} 件を表示",
    more_other: "残り {{total}} 件中 {{count}} 件を表示",
  },
};
