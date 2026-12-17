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
 * The German texts of files: uploading them, a file's tab with its revisions, and the picker modules open.
 *
 * @packageDocumentation
 */

/**
 * The German texts of files.
 */
export const files = {
  files: {
    upload: {
      unreadableMany_other: "{{count}} Dateien lassen sich nicht als die Bilder lesen, die ihre Namen sagen; sie werden als gewöhnliche Dateien aufbewahrt.",
      unreadableMany_one: "{{count}} Datei lässt sich nicht als das Bild lesen, das ihr Name sagt; sie wird als gewöhnliche Datei aufbewahrt.",
      unreadable: "„{{name}}“ lässt sich nicht als {{kind}}-Bild lesen und wird darum als gewöhnliche Datei aufbewahrt.",
      foldersSkipped_other: "{{count}} Ordner wurden ausgelassen; leg stattdessen die Dateien darin ab.",
      foldersSkipped_one: "{{count}} Ordner wurde ausgelassen; leg stattdessen die Dateien darin ab.",
      tooMuch: "Diese Dateien sind zusammen größer, als ein Hochladen annimmt, 1 GB. Lade sie in Teilen hoch.",
      tooMany: "{{count}} Dateien sind mehr, als ein Hochladen annimmt, höchstens {{max}}. Lade sie in Teilen hoch.",
      canceled: "Das Hochladen nach {{where}} wurde abgebrochen; nichts kam dazu.",
      cancelNamed: "Hochladen von {{what}} abbrechen",
      cancel: "Abbrechen",
      notInTypes: "Nach Art gruppiert hat der Baum keine Ordner zum Hochladen. Wechsle zu den Ordnern, um Dateien abzulegen.",
      commandMenuTop: "Dateien ganz oben hochladen …",
      command: "Dateien hochladen",
      commandIn: "Dateien in {{folder}} hochladen",
      commandMenu: "Dateien hierher hochladen …",
      dropHere: "Loslassen, um in {{folder}} hochzuladen",
      cannotHere: "In {{folder}} kannst du keine Dateien ablegen",
      top: "die oberste Ebene des Projekts",
      listLabel: "Uploads",
      files_one: "{{count}} Datei",
      files_other: "{{count}} Dateien",
      sending: "{{what}} wird nach {{where}} hochgeladen",
      checking: "{{what}} wird in {{where}} geprüft …",
      show: "Zeigen",
      doneOne: "„{{name}}“ in {{where}} hochgeladen.",
      doneMany_one: "{{count}} Datei in {{where}} hochgeladen.",
      doneMany_other: "{{count}} Dateien in {{where}} hochgeladen.",
      refused: "„{{name}}“ wurde nicht hochgeladen, deshalb kam nichts dazu. {{why}}",
      failed: "Das Hochladen hat nicht geklappt. Prüf die Verbindung und versuch es noch einmal.",
    },
    drop: {
      notHere: "Öffne ein Dokument oder eine Datei, um Dateien darauf abzulegen, oder leg sie auf einen Ordner im Explorer.",
      cannotReplace: "„{{name}}“ kannst du nicht ersetzen.",
      upload: "Loslassen, um in {{where}} hochzuladen",
      replaceOne: "Leg eine einzige Datei ab, um „{{name}}“ zu ersetzen.",
      replace: "Loslassen, um „{{name}}“ zu ersetzen",
    },
    view: {
      backFailed: "Das Zurückgehen hat bei „{{name}}“ nicht geklappt. {{why}}",
      backAgain: "Fassung {{number}} von „{{name}}“ ist wieder aktuell.",
      downloadNamed: "Fassung {{number}} herunterladen",
      restoreNamed: "Fassung {{number}} aktuell machen",
      compareNamed: "Fassung {{number}} mit der aktuellen vergleichen",
      uploadedAs: "hochgeladen als {{name}}",
      sameAs: "wie Fassung {{number}}",
      notFound: "Diese Datei gibt es nicht, oder du kannst sie nicht sehen.",
      changed: "geändert {{time}}",
      replace: "Ersetzen …",
      play: "Abspielen",
      pause: "Anhalten",
      stageRegion: "Bild",
      stageSound: "Sound",
      length: "Länge",
      notPlayable: "Diese Revision ist kein abspielbarer Sound. Herunterladen kannst du sie trotzdem.",
      aside: "Über diese Datei",
      details: "Angaben",
      where: "Ordner",
      pixels: "Größe",
      frames: "Einzelbilder",
      size: "Dateigröße",
      kind: "Art",
      kinds: {
        svg: "Vektorbild (SVG)",
        png: "PNG-Bild",
        jpeg: "JPEG-Bild",
        gif: "GIF-Bild",
        webp: "WebP-Bild",
        wav: "Sound (WAV)",
        ogg: "Sound (Ogg)",
        mp3: "Sound (MP3)",
        extension: "{{extension}}-Datei",
        other: "Datei",
      },
      usedIn: "Verwendet in",
      revisionsCommand: "Fassungen …",
      loadingRevisions: "Die Fassungen werden geladen …",
      revision: "Fassung {{number}}",
      currentRevision: "Fassung {{number}}, aktuell",
      addedBy: "{{name}}, {{time}}",
      someone: "Ein ehemaliges Mitglied",
      show: "{{revision}} zeigen",
      compare: "Vergleichen",
      restore: "Aktuell machen",
      restored: "Fassung {{number}} von „{{name}}“ ist wieder aktuell, als neue Fassung.",
      showing: "Fassung {{number}} von {{count}} wird gezeigt.",
      backToCurrent: "Zurück zur aktuellen Fassung",
      compareHow: "Wie verglichen wird",
      sideBySide: "Nebeneinander",
      swipeMode: "Wischen",
      endCompare: "Vergleich beenden",
      swipe: "Zwischen den Fassungen wischen",
      swipeValue: "{{percent}} % {{first}}, der Rest {{second}}",
      zoomIn: "Vergrößern",
      zoomOut: "Verkleinern",
      fit: "An das Fenster anpassen",
      actualSize: "Originalgröße",
      zoomIs: "Zoom",
      zoomKeys: "+ und − zoomen, 0 passt ein, 1 ist Originalgröße",
      stage: "{{name}} bei {{zoom}}",
      otherText: "Parison bewahrt diese Datei mit ihren Fassungen auf und exportiert sie unverändert, kann sie aber nicht anzeigen.",
      svgText: "SVG-Dateien werden zum Herunterladen angeboten. Parison bewahrt sie mit ihren Fassungen auf und exportiert sie unverändert.",
    },
    picker: {
      px: "{{width}} × {{height}} px",
      svg: "SVG, nur zum Herunterladen",
      titleImage: "Bild auswählen",
      titleSound: "Sound auswählen",
      descriptionSound: "Für {{module}}: Sounds aus diesem Projekt, als WAV, Ogg oder MP3. Dateien, die nicht passen, stehen mit dem Grund dabei.",
      notSound: "Kein abspielbarer Sound",
      titleFile: "Datei auswählen",
      descriptionImage: "Für {{module}}: Bilder aus diesem Projekt. Dateien, die es nicht nimmt, stehen mit dem Grund dabei.",
      descriptionFile: "Für {{module}}: Dateien aus diesem Projekt.",
      search: "Dateien suchen",
      searchPlaceholder: "Im ganzen Projekt suchen",
      upload: "Hochladen …",
      where: "Ordner",
      top: "Projekt",
      results: "den Suchergebnissen",
      listLabel: "Dateien in {{place}}",
      found_one: "{{count}} Datei passt zu „{{query}}“.",
      found_other: "{{count}} Dateien passen zu „{{query}}“.",
      noMatch: "Keine Datei passt zu „{{query}}“.",
      empty: "Hier ist noch nichts.",
      emptyUpload: "Hier ist noch nichts. Lade Dateien in diesen Ordner hoch oder öffne einen anderen.",
      folder: "Ordner",
      current: "Aktuell",
      notImage: "Kein Bild",
      wrongType: "Diese Art nimmt das Feld nicht",
      cancel: "Abbrechen",
      choose: "Auswählen",
      chooseNamed: "„{{name}}“ auswählen",
    },
  },
};
