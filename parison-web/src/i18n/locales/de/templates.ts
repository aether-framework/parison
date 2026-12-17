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
 * The German texts of folder templates: the Server place and the step of creating a project.
 *
 * @packageDocumentation
 */

/**
 * The German folder template texts.
 */
export const templates = {
  templates: {
  "place": "Vorlagen",
  "title": "Ordnervorlagen",
  "purpose": "Die Ordner, mit denen ein neues Projekt beginnen kann: die du hochlädst und die Module mitbringen.",
  "upload": "Vorlage hochladen",
  "uploaded": "{{name}} ist hochgeladen und wird neuen Projekten angeboten.",
  "replaced": "{{name}} ist aktualisiert.",
  "deleted": "{{name}} ist gelöscht. Projekte, die damit begonnen haben, behalten ihre Ordner.",
  "readAgain": "Erneut lesen",
  "otherFile": "Andere Datei wählen",
  "dismiss": "Schließen",
  "uploadedTitle": "Hochgeladen",
  "noneUploaded": "Noch keine hochgeladenen Vorlagen",
  "noneUploadedHint": "Schreib eine YAML-Datei mit den Ordnern, mit denen ein Projekt beginnen soll, und lade sie hoch.",
  "shippedTitle": "Aus Modulen",
  "shippedHint": "Diese bringen Module mit. Löschen kannst du sie nicht, aber du kannst sie nicht mehr anbieten.",
  "fromModule": "Aus {{module}}",
  "changedAt": "Geändert {{time}}",
  "changedBy": "Geändert von {{name}}, {{time}}",
  "folderCount_one": "{{count}} Ordner",
  "folderCount_other": "{{count}} Ordner",
  "offered": "Angeboten",
  "notOffered": "Nicht angeboten",
  "turnOff": "Nicht mehr anbieten",
  "turnOn": "Anbieten",
  "turnOffNamed": "{{name}} nicht mehr anbieten",
  "turnOnNamed": "{{name}} anbieten",
  "replace": "Ersetzen",
  "replaceNamed": "{{name}} durch eine andere Datei ersetzen",
  "delete": "Löschen",
  "deleteNamed": "{{name}} löschen",
  "deleteTitle": "{{name}} löschen?",
  "deleteText": "Neue Projekte können nicht mehr damit beginnen. Projekte, die damit begonnen haben, behalten ihre Ordner.",
  "writing": "Eine Vorlage schreiben",
  "writingHint": "Setz diese Zeile an den Anfang der Datei, dann prüfen VS Code oder IntelliJ IDEA mit dem YAML-Plugin sie schon beim Schreiben.",
  "schemaLine": "Erste Zeile einer Vorlage",
  "copy": "Kopieren",
  "copied": "Kopiert",
  "writingMore": "Das Schema nennt jedes Feld und seine Regeln.",
  "schemaLink": "Schema öffnen",
  "more_one": "und {{count}} weiterer Ordner",
  "more_other": "und {{count}} weitere Ordner",
  "problems_one": "Diese Vorlage ist noch nicht verwendbar: {{count}} Problem",
  "problems_other": "Diese Vorlage ist noch nicht verwendbar: {{count}} Probleme",
  "problemsIn_one": "{{file}} ist noch nicht verwendbar: {{count}} Problem",
  "problemsIn_other": "{{file}} ist noch nicht verwendbar: {{count}} Probleme",
  "at": "Zeile {{line}}, Spalte {{column}}",
  "type": {
    "mapping": "eine Zuordnung von Feldern",
    "list": "eine Liste",
    "text": "ein Text",
    "number": "eine Zahl",
    "yes-no": "ja oder nein",
    "nothing": "nichts",
    "tagged": "ein Wert mit eigenem Tag"
  },
  "problem": {
    "syntax": "Hier ist kein gültiges YAML ({{detail}}). Prüf die Einrückung und die Doppelpunkte.",
    "encoding": "Die Datei ist nicht als UTF-8 gespeichert. Speichere sie als UTF-8 und lies sie erneut.",
    "too-large": "Die Datei hat {{bytes}} Bytes; eine Vorlage hat höchstens {{max}}.",
    "empty": "In der Datei steht keine Vorlage. Schreib mindestens einen Namen und die Ordner.",
    "anchor": "Vorlagen verwenden keine Anker oder Aliase (& und *). Schreib den Wert dort aus, wo er gebraucht wird.",
    "wrong-type": "Erwartet wird {{expected}}, hier steht aber {{found}}.",
    "wrong-type-quote": "Erwartet wird {{expected}}, hier steht aber {{found}}. Setz den Wert in Anführungszeichen.",
    "unknown-field": "{{field}} ist kein Feld einer Vorlage. Die Felder hier sind: {{allowed}}.",
    "unknown-field-suggestion": "{{field}} ist kein Feld einer Vorlage. Meintest du {{suggestion}}?",
    "missing-field": "{{field}} fehlt hier; das Feld ist nötig.",
    "duplicate-field": "{{field}} steht doppelt da; es steht schon in Zeile {{firstLine}}.",
    "format-unsupported": "Dieses Parison liest Format {{supported}}, nicht {{found}}.",
    "list-empty": "Die Vorlage hat keine Ordner. Nenn unter folders mindestens einen.",
    "text-blank": "Dieser Text ist leer. Schreib etwas hinein oder lass das Feld weg.",
    "text-too-long": "Dieser Text hat {{length}} Zeichen; hier sind höchstens {{max}} erlaubt.",
    "text-control": "Dieser Text enthält einen Zeilenumbruch oder einen Tab. Schreib ihn in eine Zeile.",
    "name-space-at-end": "Ein Ordnername darf nicht mit einem Leerzeichen beginnen oder enden.",
    "name-separator": "Ein Ordnername darf kein {{character}} enthalten, das trennt Ordner. Schreib den inneren Ordner stattdessen unter folders.",
    "name-dots": "Ein Ordnername darf nicht nur aus Punkten bestehen.",
    "name-taken": "„{{name}}“ ist hier schon vergeben, vom Ordner in Zeile {{firstLine}}. Namen an einer Stelle müssen sich in mehr als Groß- und Kleinschreibung unterscheiden.",
    "name-taken-language": "Auf {{language}} ist „{{name}}“ hier schon vergeben, vom Ordner in Zeile {{firstLine}}.",
    "language-tag": "„{{tag}}“ ist kein Sprachkürzel. Nimm ein Kürzel wie de, ja oder pt-BR.",
    "language-duplicate": "{{first}} und {{tag}} sind dieselbe Sprache. Behalte eine.",
    "translation-empty": "Diese Übersetzung enthält nichts. Gib ihr einen Namen, eine Beschreibung oder beides.",
    "translation-without-default": "Diese Übersetzung hat eine Beschreibung, aber die Vorlage hat keine, die sie übersetzt. Gib der Vorlage eine Beschreibung.",
    "too-deep": "Dieser Ordner liegt {{depth}} Ebenen tief; eine Vorlage geht höchstens {{max}} tief, damit ein Export auch unter Windows funktioniert.",
    "too-many-folders": "Eine Vorlage enthält höchstens {{max}} Ordner.",
    "module-id": "„{{id}}“ ist keine Modulkennung. Eine Modulkennung sieht aus wie acme.tilemap.",
    "module-duplicate": "{{id}} steht doppelt da; es steht schon in Zeile {{firstLine}}.",
    "too-many-modules": "Ein Ordner nennt höchstens {{max}} Module.",
    "path-too-long": "Der Pfad dieses Ordners hätte im Export {{length}} Zeichen; ein Projekt erlaubt {{max}}. Kürze die Namen auf dem Weg.",
    "path-too-long-language": "Auf {{language}} hätte der Pfad dieses Ordners im Export {{length}} Zeichen; ein Projekt erlaubt {{max}}."
  },
  "step": {
    "title": "Mit welchen Ordnern soll {{project}} beginnen?",
    "intro": "Beginne leer und leg Ordner an, wenn du sie brauchst, oder beginne mit einer Struktur, die dein Team schon nutzt.",
    "empty": "Leer beginnen",
    "emptyHint": "Noch keine Ordner. Leg sie im Explorer an, wenn du sie brauchst.",
    "own": "Deine eigene Vorlagendatei",
    "ownHint": "Eine YAML-Datei mit den Ordnern, nur für dieses Projekt",
    "chooseFile": "Datei wählen",
    "ownMissing": "Wähl eine Vorlagendatei, oder beginne leer.",
    "ownAbout": "Die Datei gilt nur für dieses Projekt. Wenn du sie in deinem Editor korrigiert hast, lies sie hier erneut.",
    "fromFile": "Mit einer Vorlagendatei beginnen"
  }
},
};
