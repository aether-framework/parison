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
 * The player of live demos: a module's or Parison's real view, rendered at its natural size against demo data in a
 * sealed frame, scaled into a card, with the script played by real events and a drawn pointer over it.
 *
 * @packageDocumentation
 */

import { DEMO_LIMITS, DEMO_STEP_MILLIS, PortalContainerProvider, type DemoContribution, type DemoText, type ModuleUiDefinition } from "@parison/module-sdk";
import { checkDemo, createDemoHost, demoMillis, guardDemoScrolling, playDemo, type DemoPointer } from "@parison/module-sdk/host";
import { cn } from "@parison/ui";
import { Component, useEffect, useLayoutEffect, useMemo, useRef, useState, type ComponentType, type ReactElement, type ReactNode, type RefObject, type SyntheticEvent } from "react";
import { useTranslation } from "react-i18next";

import { LiveDemoScope } from "@/components/demo/liveDemoScope";
import { useMotion } from "@/components/illustration/motion";
import { useTheme } from "@/news/parts";

/** The natural size of a demo that names none: a card's 16:10. */
const DEFAULT_SIZE = Object.freeze({ width: 720, height: 450 });

/** How much longer than its own length a pass may take before it counts as stuck, in milliseconds. */
const PASS_GRACE = 5_000;

/** The pointer's outline, its tip at the origin, about 18 pixels tall. */
const POINTER_PATH = "M0 0 L0 15.5 L4.1 11.8 L6.9 18.2 L9.6 17 L6.8 10.7 L12.2 10.6 Z";

/** How large the drawn pointer is on the screen, relative to its outline's own size of about 18 pixels. */
const POINTER_SIZE = 0.9;

/** How the pointer moves: like a hand, slow at both ends. */
const HAND = "cubic-bezier(0.65, 0, 0.35, 1)";

/** What a screen reader reads out on its own when it changes: live regions, and the roles and elements that are one. */
const LIVE_REGIONS = "[aria-live], [role=status], [role=alert], [role=log], [role=timer], [role=marquee], output";

// A demo's real views scroll what they show into sight; they must never move the page around their card.
guardDemoScrolling();

/**
 * A demo the player can play: what it is, the owner's UI definition for a module's demo, and its key.
 */
export interface DemoSource {
  /** The demo's key, `<owner>:<name>`, which keys its state on the page. */
  readonly key: string;
  /** The demo as its owner contributes it. */
  readonly demo: DemoContribution;
  /** The contributing module's UI definition, whose strings and host the demo uses; `null` for Parison's own. */
  readonly module: ModuleUiDefinition | null;
}

/**
 * The properties of {@link LiveDemo}.
 */
export interface LiveDemoProps {
  /** The demo. */
  readonly source: DemoSource;
  /**
   * Whether its script plays now; on a page with several, only one should. Nothing plays while the page's motion is
   * paused, the person asked for less motion or the card is out of sight: the still frame shows then.
   */
  readonly playing: boolean;
  /** What is shown instead when the demo cannot run: the illustration or scene. */
  readonly fallback: ReactNode;
  /**
   * Called once when the demo fails, with the reason, so the page can keep its illustration for the rest of its life.
   *
   * @param reason - what went wrong
   */
  readonly onFailure?: (reason: unknown) => void;
}

/**
 * Plays a live demo in a card.
 *
 * @remarks
 * The view renders at the demo's natural size in a frame that is `inert` and hidden from assistive technology, with
 * pointer events off: nobody can focus it or operate it, and the card's words describe it. What the view would
 * announce about its own changes is silenced, so nobody hears the script's actions as their own. The frame is scaled to the
 * card's width and keeps the demo's aspect. A module's demo runs on its own demo host (no request reaches the server,
 * its documents and preferences are the demo's); Parison's own demos seal their screens with a resource sandbox.
 *
 * While `playing` and at least partly on the screen, the script runs with its timings and the drawn pointer, then the
 * view is mounted afresh and plays again; scrolled out of sight, the card shows its still frame and spends nothing. Otherwise the steps up to the still frame run at once, hidden, and the result shows as a still: the real
 * result, in the person's language and theme. A component that does not load within `DEMO_LIMITS.loadMillis`, a
 * script that breaks a rule or cannot find a target, a pass that takes far longer than its length, or an error
 * thrown while rendering shows `fallback` instead, for the rest of the card's life; nothing around the card breaks.
 *
 * @example
 * ```tsx
 * <LiveDemo source={source} playing={key === playing} fallback={<Illustration … />} />
 * ```
 *
 * @param props - the demo, whether it plays, and what shows instead
 * @returns the frame
 */
