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
 * The German texts of what the server reports in typed form: paths beyond the limits on exported paths, and what an
 * import changed or left out.
 *
 * @packageDocumentation
 */

/**
 * The German texts of typed problems and notes.
 */
export const problems = {
  problems: {
    path: {
      title: "Einige Pfade ließen sich unter Windows nicht entpacken",
      intro: "Jeder ist zu tief oder zu lang, als dass ein Export sich unter Windows entpacken ließe:",
      tooDeep: "{{value}} Ordner tief; höchstens {{limit}}",
      tooLong: "{{value}} Zeichen; höchstens {{limit}}",
      more_one: "und {{count}} weiterer",
      more_other: "und {{count}} weitere",
      exportAdvice: "Benenne sie um oder verschiebe sie, oder heb die Grenzen in den Einstellungen des Projekts auf, und exportiere dann noch einmal.",
      changeAdvice: "Wähl einen kürzeren Namen oder einen Platz weiter oben, oder lass einen Projektadministrator die Grenzen aufheben.",
    },
    notes: {
      title: "Was der Import geändert hat",
      top: "auf der obersten Ebene des Projekts",
      inFolder: "in „{{path}}“",
      numbered: {
        folder: "Zwei Ordner hießen {{place}} „{{name}}“; der spätere heißt jetzt „{{renamed}}“.",
        document: "Zwei Dokumente hießen {{place}} „{{name}}“; das spätere heißt jetzt „{{renamed}}“.",
        file: "Zwei Dateien hießen {{place}} „{{name}}“; die spätere heißt jetzt „{{renamed}}“.",
      },
      pinDropped: "„{{name}}“ zeigte feste Fassungen von Dateien, die das Archiv nicht enthält. Deshalb zeigt es diese Dateien so, wie das Archiv sie jetzt hat.",
      pathsUnresolved_one: "„{{name}}“ nennt eine Datei, die im Upload fehlt: {{paths}}. Der Pfad bleibt erhalten, und sobald du dort eine Datei hochlädst, zeigt das Dokument sie.",
      pathsUnresolved_other: "„{{name}}“ nennt {{count}} Dateien, die im Upload fehlen: {{paths}}. Die Pfade bleiben erhalten, und sobald du dort Dateien hochlädst, zeigt das Dokument sie.",
      referencesLeft_one: "„{{name}}“ nennt in einem Text noch einen Eintrag des ursprünglichen Projekts: {{paths}}. Ein Modul, das die Verweise kennt, ist fehlgeschlagen oder fehlt. Prüf dort, worauf der Text zeigen soll.",
      referencesLeft_other: "„{{name}}“ nennt in seinen Texten noch {{count}} Einträge des ursprünglichen Projekts: {{paths}}. Ein Modul, das die Verweise kennt, ist fehlgeschlagen oder fehlt. Prüf dort, worauf die Texte zeigen sollen.",
      restrictionDropped: "Der Ordner „{{folder}}“ war im Projekt, aus dem er kommt, eingeschränkt. Ordner einschränken dürfen in diesem Projekt nur der Eigentümer und die Administratoren, deshalb ist er so offen, wie die Rollen im Projekt es erlauben.",
      accessLeftOut_one: "Der Ordner „{{folder}}“ bleibt eingeschränkt, aber {{who}} hat keine Rolle in diesem Projekt und wurde weggelassen. Vergib eine Rolle und trag den Zugang zum Ordner dann wieder ein.",
      accessLeftOut_other: "Der Ordner „{{folder}}“ bleibt eingeschränkt, aber {{who}} haben keine Rolle in diesem Projekt und wurden weggelassen. Vergib die Rollen und trag den Zugang zum Ordner dann wieder ein.",
      team: "das Team „{{name}}“",
      person: "„{{name}}“",
    },
  },
};
