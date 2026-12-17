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
 * The dialog that creates a document in a content area of a project.
 *
 * @packageDocumentation
 */

import { Button, cn, Dialog, ErrorMessage, Input, Label } from "@parison/ui";
import { useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { createDocument } from "@/api/parison";
import type { Folder } from "@/api/folders";
import { pickLocalized, type DocumentSummary, type DocumentTypeInfo, type ModuleInfo, type Project } from "@/api/types";
import { documentsChanged } from "@/editor/tabs/documentChanges";
import { locationOf, nameProblem, nameTakenIn } from "@/editor/explorer/folderTree";
import { documentTitle, moduleName } from "@/lib/moduleNames";
import { moduleLooks } from "@/lib/modules";

/**
 * Names the folder of a content area as the project tree shows it: the last part of the module's id.
 *
 * @example
 * ```ts
 * folderOf("acme.dialogue"); // "dialogue"
 * ```
 *
 * @param moduleId - the module's id, such as `acme.dialogue`
 * @returns the folder name, such as `dialogue`
 */
export function folderOf(moduleId: string): string {
  return moduleId.slice(moduleId.lastIndexOf(".") + 1);
}

/**
 * Names a module the way the person reading the interface knows it: the module's own name in the interface language,
 * else its name as declared, else its id.
 *
 * @example
 * ```ts
 * moduleTitle(module, "acme.dialogue", "de"); // "Dialoge"
 * ```
 *
 * @param module - the module, if it is installed
 * @param id - the module's id, for a module that is not installed
 * @param language - the interface language's BCP 47 tag
 * @returns the name
 */
export function moduleTitle(module: ModuleInfo | undefined, id: string, language: string): string {
  return moduleName(module === undefined ? undefined : [module], id, language);
}

/**
 * Names a document type the way the person reading the interface knows it, such as "Translation table": the name the
 * module declared, in the interface language. A type that declares none has no human name.
 *
 * @example
 * ```ts
 * typeTitle(type, "ja"); // "翻訳テーブル"
 * ```
 *
 * @param type - the document type, if the module still declares it
 * @param language - the interface language's BCP 47 tag
 * @returns the name, or `null` when the module declares none
 */
export function typeTitle(type: DocumentTypeInfo | undefined, language: string): string | null {
  return type?.displayName === undefined ? null : pickLocalized(type.displayName, language);
}

/**
 * The content areas a project can take new documents in: the installed modules the project uses that loaded, since the
 * server creates documents only of those.
 *
 * @param project - the project
 * @param modules - the installed modules, if known
 * @returns the modules, in the server's order
 */
function areasOf(project: Project, modules: ModuleInfo[] | undefined): ModuleInfo[] {
  return (modules ?? []).filter((module) => module.id !== null && module.state === "ACTIVE" && project.modules.includes(module.id));
}

/**
 * Tells whether a new document can go into a content area of a project: the project uses the module, and the module
 * is installed and loaded. A module the project still uses but that is gone from the server, or failed to load, has no
 * document types to create.
 *
 * @example
 * ```ts
 * canCreateIn(project, modules, "acme.dialogue"); // true while the project uses the loaded module
 * ```
 *
 * @param project - the project
 * @param modules - the installed modules, if known; unknown modules allow nothing yet
 * @param moduleId - the module's id
 * @returns whether the content area takes new documents
 */
export function canCreateIn(project: Project, modules: ModuleInfo[] | undefined, moduleId: string): boolean {
  return areasOf(project, modules).some((module) => module.id === moduleId);
}

/**
 * The problem type of the server's refusal of a second document of a type a project holds once.
 */
export const ONE_PER_PROJECT = "urn:parison:problem:one-per-project";

/**
 * The document a project already holds of a type it holds once, as far as the person may know it.
 */
export interface HeldOne {
  /** The document's id, or `null` when it is in a place the person cannot open. */
  readonly id: string | null;
  /** The document's name, or `null` when the person cannot open it. */
  readonly name: string | null;
  /** Whether it is in the trash, where it keeps its place until the trash is emptied. */
  readonly inTrash: boolean;
}

/**
 * Finds the document a project holds of a type it holds once, among the project's documents.
 *
 * @example
 * ```ts
 * heldOne("acme.atlas", atlasType, documents); // { id: "0193…", name: "World", inTrash: false }
 * ```
 *
 * @param moduleId - the type's module
 * @param type - the type, if known
 * @param documents - the project's documents, as far as they are known
 * @returns the document, or `null` when the type is not held once or the project's documents do not hold it
 */
export function heldOne(moduleId: string, type: DocumentTypeInfo | undefined, documents: readonly DocumentSummary[]): HeldOne | null {
  if (type?.onePerProject !== true) {
    return null;
  }
  const found = documents.find((document) => document.module === moduleId && document.type === type.name);
  return found === undefined ? null : { id: found.id, name: found.name, inTrash: false };
}

/**
 * Reads the document a refusal of a second document of a type held once names.
 *
 * @example
 * ```ts
 * refusedOne(error); // { id: "0193…", name: "World", inTrash: false } for a one-per-project refusal
 * ```
 *
 * @param error - what the creation failed with
 * @returns the document the refusal names, or `null` when the failure is another
 */
export function refusedOne(error: unknown): HeldOne | null {
  if (typeof error !== "object" || error === null || (error as { type?: unknown }).type !== ONE_PER_PROJECT) {
    return null;
  }
  const taken = (error as { body?: { keysTaken?: unknown } }).body?.keysTaken;
  const first: unknown = Array.isArray(taken) ? taken[0] : undefined;
  const holder = typeof first === "object" && first !== null ? (first as Record<string, unknown>) : {};
  const id = typeof holder.document === "string" ? holder.document : null;
  const name = typeof holder.documentName === "string" && holder.documentName !== "" ? holder.documentName : null;
  return { id: name === null ? null : id, name: id === null ? null : name, inTrash: holder.inTrash === true };
}

/**
 * Asks what to create and what to call it, and creates the document.
 *
 * @remarks
 * The dialog says what it makes: its title names the document type as the module declares it ("New translation
 * table"), and a line under it says where the document goes. The content areas are the loaded modules the project uses
 * (see {@link canCreateIn}), shown with their icons and their names in the interface language; the type is asked only
 * when the chosen module has more than one, by its name and description. The dialog starts on the content area the user
 * came from; when that area takes no documents it starts on none and asks, rather than putting the document somewhere
 * else unasked. The document goes into the folder the dialog was opened for, which the line under the title names
 * ("Added to Chapters › 01 Harbor in Starely"), or at the top of the project. The create button is not disabled for
 * want of a name: the browser reports the empty field on submit; a name that something in the same folder already has
 * (a folder or a document of any type, ignoring case), or one that breaks the rules every name follows, is refused with
 * the reason beside the field, as the server would.
 *
 * A type a project holds only once (such as a project's one world) is never a dead choice: when the project already
 * holds it, its choice says "Already there", the name field gives way to a sentence that names the existing document,
 * and the dialog's action opens that document instead of creating one. A content area whose every type is held says so
 * too. The same sentence, in the interface language, replaces the server's refusal when the dialog did not know (the
 * document was created meanwhile, or lies in the trash); a document in the trash or out of the person's sight is
 * named without an action to open it.
 *
 * @param props - the project, the installed modules, the project's documents if known, the folder it goes into and
 *   the project's folders to name it and to check names, where to start, what closing, creating and opening an
 *   existing document do (opening falls back to what creating does), and what places the focus when the dialog closes
 *   (it returns `true` if it placed it, else the focus goes back to where the dialog was opened from)
 * @returns the dialog
 */
export function NewDocument({
  project,
  modules,
  documents,
  folder = null,
  folders = [],
  initialModule,
  initialType,
  onClose,
  onCreated,
  onOpen,
  onReturnFocus,
}: {
  project: Project;
  modules: ModuleInfo[] | undefined;
  documents?: DocumentSummary[];
  folder?: string | null;
  folders?: readonly Folder[];
  initialModule: string;
  initialType?: string;
  onClose: () => void;
  onCreated: (id: string) => void;
  onOpen?: (id: string) => void;
  onReturnFocus?: () => boolean;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const look = moduleLooks(modules, i18n.language);
  const areas = areasOf(project, modules);
  const [module, setModule] = useState(areas.some((area) => area.id === initialModule) ? initialModule : "");
  const area = areas.find((candidate) => candidate.id === module);
  const types = area?.documents ?? [];
  const [type, setType] = useState(initialType ?? "");
  const chosen = types.find((candidate) => candidate.name === type) ?? types[0];
  const chosenType = chosen?.name ?? "";
  const typeName = typeTitle(chosen, i18n.language);
  const place = locationOf(folder, folders);
  const [name, setName] = useState("");
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const input = useRef<HTMLInputElement>(null);
  const trimmed = name.trim();
  const rule = nameProblem(name);
  const taken = trimmed !== "" && nameTakenIn(trimmed, folder, folders, documents ?? []);
  const note = rule !== null && rule !== "empty" ? t(`folders.nameProblem.${rule}`) : taken ? t("editor.nameTaken", { name: trimmed }) : null;
  const known = documents ?? [];
  const held = heldOne(module, chosen, known) ?? refusedOne(failure);
  const openable = held !== null && held.id !== null && !held.inTrash ? held : null;
  const heldTitle = held === null || held.name === null ? null : documentTitle({ module, type: chosenType, name: held.name }, modules, i18n.language);
  const heldWords = typeName ?? moduleTitle(area, module, i18n.language);
  const heldSentence =
    held === null
      ? null
      : held.name === null
        ? t("editor.onlyOneHidden", { type: heldWords })
        : t(held.inTrash ? "editor.onlyOneInTrash" : "editor.onlyOne", { type: heldWords, name: heldTitle ?? held.name });
  const allHeld = (candidate: ModuleInfo): boolean =>
    candidate.documents.length > 0 && candidate.documents.every((one) => heldOne(candidate.id ?? "", one, known) !== null);

  const choose = (apply: () => void): void => {
    setFailure(null);
    apply();
  };

  const submit = (): void => {
    if (held !== null) {
      if (openable !== null && openable.id !== null) {
        (onOpen ?? onCreated)(openable.id);
      }
      return;
    }
    if (note !== null || trimmed === "" || chosenType === "") {
      input.current?.focus();
      return;
    }
    setFailure(null);
    setRunning(true);
    createDocument(project.id, module, chosenType, trimmed, folder)
      .then((created) => {
        documentsChanged(project.id);
        onCreated(created.summary.id);
      })
      .catch((reason: unknown) => setFailure(reason))
      .finally(() => setRunning(false));
  };

  const choice = (selected: boolean): string =>
    cn(
      "flex min-h-9 cursor-pointer items-center gap-2.5 rounded-[9px] border px-3 py-1.5 text-ui has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-ring",
      selected ? "border-primary bg-glass-selected font-medium" : "border-border hover:bg-glass-hover",
    );

  const title = typeName === null || held !== null ? t("editor.newDocument") : t("editor.newDocumentOf", { type: typeName });
  const confirm =
    openable !== null ? t("editor.openExisting", { name: heldTitle ?? openable.name }) : typeName === null ? t("editor.create") : t("editor.createOf", { type: typeName });

  return (
    <Dialog
      open
      onOpenChange={(open) => (open ? null : onClose())}
      title={title}
      description={place === "" ? t("folders.createsAtTop", { project: project.name }) : t("editor.createsIn", { place, project: project.name })}
      onSubmit={submit}
      initialFocus={input}
      returnFocus={() => {
        // The caller places the focus itself (on the new row, or on the row the dialog came from) and says whether it did.
        if (onReturnFocus?.() === true) {
          const placed = window.document.activeElement;
          return placed instanceof HTMLElement && placed !== window.document.body ? placed : null;
        }
        return null;
      }}
      footer={
        <>
          <Button type="button" variant="tertiary" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          {held !== null && openable === null ? null : (
            <Button type="submit" disabled={running || chosenType === ""}>
              {confirm}
            </Button>
          )}
        </>
      }
    >
      <div className="flex flex-col gap-4">
        {areas.length === 0 ? <p className="text-ui text-text-secondary">{t("editor.emptyTree")}</p> : null}
        {areas.length > 1 || (areas.length === 1 && module === "") ? (
          <fieldset className="flex flex-col gap-2">
            <legend className="mb-2 text-ui font-medium">{t("editor.contentArea")}</legend>
            <div className="grid gap-2 sm:grid-cols-2">
              {areas.map((candidate) => {
                const areaLook = look(candidate.id ?? "");
                const Icon = areaLook.icon;
                return (
                  <label key={candidate.id} className={choice(candidate.id === module)}>
                    <input
                      type="radio"
                      name="area"
                      className="sr-only"
                      checked={candidate.id === module}
                      onChange={() => choose(() => setModule(candidate.id ?? ""))}
                    />
                    <Icon aria-hidden className="size-4 shrink-0" style={{ color: areaLook.color }} />
                    <span className="truncate">{moduleTitle(candidate, candidate.id ?? "", i18n.language)}</span>
                    {allHeld(candidate) ? <span className="ml-auto shrink-0 text-caption font-normal text-text-secondary">{t("editor.alreadyThere")}</span> : null}
                  </label>
                );
              })}
            </div>
          </fieldset>
        ) : null}
        {types.length > 1 ? (
          <fieldset className="flex flex-col gap-2">
            <legend className="mb-2 text-ui font-medium">{t("editor.documentType")}</legend>
            <div className="grid gap-2">
              {types.map((candidate) => {
                const candidateName = typeTitle(candidate, i18n.language) ?? candidate.name;
                const about = candidate.description === undefined ? null : pickLocalized(candidate.description, i18n.language);
                return (
                  <label key={candidate.name} className={cn(choice(candidate.name === chosenType), "flex-col items-start gap-0")}>
                    <input
                      type="radio"
                      name="type"
                      className="sr-only"
                      checked={candidate.name === chosenType}
                      onChange={() => choose(() => setType(candidate.name))}
                    />
                    <span>
                      {candidateName}
                      {heldOne(module, candidate, known) === null ? null : (
                        <span className="text-caption font-normal text-text-secondary"> · {t("editor.alreadyThere")}</span>
                      )}
                    </span>
                    {about === null ? null : <span className="text-caption font-normal text-text-secondary">{about}</span>}
                  </label>
                );
              })}
            </div>
          </fieldset>
        ) : null}
        {/* A type held once and already there takes no name: the sentence names the document the action opens. */}
        <p aria-live="polite" className={heldSentence === null ? "sr-only" : "text-ui text-pretty"}>
          {heldSentence}
        </p>
        {held !== null ? null : (
          <div className="flex flex-col gap-2">
            <Label htmlFor="new-document-name">{t("editor.documentName")}</Label>
            <Input
              ref={input}
              id="new-document-name"
              required
              maxLength={200}
              aria-invalid={note !== null}
              aria-describedby="new-document-note"
              value={name}
              onChange={(event) => setName(event.target.value)}
            />
            {/* Takes no room while there is nothing to say, so the field is not followed by a gap. */}
            <p id="new-document-note" aria-live="polite" className={note !== null ? "text-caption text-pretty text-state-problem-text" : "sr-only"}>
              {note}
            </p>
          </div>
        )}
        {failure === null || refusedOne(failure) !== null ? null : <ErrorMessage error={failure} />}
      </div>
    </Dialog>
  );
}
