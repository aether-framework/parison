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
 * The German texts of what a person or a team may do in a project, module by module, and of what agents may do
 * there.
 *
 * @packageDocumentation
 */

/**
 * The German permission texts.
 */
export const permissions = {
  permissions: {
    can: {
      ask: "Was darf {{name}} hier?",
      askTeam: "Was darf das Team {{team}} hier?",
      role: "{{name}} arbeitet hier als {{role}}.",
      roleTeam: "Das Team arbeitet hier als {{role}}.",
      exempt: "Als {{role}} darf {{name}} hier alles. Regeln schränken Eigentümer und Administratoren nie ein.",
      exemptTeam: "Als {{role}} darf das Team hier alles. Regeln schränken Eigentümer und Administratoren nie ein.",
      noModules: "In diesem Projekt ist noch kein Modul eingeschaltet.",
      kinds: {
        change: "Ändert",
        read: "Liest nur",
        none: "Sieht nicht",
      },
      only: "nur {{values}}",
      onlyScope: "{{scope}}: nur {{values}}",
      teamsToo_one: "{{name}} arbeitet hier auch über das Team {{teams}}. Was ein Team gibt, schränkst du beim Team ein, unter Teams.",
      teamsToo_other: "{{name}} arbeitet hier auch über die Teams {{teams}}. Was ein Team gibt, schränkst du beim Team ein, unter Teams.",
      teamMore: "Die eigene Rolle eines Mitglieds oder ein anderes Team kann ihm mehr geben.",
    },
    narrow: {
      title: "Einschränken",
      hint: "Regeln nehmen nur weg. Jede schränkt ein, was die eigene Rolle von {{name}}, {{role}}, in einem Modul gibt.",
      hintTeam: "Regeln nehmen nur weg. Jede schränkt ein, was die Rolle des Teams, {{role}}, seinen Mitgliedern in einem Modul gibt.",
      exempt: "Eigentümer und Administratoren lassen sich nicht einschränken. Um {{name}} einzuschränken, gib zuerst eine niedrigere Rolle.",
      viaTeamsOnly: "{{name}} arbeitet hier nur über Teams; das schränkst du beim Team ein, unter Teams.",
      moduleOf: "Was {{name}} in {{module}} darf",
      options: {
        change: "Darf ändern",
        changeHint: "So weit die Rolle reicht",
        see: "Sieht es",
        seeHint: "So weit die Rolle reicht",
        read: "Darf nur lesen",
        readHint: "Öffnet alles, ändert nichts",
        none: "Sieht es nicht",
        noneHint: "Die Dokumente des Moduls sind für ihn nicht da",
      },
      languages: "Sprachen",
      limit: "Nur bestimmte {{scope}}",
      limitHint: "Liest alles in {{module}}, ändert nur, was gewählt ist.",
      values: "{{scope}}, die {{name}} in {{module}} ändern darf",
      empty: "Ist nichts gewählt, darf {{name}} {{module}} nur lesen.",
      noValues: "{{module}} bietet noch nichts zur Auswahl.",
      changed: {
        CHANGE: "{{name}} darf {{module}} wieder ändern.",
        READ: "{{name}} darf {{module}} jetzt nur lesen.",
        NONE: "{{name}} sieht {{module}} nicht mehr.",
      },
      undo: "Rückgängig",
      busy: "Eine andere Änderung wird gerade gespeichert.",
    },
    agentPolicy: {
      title: "Agenten",
      hint: "Ein Agent arbeitet für einen Benutzer und darf nie mehr als dieser. Was du hier festlegst, gilt für jeden Agenten in diesem Projekt, egal was sein Benutzer ihm erlaubt hat.",
      off: "Agenten sind für dieses Projekt ausgeschaltet. Was hier steht, gilt, sobald sie eingeschaltet sind.",
      ownersOnly: "Nur die Eigentümer des Projekts ändern das.",
      mode: "Wenn ein Agent hier etwas ändert",
      modes: {
        ACCEPT_ALL: {
          label: "Sein Benutzer entscheidet",
          hint: "Ein Agent speichert, was seine Verbindung erlaubt, und schlägt nur dort vor, wo die Verbindung es sagt.",
        },
        SUGGEST_PER_AREA: {
          label: "Löschen wartet immer",
          hint: "Löschen wird ein Vorschlag; über alles andere entscheidet jede Verbindung, Bereich für Bereich.",
        },
        SUGGEST_DELICATE: {
          label: "Nur Neues wird gespeichert",
          hint: "Hinzufügen wird gespeichert; Bestehendes zu ändern oder zu löschen wird ein Vorschlag.",
        },
        SUGGEST_FIRST: {
          label: "Agenten schlagen nur vor",
          hint: "Nichts ändert sich, bis jemand annimmt.",
        },
      },
      actionsTitle: "Was Agenten hier dürfen",
      actions: {
        READ: "Lesen",
        ADD: "Hinzufügen",
        CHANGE: "Ändern",
        DELETE: "Löschen",
        COMMENT: "Kommentieren",
      },
      actionHints: {
        READ: "Immer: Ein Agent muss sehen, woran er arbeitet.",
        ADD: "Neue Dokumente, Einträge und Objekte.",
        CHANGE: "Bestehendes bearbeiten.",
        DELETE: "Dokumente, Einträge und Objekte entfernen.",
        COMMENT: "Kommentare für Menschen hinterlassen.",
      },
      verbs: {
        READ: "lesen",
        ADD: "hinzufügen",
        CHANGE: "ändern",
        DELETE: "löschen",
        COMMENT: "kommentieren",
      },
      mayDo: "Agenten dürfen hier {{actions}}.",
      acceptByOther: "Jemand anderes nimmt die Vorschläge eines Agenten an",
      acceptByOtherHint: "Der Benutzer hinter einem Agenten kann dessen Vorschläge nicht selbst annehmen.",
      acceptByOtherOn: "Die Vorschläge eines Agenten nimmt jemand anderes als sein Benutzer an.",
      newWriteTools: "Schreibende Werkzeuge, die Module später hinzufügen, funktionieren sofort",
      newWriteToolsHint: "Aus: Ein neues schreibendes Werkzeug wartet, bis der Benutzer hinter dem Agenten es erlaubt. Lesende Werkzeuge funktionieren immer.",
      newWriteToolsOn: "Schreibende Werkzeuge, die Module später hinzufügen, funktionieren für jeden Agenten sofort.",
      saved: "Agenten in {{project}}: {{mode}}.",
      undo: "Rückgängig",
    },
  },
};
