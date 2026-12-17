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
 * The words of the fields lines and answers are written in, in every language of the module.
 *
 * @packageDocumentation
 */

/** The words of the fields, by language. */
export const TEXTS_STRINGS = {
  en: {
    texts: {
      line: "Write what is said",
      answer: "Write the answer",
      pastedLine: "A pasted line",
      pastedAnswer: "A pasted answer",
      stranded: "{{what}} has words another module keeps, and they cannot come along, so nothing was copied.",
    },
  },
  de: {
    texts: {
      line: "Schreib, was gesagt wird",
      answer: "Schreib die Antwort",
      pastedLine: "Eine eingefügte Zeile",
      pastedAnswer: "Eine eingefügte Antwort",
      stranded: "{{what}} hat Texte, die ein anderes Modul verwaltet und die nicht mitkommen können, deshalb wurde nichts kopiert.",
    },
  },
  ja: {
    texts: {
      line: "セリフを書く",
      answer: "答えを書く",
      pastedLine: "貼り付けたセリフ",
      pastedAnswer: "貼り付けた答え",
      stranded: "{{what}}には別のモジュールが管理するテキストがあり、一緒に移せないため、何もコピーしませんでした。",
    },
  },
} as const;
