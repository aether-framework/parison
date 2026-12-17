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
 * Extension API packages: the types-only npm package a host module publishes for the modules that contribute to it.
 *
 * @remarks
 * Nothing crosses module bundles at run time except through the SDK. A module that opens a slot therefore keeps the
 * slot's types in one source file, usually `src/api.ts`, which declares them by augmenting the SDK's `SlotTypes`. The
 * preset checks that the file holds types only, emits its declarations and writes a `package.json` around them. The
 * package is installed as a development dependency of a contributor, whose editor then checks and completes
 * `contribute("<owner>/<slot>@<major>", ...)`. It has no run-time entry, so importing it in a bundle cannot work, and
 * the preset says so before it comes to that.
 *
 * TypeScript is loaded from the module's own dependency tree, like the build tools.
 *
 * @packageDocumentation
 */

import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join, relative, resolve } from "node:path";

import type ts from "typescript";

/** The npm scope of every extension API package. */
export const API_PACKAGE_SCOPE = "@parison-api";

/** The module namespace of `typescript`, as the preset loads it from the module's tree. */
export type TypeScript = typeof ts;

/**
 * Returns the name of the extension API package of a module.
 *
 * @example
 * ```ts
 * apiPackageName("core.translation"); // "@parison-api/core.translation"
 * ```
 *
 * @param moduleId - the module id
 * @returns the package name
 */
export function apiPackageName(moduleId: string): string {
  return `${API_PACKAGE_SCOPE}/${moduleId}`;
}

/**
 * Tells whether an import specifier names an extension API package, with or without a path inside it.
 *
 * @example
 * ```ts
 * isApiPackageSpecifier("@parison-api/core.translation"); // true
 * isApiPackageSpecifier("@parison/module-sdk");           // false
 * ```
 *
 * @param specifier - an import specifier
 * @returns `true` if it starts with the extension API scope
 */
export function isApiPackageSpecifier(specifier: string): boolean {
  return specifier.startsWith(`${API_PACKAGE_SCOPE}/`);
}

/**
 * The message for a bundle that imports an extension API package at run time.
 *
 * @param importer - what imports it: a file or a chunk, or an empty string if unknown
 * @param specifier - the specifier
 * @returns the message
 */
export function apiImportMessage(importer: string, specifier: string): string {
  const from = importer === "" ? "" : ` (imported by ${importer})`;
  return `"${specifier}" cannot be imported at run time${from}; it is another module's types package, and nothing `
    + "of another module is shared between bundles except through @parison/module-sdk. Write `import type` for its "
    + "types, and reach the module's behavior through a slot (`useSlot`, `contribute`).";
}

/** What the emission of an extension API package produced. */
export interface ApiEmission {
  /** The problems that stop the package: types-only violations and compile errors; empty on success. */
  readonly problems: readonly string[];
  /** The files written, as paths relative to the output directory, sorted; empty on failure. */
  readonly files: readonly string[];
}

/** The paths and facts the emission needs. */
export interface ApiEmitOptions {
  /** The module id. */
  readonly id: string;
  /** The absolute path of the API source file. */
  readonly entry: string;
  /** The absolute output directory; emptied before the package is written. */
  readonly outDir: string;
  /** The module's package root, whose `package.json` gives the version and dependency ranges. */
  readonly packageRoot: string;
  /** The version of the SDK the module is built against. */
  readonly sdkVersion: string;
  /** The directory that paths in messages are shown relative to. */
  readonly base: string;
}

/**
 * Returns the compiler options of the emission: declarations only, every import explicit about being a type.
 *
 * @param compiler - the TypeScript of the module's tree
 * @param entryDirectory - the directory of the API entry, the root of the emitted tree
 * @param outDir - the output directory
 * @returns the options
 */
function compilerOptions(compiler: TypeScript, entryDirectory: string, outDir: string): ts.CompilerOptions {
  return {
    target: compiler.ScriptTarget.ES2023,
    lib: ["lib.es2023.d.ts", "lib.dom.d.ts"],
    module: compiler.ModuleKind.ESNext,
    moduleResolution: compiler.ModuleResolutionKind.Bundler,
    jsx: compiler.JsxEmit.ReactJSX,
    strict: true,
    verbatimModuleSyntax: true,
    isolatedModules: true,
    skipLibCheck: true,
    allowImportingTsExtensions: true,
    rewriteRelativeImportExtensions: true,
    declaration: true,
    emitDeclarationOnly: true,
    types: [],
    rootDir: entryDirectory,
    outDir,
  };
}

