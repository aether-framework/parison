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
 * What the document area shows: the module's view, mounted in its scope and error boundary, or the document's data.
 *
 * @packageDocumentation
 */

import type { DocumentViewDefinition, EditorContext, ViewComponent } from "@parison/module-sdk";
import { HostProvider, moduleScopeClass, ViewScope, type DocumentRead, type DocumentStore, type HostBridge } from "@parison/module-sdk/host";
import { Loading, PortalContainerProvider } from "@parison/ui";
import { Bug, PackageX, RotateCw } from "lucide-react";
import {
  Component,
  createContext,
  lazy,
  Suspense,
  use,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ErrorInfo,
  type LazyExoticComponent,
  type ReactElement,
  type ReactNode,
} from "react";
import { createPortal } from "react-dom";
import { useTranslation } from "react-i18next";

import type { Project } from "@/api/types";
import { DataView } from "@/modules/view/DataView";
import { useStoreSnapshot } from "@/modules/bridge/host";
import { isFetchError, isLinkError, ModuleLoadError, type LoadedModule, type ModuleSource } from "@/modules/runtime/loader";
import { PaneState, StripButton } from "@/modules/bridge/parts";
import { findDocument, moduleRuntime, openDocument, reloadForUpdate } from "@/modules/runtime/runtime";

/**
 * The properties of {@link ModuleDocumentView}.
 */
export interface ModuleDocumentViewProps {
  /** The project of the document. */
  readonly project: Project;
  /** The shell's own read of the document, which seeds its store. */
  readonly seed: DocumentRead;
  /** Where the module's UI comes from, or `null` when the module has none. */
  readonly source: ModuleSource | null;
  /** The name of the module, as users see it. */
  readonly moduleName: string;
  /** The id of the element that names the document, for the data view's grid. */
  readonly labeledBy: string;
  /**
   * Set while the project has turned the document's module off: the module's view is not used, and the document's
   * data is shown read only under this sentence, with `offAction` beside it.
   */
  readonly turnedOff?: string;
  /** What a person who may turn the module on again can do about it, such as a link to the project's modules. */
  readonly offAction?: ReactNode;
  /**
   * Called with `true` when the document's data is shown in place of the module's view, and with `false` when that
   * read-only data view goes away again, so the screen can hide what only an editor needs: the save state, the
   * document's actions and its progress.
   *
   * @param shown - whether the data view is showing
   */
  readonly onDataView?: (shown: boolean) => void;
  /**
   * Called with `true` while the mounted view shows the document's suggestions itself (its definition says
   * `suggestions: "own"`), and with `false` when it does not or goes away, so the screen's header only counts them
   * there instead of listing them.
   *
   * @param own - whether the view shows them
   */
  readonly onOwnSuggestions?: (own: boolean) => void;
}

/** The callback of {@link ModuleDocumentViewProps.onDataView} for the data views below, or `null` without one. */
const DataViewSignal = createContext<((shown: boolean) => void) | null>(null);

/** The callback of {@link ModuleDocumentViewProps.onOwnSuggestions} for the view below, or `null` without one. */
const OwnSuggestionsSignal = createContext<((own: boolean) => void) | null>(null);

/**
 * Shows a document: the module's view when there is one that fits, otherwise its data.
 *
 * @remarks
 * - Without a UI the document's data is shown read only.
 * - While the project has turned the module off, its data is shown read only with `turnedOff` saying why; the module's
 *   view is not loaded.
 * - With one, the module is loaded and the view for the document's type mounted inside Suspense, an error boundary
 *   and the SDK's `ViewScope`, in an element that carries the module's scope class, with a portal container of the
 *   same class at the end of the body for its overlays.
 * - A document whose data version is not the one the loaded bundle's views were written for shows its data instead.
 * - A view that throws is contained: the boundary offers to try again or to show the data, and the technical detail.
 *
 * The boundary is keyed by document and entry URL, so a rebuilt module in development mounts afresh. Its retry first
 * clears the store's fault, the error the document type's `parse` or `validate` threw, and re-reads the document.
 *
 * Whenever the data is shown instead of a view, for any of these reasons, `onDataView` hears it. While a view that
 * shows the document's suggestions itself is mounted, `onOwnSuggestions` hears `true`.
 *
 * @param props - the project, the seed, the source, the module's name, the heading's id and the data view signal
 * @returns the document area
 */
export function ModuleDocumentView({ onDataView, onOwnSuggestions, ...props }: ModuleDocumentViewProps): ReactElement {
  return (
    <DataViewSignal value={onDataView ?? null}>
      <OwnSuggestionsSignal value={onOwnSuggestions ?? null}>
        <DocumentArea {...props} />
      </OwnSuggestionsSignal>
    </DataViewSignal>
  );
}

