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
 * The strings about strings that belong to another module's document and about picking a speaker, in English, German
 * and Japanese.
 *
 * @remarks
 * Composed under `owned` in `../messages.ts`. `owner` is the name of the document a string belongs to, such as a
 * character, and `module` the name of its module; neither is ever an id, so a sentence without a known name has a
 * form of its own.
 *
 * @packageDocumentation
 */

/**
 * The strings of owned strings and of the speaker field, by language.
 */
export const OWNED = {
  en: {
    lock: "Belongs to {{owner}} in {{module}}. The key stays, and the string goes only together with {{owner}}.",
    lockNoModule: "Belongs to {{owner}}. The key stays, and the string goes only together with {{owner}}.",
    lockUnknown: "Belongs to a document in {{module}}. The key stays, and the string goes only together with that document.",
    lockUnknownNoModule: "Belongs to another document. The key stays, and the string goes only together with that document.",
    retired: "{{owner}} was deleted. The string comes back if {{owner}} is restored.",
    retiredUnknown: "Its document was deleted. The string comes back if the document is restored.",
    lineGone: "{{owner}} no longer has this line. The string comes back if the line is brought back there.",
    lineGoneUnknown: "Its document no longer has this line. The string comes back if the line is brought back there.",
    removed: "{{owner}} was deleted for good. The string stays so that its words can still be read.",
    removedUnknown: "Its document was deleted for good. The string stays so that its words can still be read.",
    context: "Where it is said",
    fromDocument: "Comes from the document and is changed there.",
    speakerNone: "No speaker",
    speakerTyped: "Typed name",
    speakerMissing: "Not among the choices",
    open: "Open {{owner}}",
    openUnknown: "Open its document",
  },
  de: {
    lock: "Gehört zu {{owner}} in {{module}}. Der Schlüssel bleibt, und der Text geht nur zusammen mit {{owner}}.",
    lockNoModule: "Gehört zu {{owner}}. Der Schlüssel bleibt, und der Text geht nur zusammen mit {{owner}}.",
    lockUnknown: "Gehört zu einem Dokument in {{module}}. Der Schlüssel bleibt, und der Text geht nur zusammen mit diesem Dokument.",
    lockUnknownNoModule: "Gehört zu einem anderen Dokument. Der Schlüssel bleibt, und der Text geht nur zusammen mit diesem Dokument.",
    retired: "{{owner}} wurde gelöscht. Der Text kommt zurück, wenn {{owner}} wiederhergestellt wird.",
    retiredUnknown: "Sein Dokument wurde gelöscht. Der Text kommt zurück, wenn das Dokument wiederhergestellt wird.",
    lineGone: "{{owner}} hat diese Zeile nicht mehr. Der Text kommt zurück, wenn die Zeile dort zurückgeholt wird.",
    lineGoneUnknown: "Sein Dokument hat diese Zeile nicht mehr. Der Text kommt zurück, wenn die Zeile dort zurückgeholt wird.",
    removed: "{{owner}} wurde endgültig gelöscht. Der Text bleibt, damit man ihn noch lesen kann.",
    removedUnknown: "Sein Dokument wurde endgültig gelöscht. Der Text bleibt, damit man ihn noch lesen kann.",
    context: "Wo er gesagt wird",
    fromDocument: "Kommt aus dem Dokument und wird dort geändert.",
    speakerNone: "Kein Sprecher",
    speakerTyped: "Eingetippter Name",
    speakerMissing: "Nicht unter den Vorschlägen",
    open: "{{owner}} öffnen",
    openUnknown: "Sein Dokument öffnen",
  },
  ja: {
    lock: "{{module}} の {{owner}} のテキストです。キーは変わらず、{{owner}} と一緒にのみ削除されます。",
    lockNoModule: "{{owner}} のテキストです。キーは変わらず、{{owner}} と一緒にのみ削除されます。",
    lockUnknown: "{{module}} のドキュメントのテキストです。キーは変わらず、そのドキュメントと一緒にのみ削除されます。",
    lockUnknownNoModule: "別のドキュメントのテキストです。キーは変わらず、そのドキュメントと一緒にのみ削除されます。",
    retired: "{{owner}} は削除されました。{{owner}} が復元されると、このテキストも戻ります。",
    retiredUnknown: "このドキュメントは削除されました。復元されると、このテキストも戻ります。",
    lineGone: "{{owner}} にこの行はもうありません。行が戻されると、このテキストも戻ります。",
    lineGoneUnknown: "ドキュメントにこの行はもうありません。行が戻されると、このテキストも戻ります。",
    removed: "{{owner}} は完全に削除されました。内容を読めるように、このテキストは残ります。",
    removedUnknown: "ドキュメントは完全に削除されました。内容を読めるように、このテキストは残ります。",
    context: "使われる場面",
    fromDocument: "ドキュメントの内容です。変更はそちらで行います。",
    speakerNone: "話者なし",
    speakerTyped: "入力した名前",
    speakerMissing: "候補にありません",
    open: "{{owner}} を開く",
    openUnknown: "ドキュメントを開く",
  },
};