/**
 * Checks that an extension API source holds types only, compiles it and writes the package.
 *
 * @remarks
 * The entry and every file it imports by a relative path are checked statement by statement: interfaces, type
 * aliases, `declare module` blocks with the same content, `import type` and `export type` pass; a `const`, function,
 * class, enum, `export default`, a plain `import` or an `export ... from` of values fails, because each would put code
 * into a package that must have none. The compiler then checks the types, with `verbatimModuleSyntax`, and emits the
 * declarations only.
 *
 * The output directory is emptied, then holds `index.d.ts` (the entry's declarations), the declarations of the files
 * it imports, and a `package.json` named by {@link apiPackageName}, with the module package's version, a peer
 * dependency on the SDK and `types` as the only condition of `exports`.
 *
 * @param compiler - the TypeScript of the module's tree
 * @param options - the paths and facts
 * @returns the problems, or the files written
 */
export function emitApiPackage(compiler: TypeScript, options: ApiEmitOptions): ApiEmission {
  const entryDirectory = dirname(options.entry);
  const compilerSettings = compilerOptions(compiler, entryDirectory, options.outDir);
  // The API augments the SDK's SlotTypes without necessarily importing it, and the compiler does not look for a
  // module that only an augmentation names; so the SDK's declarations join the program as a root.
  const sdk = compiler.resolveModuleName("@parison/module-sdk", options.entry, compilerSettings, compiler.sys)
    .resolvedModule?.resolvedFileName;
  const program = compiler.createProgram({
    rootNames: sdk === undefined ? [options.entry] : [options.entry, sdk],
    options: compilerSettings,
  });
  const own = program.getSourceFiles()
    .filter((file) => !file.isDeclarationFile && !file.fileName.includes("/node_modules/"));
  if (!own.some((file) => resolve(file.fileName) === resolve(options.entry))) {
    return { problems: [`${show(options.base, options.entry)} is not a TypeScript source file.`], files: [] };
  }
  const problems = own.flatMap((file) => checkTypesOnly(compiler, file, options.base));
  problems.push(...entryProblems(compiler, own, options));
  if (problems.length === 0) {
    problems.push(...[...program.getSyntacticDiagnostics(), ...program.getOptionsDiagnostics(),
      ...program.getSemanticDiagnostics(), ...program.getDeclarationDiagnostics()]
      .filter((diagnostic) => diagnostic.category === compiler.DiagnosticCategory.Error)
      .map((diagnostic) => describeDiagnostic(compiler, diagnostic, options.base)));
  }
  if (problems.length > 0) {
    return { problems, files: [] };
  }
  const emitted = new Map<string, string>();
  program.emit(undefined, (fileName, text) => {
    if (fileName.endsWith(".d.ts")) {
      emitted.set(relative(options.outDir, fileName).replaceAll("\\", "/"), text);
    }
  }, undefined, true);
  const entryName = relative(entryDirectory, options.entry).replace(/\.[cm]?[jt]sx?$/, ".d.ts").replaceAll("\\", "/");
  const entryText = emitted.get(entryName);
  if (entryText === undefined) {
    return { problems: [`The compiler emitted no declarations for ${show(options.base, options.entry)}.`], files: [] };
  }
  emitted.delete(entryName);
  emitted.set("index.d.ts", entryText);

  rmSync(options.outDir, { recursive: true, force: true });
  mkdirSync(options.outDir, { recursive: true });
  for (const [name, text] of emitted) {
    const path = join(options.outDir, name);
    mkdirSync(dirname(path), { recursive: true });
    writeFileSync(path, text);
  }
  writeFileSync(join(options.outDir, "package.json"),
    `${JSON.stringify(packageManifest(options, bareImports(own)), null, 2)}\n`);
  return { problems: [], files: [...emitted.keys(), "package.json"].sort() };
}

/**
 * Checks what only the entry file must satisfy: it is a module, and no other API file imports it.
 *
 * @param compiler - the TypeScript of the module's tree
 * @param files - the API's source files
 * @param options - the paths and facts
 * @returns the problems
 */
function entryProblems(compiler: TypeScript, files: readonly ts.SourceFile[], options: ApiEmitOptions): string[] {
  const problems: string[] = [];
  const bare = (path: string): string => resolve(path).replace(/\.[cm]?[jt]sx?$/, "");
  for (const file of files) {
    if (resolve(file.fileName) === resolve(options.entry)) {
      if (!compiler.isExternalModule(file)) {
        problems.push(`${show(options.base, options.entry)} has no import or export, so its \`declare module\` block `
          + "declares a new module instead of extending the SDK's; add `export {};`.");
      }
      continue;
    }
    for (const statement of file.statements) {
      const specifier = moduleSpecifierOf(compiler, statement);
      if (specifier?.startsWith(".") === true && bare(resolve(dirname(file.fileName), specifier)) === bare(options.entry)) {
        problems.push(`${show(options.base, file.fileName)} imports the API entry ${show(options.base, options.entry)}; `
          + "the entry becomes index.d.ts, so move what both need into a third file.");
      }
    }
  }
  return problems;
}