/**
 * The document area inside the data view signal: the module's view, or the document's data.
 *
 * @param props - the project, the seed, the source, the module's name and the heading's id
 * @returns the document area
 */
function DocumentArea({ project, seed, source, moduleName, labeledBy, turnedOff, offAction }: ModuleDocumentViewProps): ReactElement {
  const { t } = useTranslation();
  const [showData, setShowData] = useState(false);
  const [attempt, setAttempt] = useState(0);
  if (turnedOff !== undefined) {
    return (
      <StoreDataView
        projectId={project.id}
        seed={seed}
        labeledBy={labeledBy}
        title={t("dataView.offTitle")}
        note={turnedOff}
        {...(offAction === undefined ? {} : { more: offAction })}
      />
    );
  }
  if (source === null) {
    return <StoreDataView projectId={project.id} seed={seed} labeledBy={labeledBy} />;
  }
  if (showData) {
    return (
      <StoreDataView
        projectId={project.id}
        seed={seed}
        labeledBy={labeledBy}
        title={t("dataView.insteadTitle")}
        note={t("moduleView.viewFailedText")}
        onBack={() => {
          setShowData(false);
          setAttempt((value) => value + 1);
        }}
      />
    );
  }
  return (
    <ModuleBoundary
      key={`${seed.summary.id}\n${source.entry}\n${attempt}`}
      moduleId={source.id}
      moduleName={moduleName}
      onRetry={() => {
        const store = findDocument(seed.summary.id);
        void (store === null ? Promise.resolve() : store.clearFault()).then(() => setAttempt((value) => value + 1));
      }}
      onShowData={() => setShowData(true)}
    >
      <Suspense fallback={<Loading pane />}>
        <LoadedDocumentView project={project} seed={seed} source={source} moduleName={moduleName} labeledBy={labeledBy} />
      </Suspense>
    </ModuleBoundary>
  );
}

/**
 * The view of a loaded module, or the document's data when the module has no fitting view.
 *
 * @param props - the project, the seed, the source, the module's name and the heading's id
 * @returns the view
 */
function LoadedDocumentView({ project, seed, source, moduleName, labeledBy }: ModuleDocumentViewProps & { source: ModuleSource }): ReactElement {
  const { t } = useTranslation();
  const loaded = use(moduleRuntime().loader.load(source));
  const summary = seed.summary;
  const view = loaded.definition.views.find(
    (candidate) => candidate.documentType.module === summary.module && candidate.documentType.name === summary.type,
  );
  const store = useMemo(
    () => openDocument(project.id, seed, view?.documentType ?? null),
    // The store is opened once per document and view; a later seed reaches it through the registry.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [project.id, summary.id, view],
  );
  const snapshot = useStoreSnapshot(store);
  const current = snapshot?.summary ?? summary;
  const ownSuggestions = use(OwnSuggestionsSignal);
  const own = view?.suggestions === "own";
  useEffect(() => {
    if (ownSuggestions === null || !own) {
      return undefined;
    }
    ownSuggestions(true);
    return () => ownSuggestions(false);
  }, [ownSuggestions, own]);
  if (view === undefined) {
    return <StoreDataView projectId={project.id} seed={seed} labeledBy={labeledBy} note={t("moduleView.noEditor", { name: moduleName })} />;
  }
  const expected = loaded.source.documents[summary.type];
  if (expected !== undefined && expected !== current.dataVersion) {
    return (
      <StoreDataView
        projectId={project.id}
        seed={seed}
        labeledBy={labeledBy}
        title={t("dataView.otherVersionTitle")}
        note={t("moduleView.otherDataVersion")}
        onReload={reloadForUpdate}
      />
    );
  }
  const context: EditorContext = {
    project: { id: project.id, name: project.name },
    document: { id: current.id, module: current.module, type: current.type, name: current.name },
  };
  return <MountedView loaded={loaded} view={view} store={store} context={context} />;
}

/** The lazily loaded component of each view definition, so a view's `load` runs once per loaded bundle. */
const viewComponents = new WeakMap<DocumentViewDefinition<unknown>, LazyExoticComponent<ViewComponent>>();

/**
 * Turns the failure of a view's `load` into the load error the boundary explains.
 *
 * @remarks
 * A chunk that could not be fetched, which after an update usually means the server no longer has it, is
 * `unreachable` and makes the shell check whether the server changed; a chunk that imports what the shell does not
 * provide needs a newer Parison; anything else failed while the chunk was evaluated.
 *
 * @param moduleId - the module id
 * @param viewId - the view id
 * @param error - what `load` rejected with
 * @returns the load error
 */
