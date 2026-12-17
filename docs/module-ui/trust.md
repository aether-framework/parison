# The trust model

**Installing a module gives its code the same access as Parison itself. Install modules only from sources you
trust.**

A module UI runs in the shell's page, in the same JavaScript realm as the shell, with the signed-in user's session.
It could call any API the user may call, read what the page shows and change it. A module's Java code runs in the
server's JVM with the same reach on the server side. Parison does not pretend otherwise: in-page sandboxes for
JavaScript have been tried by other products and given up again, because they cost much and still leak. This is the
model of comparable extensible tools, such as Backstage, JupyterLab and Directus.

## What Parison does around that trust

- **Only the server's operator installs modules**, by copying a jar into the modules directory and restarting the
  server. There is no upload through the browser.
- **`parison.modules.disabled`** keeps an installed module from loading, without removing its jar.
- **Consistency checks.** The server reads a module's UI files at start and compares them with the hashes in the
  module's manifest; a partly replaced or stale bundle is refused. These hashes protect against mistakes, not
  against someone who rewrites the jar together with its manifest; signed modules are planned before Parison has
  any public module catalog.
- **Provenance.** The server's information about each module (`GET /api/v1/modules`) carries the jar's SHA-256
  and when it was installed.
- **No internals.** The SDK hands a module named capabilities: its document, the user's permissions, strings,
  toasts, questions, view state. The shell's stores, data layer, API client and router are never handed out, so a
  module that follows the SDK does not depend on them and keeps working when they change.
- **Scoped styles.** A module's CSS is limited to the module's own elements by the build; see
  [what the build enforces](rules.md).
- **Errors stay contained.** A view that throws is caught by an error boundary around it; the rest of the shell
  keeps working, and the user can retry or look at the document's data.
- **Development mode is loud.** A server that serves a module's UI from a local folder needs two switches and shows
  every user a banner.

## What this means for module authors

- Use the SDK for everything it offers. Code that reaches past it, into the shell's DOM, global state or `/api`, is
  not part of any contract and breaks without notice.
- Send what a person does through the SDK, never with a `fetch` of your own. Actions, saves and uploads of the SDK name
  the person they are sent for: they are refused once that person left, even when somebody else signed in to the same
  browser meanwhile. Your own `fetch` names nobody and is not protected: sent from a timer or a retry, it stores one
  person's work under the name of the next. Use `useAction(MY_ACTION).run(input)` with an action of your module's server
  part, `useModuleDocument` for documents and `useAssetActions` for files. `usePerson()` tells when the person left or
  came back, and keeps texts that still have to be sent.
- Never put secrets into a bundle: anyone who can open the page can read it.
- Treat document content as data. A text in a document is shown as text, never as HTML.