/**
 * Reads the module specifier of an import or export declaration.
 *
 * @param compiler - the TypeScript of the module's tree
 * @param statement - a top-level statement
 * @returns the specifier text, or `undefined` if the statement has none
 */
function moduleSpecifierOf(compiler: TypeScript, statement: ts.Statement): string | undefined {
  if ((compiler.isImportDeclaration(statement) || compiler.isExportDeclaration(statement))
    && statement.moduleSpecifier !== undefined && compiler.isStringLiteral(statement.moduleSpecifier)) {
    return statement.moduleSpecifier.text;
  }
  return undefined;
}

/**
 * Checks that a source file holds types only.
 *
 * @example
 * ```ts
 * // `export const LIMIT = 3;` on line 4 of src/api.ts:
 * // ["src/api.ts:4 declares a value (const LIMIT); an extension API package carries types only, ..."]
 * ```
 *
 * @param compiler - the TypeScript of the module's tree
 * @param file - the source file
 * @param base - the directory paths in messages are shown relative to
 * @returns one message per offending statement
 */
export function checkTypesOnly(compiler: TypeScript, file: ts.SourceFile, base: string): string[] {
  const problems: string[] = [];
  const where = (node: ts.Node): string =>
    `${show(base, file.fileName)}:${file.getLineAndCharacterOfPosition(node.getStart(file)).line + 1}`;
  const why = "an extension API package carries types only, because no code of one module may run inside another's "
    + "bundle. Keep the value in the module and describe its type here";
  const visit = (statements: readonly ts.Statement[]): void => {
    for (const statement of statements) {
      if (compiler.isInterfaceDeclaration(statement) || compiler.isTypeAliasDeclaration(statement)
        || compiler.isEmptyStatement(statement)) {
        continue;
      }
      if (compiler.isModuleDeclaration(statement)) {
        if (statement.body !== undefined && compiler.isModuleBlock(statement.body)) {
          visit(statement.body.statements);
        } else if (statement.body !== undefined) {
          problems.push(`${where(statement)} nests a namespace in a namespace; declare each one as its own block.`);
        }
        continue;
      }
      if (compiler.isImportDeclaration(statement)) {
        const clause = statement.importClause;
        if (clause === undefined) {
          problems.push(`${where(statement)} is a plain import, which runs the imported file; ${why}.`);
        } else if (!importIsTypeOnly(compiler, clause)) {
          problems.push(`${where(statement)} imports a value; write \`import type\`, because ${why}.`);
        }
        continue;
      }
      if (compiler.isExportDeclaration(statement)) {
        if (!exportIsTypeOnly(compiler, statement)) {
          problems.push(`${where(statement)} exports values; write \`export type\`, because ${why}.`);
        }
        continue;
      }
      problems.push(`${where(statement)} ${describeStatement(compiler, statement)}; ${why}.`);
    }
  };
  visit(file.statements);
  return problems;
}

/**
 * Tells whether an import clause brings in types only.
 *
 * @param compiler - the TypeScript of the module's tree
 * @param clause - the clause
 * @returns `true` for `import type …` and for named imports that are all marked `type`
 */
function importIsTypeOnly(compiler: TypeScript, clause: ts.ImportClause): boolean {
  if (clause.isTypeOnly) {
    return true;
  }
  const bindings = clause.namedBindings;
  return clause.name === undefined && bindings !== undefined && compiler.isNamedImports(bindings)
    && bindings.elements.every((element) => element.isTypeOnly);
}

/**
 * Tells whether an export declaration exports types only.
 *
 * @param compiler - the TypeScript of the module's tree
 * @param declaration - the declaration
 * @returns `true` for `export type …`, for named exports that are all marked `type`, and for an empty `export {}`
 */
function exportIsTypeOnly(compiler: TypeScript, declaration: ts.ExportDeclaration): boolean {
  if (declaration.isTypeOnly) {
    return true;
  }
  const clause = declaration.exportClause;
  return clause !== undefined && compiler.isNamedExports(clause)
    && clause.elements.every((element) => element.isTypeOnly);
}

/**
 * Describes a statement that is not allowed, for a message.
 *
 * @param compiler - the TypeScript of the module's tree
 * @param statement - the statement
 * @returns a phrase such as "declares a value (const LIMIT)"
 */