export function viewLoadError(moduleId: string, viewId: string, error: unknown): ModuleLoadError {
  const message = error instanceof Error ? error.message : String(error);
  if (isLinkError(error)) {
    return new ModuleLoadError(moduleId, "newerParison", `The view ${viewId} of ${moduleId} imports something this shell does not provide: ${message}`, error);
  }
  if (isFetchError(error) || (error instanceof Error && /unable to preload/i.test(message))) {
    void moduleRuntime().updates.check();
    return new ModuleLoadError(moduleId, "unreachable", `The view ${viewId} of ${moduleId} could not be fetched: ${message}`, error);
  }
  return new ModuleLoadError(moduleId, "invalid", `The view ${viewId} of ${moduleId} failed while it was loaded: ${message}`, error);
}

/**
 * Returns the lazily loaded component of a view.
 *
 * @param moduleId - the module id, for the load error
 * @param view - the view definition
 * @returns the component
 */
function viewComponent(moduleId: string, view: DocumentViewDefinition<unknown>): LazyExoticComponent<ViewComponent> {
  let component = viewComponents.get(view);
  if (component === undefined) {
    component = lazy(async () => {
      try {
        return { default: await view.load() };
      } catch (error) {
        // A failed load is tried again after the boundary's retry.
        viewComponents.delete(view);
        throw viewLoadError(moduleId, view.id, error);
      }
    });
    viewComponents.set(view, component);
  }
  return component;
}

/**
 * The properties of a mounted view, as each document view contract's adapter receives them.
 */
interface MountedViewProps {
  /** The loaded module. */
  readonly loaded: LoadedModule;
  /** The view definition. */
  readonly view: DocumentViewDefinition<unknown>;
  /** The document's store, opened with the view's type. */
  readonly store: DocumentStore;
  /** The project and document. */
  readonly context: EditorContext;
}

/**
 * How the shell mounts a view of each document view contract version.
 *
 * @remarks
 * Version 1 gets `ViewScope` and the SDK's hooks. When the contract changes incompatibly, the previous version keeps
 * an adapter here for at least one minor release.
 */
const VIEW_ADAPTERS: Readonly<Record<number, (props: MountedViewProps) => ReactElement>> = {
  1: ({ loaded, view, store, context }) => {
    const View = viewComponent(loaded.definition.id, view);
    return (
      <ViewScope moduleId={loaded.definition.id} viewId={view.id} context={context} store={store}>
        <ViewConfirms>
          <View />
        </ViewConfirms>
      </ViewScope>
    );
  },
};

/**
 * Hands the view a bridge whose questions are withdrawn when the view unmounts, so a confirm dialog never outlives
 * the view that asked.
 *
 * @param props - the view
 * @returns the view under its own bridge
 */
function ViewConfirms({ children }: { children: ReactNode }): ReactElement {
  const [scoped] = useState(() => {
    const bridge = moduleRuntime().bridge;
    const asked = new Set<AbortController>();
    const confirm: HostBridge["confirm"] = (request) => {
      const controller = new AbortController();
      asked.add(controller);
      return bridge.ask(request, controller.signal).finally(() => asked.delete(controller));
    };
    const viewBridge: HostBridge = { ...bridge, confirm };
    return { bridge: viewBridge, asked };
  });
  useEffect(() => () => {
    for (const controller of [...scoped.asked]) {
      controller.abort();
    }
  }, [scoped]);
  return <HostProvider bridge={scoped.bridge}>{children}</HostProvider>;
}

/**
 * Mounts a view in the module's scope, with a portal container for its overlays.
 *
 * @param props - the loaded module, the view, the store and the context
 * @returns the view
 */
function MountedView(props: MountedViewProps): ReactElement {
  const [overlays, setOverlays] = useState<HTMLElement | null>(null);
  const scope = moduleScopeClass(props.loaded.definition.id);
  const Adapter = VIEW_ADAPTERS[props.loaded.documentView];
  if (Adapter === undefined) {
    throw new ModuleLoadError(props.loaded.definition.id, "newerParison", `No adapter for document view contract ${props.loaded.documentView}.`);
  }
  return (
    <div className={`${scope} flex min-h-0 flex-1 flex-col`} data-parison-module={props.loaded.definition.id}>
      <PortalContainerProvider container={overlays}>
        <Adapter {...props} />
      </PortalContainerProvider>
      {createPortal(<div ref={setOverlays} className={scope} data-parison-overlays={props.loaded.definition.id} />, document.body)}
    </div>
  );
}

/**
 * The document's data, read only, from its store when it is open: the local changes are what the user needs to see.
 * A document stored in parts shows its head alone, with a note that its parts are left out.
 *
 * @param props - the project, the seed, the heading's id, an optional note, the ways back or to reload, and any
 *   further action beside them
 * @returns the data view
 */
