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
 * The strings of the cast and of a character's arc, in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The strings by language, as written. */
export const CAST_CATALOGS = {
  en: {
    cast: {
      title: "Who is in your story",
      none: "Nobody is in your story yet",
      why: "For each character there are six short questions: what they want, what gets in their way, how they change. Answer the ones you like. Their name and looks stay in Characters.",
      list: "People in the story",
      unnamed: "A character you cannot see, or who was deleted",
      nobodys: "{{name}} (not of any character yet)",
      noRole: "No role yet",
      newerRole: "A role from a newer version",
      answered: "{{answered}} of {{count}} questions answered",
      notBegun: "Nothing written yet",
      notRead: "Could not check whether something is written",
      moments_one: "In one moment",
      moments_other: "In {{count}} moments",
      momentsAtLeast_one: "In one moment or more",
      momentsAtLeast_other: "In {{count}} moments or more",
      noMoment: "In no moment yet",
      momentsUnread: "Moments not read",
      begin: "Write about them",
      beginNamed: "Write about {{name}}",
      open: "Open what is written about {{name}}",
      other: "Take a character into the story",
      otherEmpty: "No other character by that name.",
      creates: "This makes a page for the character’s answers and opens it.",
      beginning: "The page for {{name}} is being made …",
      unseen: "{{name}} already has such a page, but you cannot see it. It is in the trash or in a folder that is closed to you. Bring it back from there to go on writing in it.",
      unsure: "The server did not answer, so it is not certain whether the page for {{name}} was made. Try again: there is never a second one.",
      failed: "The page for {{name}} was not made. {{reason}}",
    },
    characters: {
      none: "This project has no characters yet. They are made in Characters, and then you find them here.",
      goTo: "Go to Characters",
      noCast: "Somebody with the right to do so makes the document “Characters” first: “New document” in the project does that.",
      off: "Characters are switched off in this project, so nobody can be added here. What is written about them stays.",
      unread: "The characters could not be read, so names may be missing here.",
      readAgain: "Read again",
      reading: "The characters are being read …",
    },
    unread: { arcs: "Not everything written about the characters could be read, so some of it may be missing here.", moments: "Not every moment could be read, so these numbers may be too low." },
    readOnly: "You can only read this story right now.",
    roles: { label: "What are they to the story?", lead: "The story is about them", opposition: "Stands in the way", ally: "Helps", other: "Has another part", did: "Role chosen" },
    arc: {
      back: "Everybody in the story",
      whose: "Whose page is this?",
      choose: "Choose a character",
      whoseDid: "Character chosen",
      nobody: "Not of any character yet",
      character: "Open {{name}} in Characters",
      why: "Answer what you know. Every question can stay empty.",
      stopped: "Nothing about this character is saved at the moment.",
      example: "For example:",
    },
    want: { question: "What do they want?", hint: "Something they could get or miss.", example: "a medic who wants to bring one patient home alive" },
    lack: { question: "What do they lack without knowing it?", hint: "Often it is not what they are looking for.", example: "a race driver who looks for speed and has nobody to come home to" },
    flaw: { question: "What in themselves gets in their way?", hint: "A habit, a fear or a lie they believe.", example: "a robot that never asks for help because it thinks that is a fault" },
    matters: { question: "Who matters to them?", hint: "One person is enough, also one who never appears.", example: "the sister whose letters stopped coming" },
    voice: { question: "How do they talk?", hint: "Short or long, loud or quiet, and a word they use too often.", example: "counts everything out loud and never finishes a sentence" },
    change: { question: "What is different about them at the end?", hint: "Nothing is an answer too: some people stay who they are, and everybody else changes.", example: "at the start she closes every door, at the end she leaves one open" },
  },
  de: {
    cast: {
      title: "Wer in deiner Geschichte vorkommt",
      none: "In deiner Geschichte kommt noch niemand vor",
      why: "Zu jeder Figur gibt es sechs kurze Fragen: was sie will, was ihr im Weg steht, wie sie sich ändert. Beantworte die, auf die du Lust hast. Name und Aussehen bleiben bei den Figuren.",
      list: "Figuren der Geschichte",
      unnamed: "Eine Figur, die du nicht sehen kannst oder die gelöscht wurde",
      nobodys: "{{name}} (gehört noch zu keiner Figur)",
      noRole: "Noch keine Rolle",
      newerRole: "Eine Rolle aus einer neueren Version",
      answered: "{{answered}} von {{count}} Fragen beantwortet",
      notBegun: "Noch nichts geschrieben",
      notRead: "Ob etwas geschrieben ist, ließ sich nicht prüfen",
      moments_one: "In einem Moment",
      moments_other: "In {{count}} Momenten",
      momentsAtLeast_one: "Mindestens in einem Moment",
      momentsAtLeast_other: "Mindestens in {{count}} Momenten",
      noMoment: "Noch in keinem Moment",
      momentsUnread: "Momente nicht gelesen",
      begin: "Etwas dazu schreiben",
      beginNamed: "Etwas zu {{name}} schreiben",
      open: "Öffnen, was über {{name}} geschrieben ist",
      other: "Eine Figur in die Geschichte holen",
      otherEmpty: "Keine andere Figur mit diesem Namen.",
      creates: "Dabei entsteht eine Seite für die Antworten zu der Figur, und sie öffnet sich.",
      beginning: "Die Seite für {{name}} wird angelegt …",
      unseen: "Zu {{name}} gibt es schon so eine Seite, aber du kannst sie nicht sehen. Vielleicht liegt sie im Papierkorb oder in einem Ordner, der für dich geschlossen ist. Hol sie von dort zurück, um weiterzuschreiben.",
      unsure: "Der Server hat nicht geantwortet. Es ist also nicht sicher, ob die Seite für {{name}} angelegt ist. Versuch es noch einmal: Eine zweite entsteht nie.",
      failed: "Die Seite für {{name}} wurde nicht angelegt. {{reason}}",
    },
    characters: {
      none: "In diesem Projekt gibt es noch keine Figuren. Angelegt werden sie unter „Figuren“, danach findest du sie hier.",
      goTo: "Zu den Figuren",
      noCast: "Zuerst legt jemand, der das darf, das Dokument „Figuren“ an: über „Neues Dokument“ im Projekt.",
      off: "Die Figuren sind in diesem Projekt ausgeschaltet, deshalb kommt hier niemand dazu. Was über sie geschrieben ist, bleibt.",
      unread: "Die Figuren ließen sich nicht lesen, deshalb können hier Namen fehlen.",
      readAgain: "Noch einmal lesen",
      reading: "Die Figuren werden gelesen …",
    },
    unread: { arcs: "Nicht alles, was über die Figuren geschrieben ist, ließ sich lesen. Hier kann also etwas fehlen.", moments: "Nicht jeder Moment ließ sich lesen. Die Zahlen können also zu niedrig sein." },
    readOnly: "Du kannst diese Geschichte gerade nur lesen.",
    roles: { label: "Welche Rolle spielt die Figur?", lead: "Um sie geht es", opposition: "Steht im Weg", ally: "Hilft", other: "Hat eine andere Rolle", did: "Rolle gewählt" },
    arc: {
      back: "Alle Figuren der Geschichte",
      whose: "Zu wem gehört diese Seite?",
      choose: "Figur wählen",
      whoseDid: "Figur gewählt",
      nobody: "Gehört noch zu keiner Figur",
      character: "{{name}} unter „Figuren“ öffnen",
      why: "Beantworte, was du weißt. Jede Frage darf leer bleiben.",
      stopped: "Zu dieser Figur wird gerade nichts gespeichert.",
      example: "Zum Beispiel:",
    },
    want: { question: "Was will die Figur?", hint: "Etwas, das sie bekommen oder verpassen kann.", example: "eine Sanitäterin, die einen Verletzten lebend nach Hause bringen will" },
    lack: { question: "Was fehlt ihr, ohne dass sie es weiß?", hint: "Oft ist es nicht das, was sie sucht.", example: "ein Rennfahrer, der Tempo sucht und niemanden hat, der auf ihn wartet" },
    flaw: { question: "Womit steht sie sich selbst im Weg?", hint: "Eine Gewohnheit, eine Angst oder eine Lüge, an die sie glaubt.", example: "ein Roboter, der nie um Hilfe bittet, weil er das für einen Defekt hält" },
    matters: { question: "Wer ist ihr wichtig?", hint: "Eine Person reicht, auch eine, die nie auftritt.", example: "die Schwester, von der keine Briefe mehr kommen" },
    voice: { question: "Wie redet sie?", hint: "Knapp oder ausführlich, laut oder leise, und ein Wort, das zu oft vorkommt.", example: "zählt alles laut mit und bringt keinen Satz zu Ende" },
    change: { question: "Was ist am Ende anders an ihr?", hint: "Auch „nichts“ ist eine Antwort: Manche bleiben, wie sie sind, und alle anderen ändern sich.", example: "am Anfang schließt sie jede Tür, am Ende lässt sie eine offen" },
  },
  ja: {
    cast: {
      title: "ストーリーの登場人物",
      none: "まだ誰も登場していません",
      why: "キャラクターごとに短い質問が六つあります。望み、妨げになるもの、変化などです。答えたいものだけ答えてください。名前と見た目は「キャラクター」で決めます。",
      list: "ストーリーに登場するキャラクター",
      unnamed: "表示できないか、削除されたキャラクター",
      nobodys: "{{name}}（まだ誰のものでもありません）",
      noRole: "役割はまだありません",
      newerRole: "新しいバージョンの役割",
      answered: "{{count}}問中{{answered}}問に回答済み",
      notBegun: "まだ何も書かれていません",
      notRead: "書かれた内容があるか確認できませんでした",
      moments_other: "{{count}}件の出来事に登場",
      momentsAtLeast_other: "少なくとも{{count}}件の出来事に登場",
      noMoment: "まだどの出来事にも登場していません",
      momentsUnread: "出来事を読み込めていません",
      begin: "書き始める",
      beginNamed: "{{name}}について書き始める",
      open: "{{name}}について書かれた内容を開く",
      other: "キャラクターをストーリーに加える",
      otherEmpty: "その名前のキャラクターは他にいません。",
      creates: "キャラクターの答えを書くページが作られ、開きます。",
      beginning: "{{name}}のページを作成しています…",
      unseen: "{{name}}のページはすでにありますが、表示できません。ゴミ箱か、アクセスできないフォルダーにあります。続きを書くには、そこから元に戻してください。",
      unsure: "サーバーから応答がなく、{{name}}のページが作成されたか確認できません。もう一度お試しください。二つ作られることはありません。",
      failed: "{{name}}のページは作成されませんでした。{{reason}}",
    },
    characters: {
      none: "このプロジェクトにはまだキャラクターがいません。「キャラクター」で作成すると、ここに表示されます。",
      goTo: "「キャラクター」へ",
      noCast: "まず、権限のある人がプロジェクトの「新規ドキュメント」から「キャラクター」のドキュメントを作成します。",
      off: "このプロジェクトでは「キャラクター」がオフのため、ここでは追加できません。書かれた内容は残ります。",
      unread: "キャラクターを読み込めなかったため、名前が表示されないことがあります。",
      readAgain: "もう一度読み込む",
      reading: "キャラクターを読み込んでいます…",
    },
    unread: { arcs: "キャラクターについて書かれた内容の一部を読み込めませんでした。ここに表示されていないものがあるかもしれません。", moments: "読み込めなかった出来事があるため、実際の数はもっと多いかもしれません。" },
    readOnly: "今はこのストーリーを読むことしかできません。",
    roles: { label: "ストーリーでの役割は？", lead: "物語の中心", opposition: "行く手を阻む", ally: "助ける", other: "その他の役割", did: "役割の選択" },
    arc: {
      back: "登場人物の一覧",
      whose: "誰のページですか？",
      choose: "キャラクターを選ぶ",
      whoseDid: "キャラクターの選択",
      nobody: "まだ誰のものでもありません",
      character: "{{name}}を「キャラクター」で開く",
      why: "分かるものだけ答えてください。どの質問も空欄のままで構いません。",
      stopped: "今、このキャラクターについての変更は保存されていません。",
      example: "例：",
    },
    want: { question: "何を望んでいますか？", hint: "手に入るかもしれないし、逃すかもしれないもの。", example: "患者を一人、生きて家に帰したい衛生兵" },
    lack: { question: "自分でも気づかずに欠けているものは？", hint: "本人が探しているものとは違うことがよくあります。", example: "速さを求めるが、帰りを待つ人がいないレーサー" },
    flaw: { question: "自分の中の何が妨げになっていますか？", hint: "癖、恐れ、または信じ込んでいる嘘。", example: "助けを求めるのは故障だと思い、決して頼らないロボット" },
    matters: { question: "大切な人は誰ですか？", hint: "一人で十分です。登場しない人でも構いません。", example: "手紙が届かなくなった姉" },
    voice: { question: "どんな話し方をしますか？", hint: "短いか長いか、大きいか静かか、つい使いすぎる言葉。", example: "何でも声に出して数え、文を最後まで言わない" },
    change: { question: "最後には何が変わっていますか？", hint: "「何も」も答えです。本人は変わらず、周りが変わることもあります。", example: "最初はすべての扉を閉めるが、最後には一つだけ開けておく" },
  },
} as const;

/** Translates them. */
export const castMessages = defineMessages(CAST_CATALOGS, { namespace: "core.story/cast" });