function describeStatement(compiler: TypeScript, statement: ts.Statement): string {
  if (compiler.isVariableStatement(statement)) {
    const names = statement.declarationList.declarations.map((declaration) => compiler.isIdentifier(declaration.name) ? declaration.name.text : "…").join(", ");
    const keyword = (statement.declarationList.flags & compiler.NodeFlags.Const) !== 0 ? "const"
      : (statement.declarationList.flags & compiler.NodeFlags.Let) !== 0 ? "let" : "var";
    return `declares a value (${keyword} ${names})`;
  }
  if (compiler.isFunctionDeclaration(statement)) {
    return `declares a function${statement.name === undefined ? "" : ` (${statement.name.text})`}`;
  }
  if (compiler.isClassDeclaration(statement)) {
    return `declares a class${statement.name === undefined ? "" : ` (${statement.name.text})`}`;
  }
  if (compiler.isEnumDeclaration(statement)) {
    return `declares an enum (${statement.name.text}), which is a value`;
  }
  if (compiler.isExportAssignment(statement)) {
    return "has an export default or export =";
  }
  if (compiler.isImportEqualsDeclaration(statement)) {
    return "has an import =";
  }
  return `contains a statement that is not a type declaration (${compiler.SyntaxKind[statement.kind] ?? "unknown"})`;
}

/**
 * Formats a compiler diagnostic.
 *
 * @param compiler - the TypeScript of the module's tree
 * @param diagnostic - the diagnostic
 * @param base - the directory paths are shown relative to
 * @returns `file:line TSnnnn message`
 */
function describeDiagnostic(compiler: TypeScript, diagnostic: ts.Diagnostic, base: string): string {
  const text = `TS${diagnostic.code} ${compiler.flattenDiagnosticMessageText(diagnostic.messageText, "\n")}`;
  if (diagnostic.file === undefined || diagnostic.start === undefined) {
    return text;
  }
  const line = diagnostic.file.getLineAndCharacterOfPosition(diagnostic.start).line + 1;
  return `${show(base, diagnostic.file.fileName)}:${line} ${text}`;
}

/**
 * Lists the bare packages the API's own files import, other than the SDK.
 *
 * @param files - the API's source files
 * @returns the package names, sorted
 */
function bareImports(files: readonly ts.SourceFile[]): string[] {
  const names = new Set<string>();
  for (const file of files) {
    for (const match of file.text.matchAll(/\b(?:from|import)\s*["']([^"'.][^"']*)["']/g)) {
      const specifier = match[1] ?? "";
      const parts = specifier.split("/");
      const name = specifier.startsWith("@") ? parts.slice(0, 2).join("/") : (parts[0] ?? "");
      if (name !== "@parison/module-sdk") {
        names.add(name);
      }
    }
  }
  return [...names].sort();
}

/**
 * Builds the package's `package.json`.
 *
 * @param options - the paths and facts
 * @param bare - the other packages the declarations import
 * @returns the manifest
 */
function packageManifest(options: ApiEmitOptions, bare: readonly string[]): Record<string, unknown> {
  const own = readJson(join(options.packageRoot, "package.json"));
  const ranges = { ...asStrings(own["devDependencies"]), ...asStrings(own["peerDependencies"]),
    ...asStrings(own["dependencies"]) };
  const peers: Record<string, string> = { "@parison/module-sdk": `^${options.sdkVersion}` };
  for (const name of bare) {
    const range = ranges[name];
    if (range !== undefined) {
      peers[name] = range;
    }
  }
  const license = own["license"];
  return {
    name: apiPackageName(options.id),
    version: typeof own["version"] === "string" ? own["version"] : "0.0.0",
    description: `The types of the slots that the module ${options.id} opens, for the modules that contribute to it.`,
    ...(typeof license === "string" ? { license } : {}),
    type: "module",
    sideEffects: false,
    types: "./index.d.ts",
    exports: { ".": { types: "./index.d.ts" }, "./package.json": "./package.json" },
    files: ["**/*.d.ts"],
    peerDependencies: peers,
  };
}

/**
 * Reads a JSON object from a file.
 *
 * @param path - the file
 * @returns the object, empty if the file does not exist
 */
function readJson(path: string): Record<string, unknown> {
  if (!existsSync(path)) {
    return {};
  }
  const value: unknown = JSON.parse(readFileSync(path, "utf8"));
  return typeof value === "object" && value !== null ? { ...value } : {};
}

/**
 * Narrows a value to a record of its string values.
 *
 * @param value - any value
 * @returns the string entries, or an empty record
 */
function asStrings(value: unknown): Record<string, string> {
  if (typeof value !== "object" || value === null) {
    return {};
  }
  return Object.fromEntries(Object.entries(value).filter((entry): entry is [string, string] => typeof entry[1] === "string"));
}

/**
 * Shows a path relative to the base, with `/` separators.
 *
 * @param base - the base directory
 * @param path - the path
 * @returns the relative path
 */
function show(base: string, path: string): string {
  return relative(base, path).replaceAll("\\", "/");
}