export function LiveDemo({ source, playing, fallback, onFailure }: LiveDemoProps): ReactElement {
  const { i18n } = useTranslation();
  const theme = useTheme();
  const { paused, reducedMotion } = useMotion();
  const problems = useMemo(() => checkDemo(source.demo), [source.demo]);
  const [failed, setFailed] = useState<unknown>(problems.length > 0 ? new Error(problems.join("; ")) : null);
  const [component, setComponent] = useState<ComponentType | null>(null);
  const [pass, setPass] = useState(0);
  const box = useRef<HTMLSpanElement>(null);
  const [width, setWidth] = useState(0);
  const onScreen = useOnScreen(box, failed === null);
  const size = source.demo.size ?? DEFAULT_SIZE;
  const mode = playing && onScreen && !paused && !reducedMotion ? "play" : "still";

  const fail = useRef(onFailure);
  useEffect(() => {
    fail.current = onFailure;
  });
  useEffect(() => {
    if (failed !== null) {
      console.warn(`[demo ${source.key}] shows its illustration instead:`, failed);
      fail.current?.(failed);
    }
  }, [failed, source.key]);

  useEffect(() => {
    if (problems.length > 0) {
      return undefined;
    }
    let live = true;
    const timer = setTimeout(() => {
      if (live) {
        setFailed(new Error(`the component did not load within ${DEMO_LIMITS.loadMillis} ms`));
      }
    }, DEMO_LIMITS.loadMillis);
    source.demo.load().then(
      (loaded) => {
        clearTimeout(timer);
        if (live) {
          setComponent(() => loaded);
        }
      },
      (error: unknown) => {
        clearTimeout(timer);
        if (live) {
          setFailed(error);
        }
      },
    );
    return () => {
      live = false;
      clearTimeout(timer);
    };
  }, [source.demo, problems]);

  useLayoutEffect(() => {
    const element = box.current;
    if (element === null) {
      return undefined;
    }
    setWidth(element.clientWidth);
    if (typeof ResizeObserver !== "function") {
      return undefined;
    }
    const observer = new ResizeObserver(() => setWidth(element.clientWidth));
    observer.observe(element);
    return () => observer.disconnect();
  }, [failed]);

  if (failed !== null) {
    return <>{fallback}</>;
  }
  const scale = width > 0 ? width / size.width : 0;
  return (
    <span
      ref={box}
      aria-hidden
      data-demo-player={source.key}
      data-playing={mode === "play" ? "true" : "false"}
      className="relative block w-full overflow-hidden rounded-[9px] border border-foreground/10 bg-background"
      style={{ aspectRatio: `${size.width} / ${size.height}` }}
    >
      {component === null || scale === 0 ? null : (
        <DemoBoundary key={`${mode}:${pass}:${i18n.language}:${theme}`} onError={setFailed}>
          <DemoPass
            source={source}
            component={component}
            mode={mode}
            language={i18n.language}
            theme={theme}
            size={size}
            scale={scale}
            onFailure={setFailed}
            onPassEnd={() => setPass((count) => count + 1)}
          />
        </DemoBoundary>
      )}
    </span>
  );
}

/**
 * Tells whether an element is on the screen, so a demo plays only where someone can see it.
 *
 * @remarks
 * Without `IntersectionObserver` (an old browser, a test without one) the element counts as on the screen, as it did
 * before anyone looked.
 *
 * @param element - the element to watch
 * @param watch - whether to watch it now; the element exists only while the demo has not failed
 * @returns whether any part of it is in the viewport
 */
function useOnScreen(element: RefObject<HTMLElement | null>, watch: boolean): boolean {
  const [onScreen, setOnScreen] = useState(true);
  useEffect(() => {
    const target = element.current;
    if (!watch || target === null || typeof IntersectionObserver !== "function") {
      return undefined;
    }
    const observer = new IntersectionObserver((entries) => {
      const entry = entries[entries.length - 1];
      if (entry !== undefined) {
        setOnScreen(entry.isIntersecting);
      }
    });
    observer.observe(target);
    return () => observer.disconnect();
  }, [element, watch]);
  return onScreen;
}

/**
 * One pass of a demo: a fresh view on fresh demo data, the script run once against it.
 *
 * @param props - the demo, its component, the mode, the language and theme, the frame's size and scale, and what
 *   ending or failing does
 * @returns the scaled frame
 */
