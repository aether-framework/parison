# What the build enforces

A module's bundle runs inside the shell's page, next to the shell and every other module. A few rules keep that
safe for everyone. The preset checks them while it builds, so a mistake fails your build with a message that names
it, rather than breaking the shell for a user.

## Shared packages

The shell's page has one import map. It resolves exactly these packages to the shell's own copies:

```
react  react/jsx-runtime  react/jsx-dev-runtime  react/compiler-runtime  react-dom
@parison/module-sdk  @parison/ui
```

Your bundle imports them and never contains them. That is not only smaller: React works only with one copy in the
page, and the SDK's hooks reach the host only through the shell's copy of the SDK.

- **A bundle that contains React or React DOM fails the build**, also when a dependency ships React inlined in its
  own bundle. The server and the shell refuse such a bundle again, at install and at load.
- **Every other package is bundled.** A bare import that is not in the list above fails the build, because the
  import map could not resolve it at run time. Libraries such as `lucide-react`, date or parsing libraries are
  simply part of your bundle.
- **Not shared on purpose:** `radix-ui` (use the kit's components or its `primitives`), `i18next` and
  `react-i18next` (use `defineMessages`), the shell's router and data layer (use the SDK's hooks), and
  `react-dom/client` (a module never creates a React root).

The list only grows. A package is added when modules need the same instance as the shell; removing one is a major
Parison release.

## Forbidden imports

These entry points are never part of a bundle; importing one from code that ends up in the bundle fails the build:

| Import | Why |
|---|---|
| `@parison/module-sdk/host` | the shell's side of the SDK |
| `@parison/ui/shell` | the shell's side of the kit |
| `@parison/module-sdk/testing` | for tests only; bundled, it would bring a second copy of the SDK's contexts that the host never fills |
| `@parison/module-sdk/vite` | for the build configuration only |
| `@parison-api/<module id>` | another module's types-only package; nothing of another module is shared at run time except through the SDK. `import type` is fine, a value import fails (see [Extension APIs](extension-apis.md)) |

Tests and `vite.config.ts` import `/testing` and `/vite` as usual; only the bundle's own module graph is checked.

## Scoped CSS

The shell and each module compile Tailwind's utilities separately, so the same class can exist in several
stylesheets. To keep a module's rules from touching the shell, the preset rewrites every selector of the module's
stylesheet to match only inside the module's scope:

```css
/* written */
.hidden { display: none; }
/* shipped */
.hidden:where(.pm-acme--notes, .pm-acme--notes *) { display: none; }
```

`pm-acme--notes` is the module's scope class: `pm-` and the module id with every `.` written `--`. The shell puts
it on the element the view mounts in and on the container the view's menus, dialogs and popovers open in, so the
module's styles apply exactly there. `:where()` adds no specificity, so inside the module the cascade is the one
you wrote.

What a module stylesheet may contain:

- Tailwind's utilities and variants, compiled against the shell's theme. Tailwind's base styles and theme variables
  are never emitted; the shell owns them.
- Rules whose selectors are tied to the module's own markup, such as classes; also inside `@media`, `@supports`,
  `@container` and `@layer`.
- Global names that start with the module's prefix, `pm-acme--notes-`: `@keyframes`, `@font-face` families,
  `@property`, `@counter-style` and the like. Tailwind's own `--tw-*` properties and its four standard animations
  are allowed as they are.

Class names of your own carry the same prefix, such as `.pm-acme--notes-ruler`. The guard does not demand it,
because the scoping already keeps them inside the module, but the prefix keeps them from meeting a class the shell
or the kit uses on the same elements.

What fails the build: rules for elements alone (`p`, `button`), `*`, `:root`, `html`, `body`, `#root`, attributes or
pseudo-elements alone, selectors that reach outside the module through `:has()`, `:not()` or a sibling combinator,
`@import` left in the output, `@page`, `@namespace`, and global names without the prefix. A
module's styles are for the module's own elements; to change how the page looks, a module would need the shell's
cooperation, which it does not have.

The kit's own classes, such as the glass panes, and its `figures` utility come from the kit, so a module never
redefines them.

## The rest of the checks

- The bundle's files are listed in the descriptor; the manifest writer refuses a build directory with files that
  are not in the list.
- The entry's default export must be the `defineModule` result. The preset adds a small probe to the entry, which
  the shell uses to check at load time that the bundle runs on the shell's React.
- ESLint with the TSDoc rules, the type check and the tests run before the build in `npm run verify`, as for the
  shell.

## Rules the build cannot check

Some rules are about meaning, so no tool can enforce them. Reviews of the shell and of the reference module hold
every view to them. Follow them in your module too, so that people never have to relearn Parison inside it.

### One primary action per view

The kit's `Button` has one variant per level of the action hierarchy:

| Variant | Look | Use |
|---|---|---|
| `primary` | filled cobalt, semibold | **exactly one per view**: the action the view exists for, such as "Confirm and next" |
| `secondary` | tonal fill with a hairline | any number of further actions, grouped |
| `tertiary` | no fill, quieter text | navigation-like and rare actions |
| `destructive-inline` | no fill, problem-red text | destroying something in place, such as "Remove" in a row; it always opens a confirm dialog that names what is lost |
| `destructive` | filled red | only the confirming button of that dialog (`useConfirm` with `destructive: true` draws it for you) |

The older names `default`, `outline` and `ghost` still work and mean `primary`, `secondary` and `tertiary`.

Count the filled cobalt elements on a screenshot of your view: more than one is a bug. A disabled primary takes the
secondary look, so a button that does nothing is never the loudest thing on the screen. Prefer leaving a button
enabled and saying on press what is missing; where it must be disabled, pass `disabledReason`, and the reason shows
in a tooltip and is read out with the button.

### Direction icons tell the truth

A chevron on a trigger is a promise about where its content will appear. Radix moves a menu or popover to the other
side when it does not fit, so a fixed down chevron on a menu that opens upward lies.

1. A chevron points to the side where the content really appears. Put the kit's `SideChevron` in the trigger of a
   `DropdownMenu` or `Popover`, and give it the same `side` you give the content. It follows the content's real
   side while it is open, and keeps the side it opened on last while it is closed. The arrows of `SubTrigger`
   entries already do this.
2. A select-like control that can sit anywhere shows the neutral `ChevronsUpDown`, which promises a choice, not a
   direction. The kit's `Select` and `Combobox` do.
3. Never rotate a menu's chevron when it opens: a turned down chevron points up, also when the menu flipped up.
   Rotation is only for disclosures whose content always appears in one place, such as a tree branch or a
   `<details>` that expands below (right, then down).
4. Breadcrumb separators, "collapse all" and the `⋯` trigger are not direction signifiers and need none of this.

```tsx
<DropdownMenu.Root>
  <DropdownMenu.Trigger asChild>
    <Button variant="tertiary">
      {t("translateInto", { language })}
      <SideChevron side="bottom" />
    </Button>
  </DropdownMenu.Trigger>
  <DropdownMenu.Content side="bottom" align="start">…</DropdownMenu.Content>
</DropdownMenu.Root>
```

### States are an icon, a word and a color

Show the state of a piece of work with the kit's state components, never with a color of your own. See
[States and progress](states.md).
