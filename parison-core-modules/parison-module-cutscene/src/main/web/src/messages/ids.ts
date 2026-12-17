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
 * What the editor says about an id that does not have the form the server asks for.
 *
 * @packageDocumentation
 */

/** The words in each language. */
export const BAD_ID = {
  en: {
    cast: 'Cast member {{number}} has the id "{{id}}". An id has 1 to 36 lower-case letters, digits, underscores and hyphens and starts with a letter or a digit.',
    step: 'Step {{number}} has the id "{{id}}". An id has 1 to 36 lower-case letters, digits, underscores and hyphens and starts with a letter or a digit.',
    answer: 'Answer {{number}} of step {{step}} has the id "{{id}}". An id has 1 to 36 lower-case letters, digits, underscores and hyphens and starts with a letter or a digit.',
  },
  de: {
    cast: "Mitwirkender {{number}} hat die ID „{{id}}“. Eine ID hat 1 bis 36 Kleinbuchstaben, Ziffern, Unterstriche und Bindestriche und beginnt mit einem Buchstaben oder einer Ziffer.",
    step: "Schritt {{number}} hat die ID „{{id}}“. Eine ID hat 1 bis 36 Kleinbuchstaben, Ziffern, Unterstriche und Bindestriche und beginnt mit einem Buchstaben oder einer Ziffer.",
    answer: "Antwort {{number}} in Schritt {{step}} hat die ID „{{id}}“. Eine ID hat 1 bis 36 Kleinbuchstaben, Ziffern, Unterstriche und Bindestriche und beginnt mit einem Buchstaben oder einer Ziffer.",
  },
  ja: {
    cast: "登場人物{{number}}のIDは「{{id}}」です。IDは英小文字、数字、アンダースコア、ハイフンの1～36文字で、英小文字か数字で始めます。",
    step: "ステップ{{number}}のIDは「{{id}}」です。IDは英小文字、数字、アンダースコア、ハイフンの1～36文字で、英小文字か数字で始めます。",
    answer: "ステップ{{step}}の選択肢{{number}}のIDは「{{id}}」です。IDは英小文字、数字、アンダースコア、ハイフンの1～36文字で、英小文字か数字で始めます。",
  },
} as const;