function DemoPass({
  source,
  component: View,
  mode,
  language,
  theme,
  size,
  scale,
  onFailure,
  onPassEnd,
}: {
  readonly source: DemoSource;
  readonly component: ComponentType;
  readonly mode: "play" | "still";
  readonly language: string;
  readonly theme: "light" | "dark";
  readonly size: { readonly width: number; readonly height: number };
  readonly scale: number;
  readonly onFailure: (reason: unknown) => void;
  readonly onPassEnd: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const frame = useRef<HTMLDivElement>(null);
  const [overlays, setOverlays] = useState<HTMLDivElement | null>(null);
  const [shown, setShown] = useState(mode === "play");
  const [pointer, setPointer] = useState<DemoPointer>({ visible: false, x: 0, y: 0, pressed: false, millis: 0 });
  // Where a zoomed card looks: the middle of the frame until the script points somewhere.
  // The first target is looked at from the start of the pass, so a zoomed card never opens on an empty part of the
  // view; from then on the camera follows the pointer.
  const [camera, setCamera] = useState({ x: size.width / 2, y: size.height / 2, follows: false, seen: false });
  const zoom = source.demo.zoom ?? 1;
  const ring = useRef<SVGCircleElement>(null);
  // A module's demo gets a demo host of its own for this pass; Parison's own demos read the shell's catalog.
  const host = useMemo(
    () =>
      source.module === null
        ? null
        : createDemoHost({ module: source.module, id: source.key.slice(source.key.indexOf(":") + 1), demo: source.demo, language, theme: { scheme: theme, reducedMotion: false, reducedTransparency: false } }),
    [source, language, theme],
  );
  const read = useMemo(
    () => host?.read ?? ((text: DemoText): string => (typeof text === "function" ? text(language) : t(text))),
    [host, language, t],
  );

  // Before the first paint, so not even what the view says while it mounts is read out.
  useLayoutEffect(() => (frame.current === null ? undefined : silenceLiveRegions(frame.current)), []);

  // The clock runs while the pass plays, and while a still is being reached; a still that shows stands still, so a
  // page of still cards spends nothing on them.
  const ticking = mode === "play" || !shown;
  useEffect(() => {
    if (host === null || !ticking) {
      return undefined;
    }
    // The demo host's clock follows real time while the pass shows, so its timers run as the shell's would.
    const timer = setInterval(() => void host.advance(100), 100);
    void host.advance(0);
    return () => clearInterval(timer);
  }, [host, ticking]);

  useEffect(() => {
    const root = frame.current;
    if (root === null) {
      return undefined;
    }
    const controller = new AbortController();
    const millis = demoMillis(source.demo.steps);
    const stuck = setTimeout(() => {
      controller.abort();
      onFailure(new Error(`a pass took longer than ${millis + PASS_GRACE} ms`));
    }, millis + PASS_GRACE);
    playDemo({ root, steps: source.demo.steps, read, mode, onPointer: setPointer, onTarget: (at) => setCamera((current) => ({ x: at.x, y: at.y, follows: current.seen, seen: true })), signal: controller.signal }).then(
      (outcome) => {
        clearTimeout(stuck);
        if (outcome.status !== "done" || controller.signal.aborted) {
          return;
        }
        if (mode === "play") {
          onPassEnd();
        } else {
          setShown(true);
        }
      },
      (error: unknown) => {
        clearTimeout(stuck);
        if (!controller.signal.aborted) {
          onFailure(error);
        }
      },
    );
    return () => {
      clearTimeout(stuck);
      controller.abort();
    };
    // One pass runs once; a change of mode, language or theme mounts a new pass.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    const circle = ring.current;
    if (!pointer.pressed || circle === null || typeof circle.animate !== "function") {
      return;
    }
    circle.animate(
      [
        { opacity: 0.7, transform: "scale(0.2)" },
        { opacity: 0, transform: "scale(1)" },
      ],
      { duration: 450, easing: "cubic-bezier(0.22, 1, 0.36, 1)" },
    ).finished.catch(() => undefined);
  }, [pointer]);

  // The view knows it plays in a demo, so a real screen leaves the page's address and session to the real one.
  const view = (
    <LiveDemoScope.Provider value>
      <View />
    </LiveDemoScope.Provider>
  );
  // The pointer and its ring keep the size a pointer has on the screen, however small the frame is drawn.
  const hand = Math.min(3, POINTER_SIZE / (scale * zoom));
  // The script's events reach the view's own handlers, and stop at the frame: no handler of the page around it, such
  // as a card's, ever sees them.
  const stop = (event: SyntheticEvent): void => event.stopPropagation();
  return (
    <div
      ref={frame}
      inert
      onClick={stop}
      onDoubleClick={stop}
      onMouseDown={stop}
      onMouseUp={stop}
      onPointerDown={stop}
      onPointerUp={stop}
      onKeyDown={stop}
      onKeyUp={stop}
      onInput={stop}
      onChange={stop}
      onSubmit={stop}
      onFocus={stop}
      onBlur={stop}
      data-demo-frame=""
      className={cn("pointer-events-none absolute top-0 left-0 origin-top-left select-none transition-opacity duration-200 motion-reduce:transition-none", shown ? "opacity-100" : "opacity-0")}
      style={{
        width: size.width,
        height: size.height,
        transform: cameraTransform(size, scale, zoom, camera),
        transition: mode === "play" && zoom > 1 && camera.follows ? `transform ${DEMO_STEP_MILLIS.pointTo}ms ${HAND}, opacity 200ms` : undefined,
      }}
    >
      <div className="h-full w-full overflow-hidden">
        <PortalContainerProvider container={overlays}>{host === null ? view : host.stage(view)}</PortalContainerProvider>
      </div>
      <div ref={setOverlays} className="absolute inset-0" />
      <svg aria-hidden focusable="false" width={size.width} height={size.height} className="absolute inset-0 overflow-visible">
        <g
          style={{
            transform: `translate(${pointer.x}px, ${pointer.y}px)`,
            transition: pointer.millis > 0 ? `transform ${pointer.millis}ms ${HAND}, opacity 200ms` : "opacity 200ms",
            opacity: pointer.visible ? 1 : 0,
          }}
        >
          <circle ref={ring} r={11 * hand} fill="none" stroke="var(--ring)" strokeWidth={1.6 * hand} opacity={0} style={{ transformBox: "fill-box", transformOrigin: "center" }} />
          <path d={POINTER_PATH} transform={`scale(${(pointer.pressed ? 0.88 : 1) * hand})`} fill="var(--foreground)" stroke="var(--background)" strokeWidth={1.4} strokeLinejoin="round" />
        </g>
      </svg>
    </div>
  );
}

/**
 * Turns off every live region in a demo's frame, those the view brings and those it adds or changes later. Being
 * inert and hidden is not enough: some screen readers announce a hidden live region all the same, and the person would
 * hear the script's actions as if they had done them.
 *
 * @param frame - the demo's frame, with its overlays
 * @returns what stops watching the frame
 */
function silenceLiveRegions(frame: HTMLElement): () => void {
  const silence = (): void => {
    for (const region of frame.querySelectorAll(LIVE_REGIONS)) {
      if (region.getAttribute("aria-live") !== "off") {
        region.setAttribute("aria-live", "off");
      }
    }
  };
  silence();
  const watch = new MutationObserver(silence);
  watch.observe(frame, { childList: true, subtree: true, attributes: true, attributeFilter: ["aria-live", "role"] });
  return () => watch.disconnect();
}

/**
 * Places the frame in its card: scaled to the card's width and, for a zoomed demo, moved so the point the script
 * looks at is in the middle, without showing anything beyond the frame's edges.
 *
 * @param size - the frame's natural size
 * @param scale - the scale that fits the whole frame into the card
 * @param zoom - how far the card looks in
 * @param at - the point to look at, in the frame's coordinates
 * @returns the CSS transform
 */
function cameraTransform(size: { readonly width: number; readonly height: number }, scale: number, zoom: number, at: { readonly x: number; readonly y: number }): string {
  if (zoom <= 1) {
    return `scale(${scale})`;
  }
  const seen = { width: size.width / zoom, height: size.height / zoom };
  const x = Math.min(Math.max(at.x, seen.width / 2), size.width - seen.width / 2);
  const y = Math.min(Math.max(at.y, seen.height / 2), size.height - seen.height / 2);
  const factor = scale * zoom;
  return `translate(${-(x - seen.width / 2) * factor}px, ${-(y - seen.height / 2) * factor}px) scale(${factor})`;
}

/**
 * Contains a demo like a module view: an error while it renders shows the illustration instead, never breaks the page.
 */
class DemoBoundary extends Component<{ readonly onError: (error: unknown) => void; readonly children?: ReactNode }, { readonly failed: boolean }> {
  /**
   * Creates the boundary.
   *
   * @param props - what an error does, and the demo
   */
  constructor(props: { readonly onError: (error: unknown) => void; readonly children?: ReactNode }) {
    super(props);
    this.state = { failed: false };
  }

  /**
   * Remembers that the demo failed.
   *
   * @returns the new state
   */
  static getDerivedStateFromError(): { readonly failed: boolean } {
    return { failed: true };
  }

  /**
   * Hands the error on, so the player shows the illustration.
   *
   * @param error - the error
   */
  override componentDidCatch(error: unknown): void {
    this.props.onError(error);
  }

  /**
   * Renders the demo, or nothing once it failed.
   *
   * @returns the demo
   */
  override render(): ReactNode {
    return this.state.failed ? null : this.props.children;
  }
}