function StoreDataView({
  projectId,
  seed,
  labeledBy,
  title,
  note,
  onBack,
  onReload,
  more,
}: {
  projectId: string;
  seed: DocumentRead;
  labeledBy: string;
  title?: string;
  note?: string;
  onBack?: () => void;
  onReload?: () => void;
  more?: ReactNode;
}): ReactElement {
  const { t } = useTranslation();
  const store = useMemo(
    () => openDocument(projectId, seed, null),
    // Opened once per document; a later seed reaches the store through the registry.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [projectId, seed.summary.id],
  );
  const snapshot = useStoreSnapshot(store);
  const content = snapshot?.handle.content ?? seed.content;
  const signal = useContext(DataViewSignal);
  useEffect(() => {
    if (signal === null) {
      return undefined;
    }
    signal(true);
    return () => signal(false);
  }, [signal]);
  return (
    <DataView
      content={content}
      labeledBy={labeledBy}
      headOnly={store.headOnly}
      {...(title === undefined ? {} : { title })}
      {...(note === undefined ? {} : { reason: note })}
      actions={
        onReload === undefined && onBack === undefined && more === undefined ? undefined : (
          <>
            {onReload === undefined ? null : <StripButton onClick={onReload}>{t("moduleView.reload")}</StripButton>}
            {onBack === undefined ? null : <StripButton onClick={onBack}>{t("moduleView.showEditor")}</StripButton>}
            {more}
          </>
        )
      }
    />
  );
}

/**
 * The properties of {@link ModuleBoundary}.
 */
interface ModuleBoundaryProps {
  /** The module id, for the console. */
  readonly moduleId: string;
  /** The module's name, as users see it. */
  readonly moduleName: string;
  /** Mounts the view again. */
  readonly onRetry: () => void;
  /** Shows the document's data instead. */
  readonly onShowData: () => void;
  /** The view. */
  readonly children?: ReactNode;
}

/**
 * Contains what a module's load or view throws, so the rest of the shell keeps working.
 */
class ModuleBoundary extends Component<ModuleBoundaryProps, { error: unknown }> {
  /** Nothing caught yet. */
  override state: { error: unknown } = { error: null };

  /**
   * Takes the caught error into the state.
   *
   * @param error - what was thrown
   * @returns the next state
   */
  static getDerivedStateFromError(error: unknown): { error: unknown } {
    return { error };
  }

  /**
   * Logs the error with the module's id, so it can be told apart from the shell's own.
   *
   * @param error - what was thrown
   * @param info - where in the tree
   */
  override componentDidCatch(error: unknown, info: ErrorInfo): void {
    console.error(`[module ${this.props.moduleId}]`, error, info.componentStack);
  }

  /**
   * Renders the view, or the fallback once something was caught.
   *
   * @returns the view or the fallback
   */
  override render(): ReactNode {
    if (this.state.error === null) {
      return this.props.children;
    }
    return <BoundaryFallback error={this.state.error} moduleName={this.props.moduleName} onRetry={this.props.onRetry} onShowData={this.props.onShowData} />;
  }
}

/**
 * The fallback of a module that could not load or a view that failed.
 *
 * @param props - the error, the module's name, and the ways on
 * @returns the fallback
 */
function BoundaryFallback({
  error,
  moduleName,
  onRetry,
  onShowData,
}: {
  error: unknown;
  moduleName: string;
  onRetry: () => void;
  onShowData: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const administrator = moduleRuntime().bridge.currentUser().administrator;
  const detail = error instanceof Error ? `${error.name}: ${error.message}${error.stack === undefined ? "" : `\n\n${error.stack}`}` : String(error);
  const loadError = error instanceof ModuleLoadError ? error : null;
  return (
    <PaneState
      icon={loadError === null ? Bug : PackageX}
      title={loadError === null ? t("moduleView.viewFailed", { name: moduleName }) : t("moduleView.loadFailed", { name: moduleName })}
      actions={
        <>
          {loadError?.reason === "unreachable" ? (
            <StripButton primary onClick={reloadForUpdate}>
              <RotateCw aria-hidden className="size-3.5" />
              {t("moduleView.reload")}
            </StripButton>
          ) : (
            <StripButton primary onClick={onRetry}>
              {t("moduleView.retry")}
            </StripButton>
          )}
          <StripButton onClick={onShowData}>{t("moduleView.showData")}</StripButton>
        </>
      }
      detail={administrator ? { label: t("moduleView.technical"), text: detail } : null}
    >
      <p>{loadError === null ? t("moduleView.viewFailedText") : t(`moduleView.${loadError.reason}`)}</p>
    </PaneState>
  );
}
