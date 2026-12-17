# 🔒 Security Policy

Parison is published by Splatgames.de Software. This policy covers Parison itself: the original software as
Splatgames.de Software publishes it in this repository and its releases.

Parison is a server that a team runs for itself. It holds accounts, the content of game projects and the secrets of
its connections, and it lets AI agents read and change projects on behalf of the people who connected them. A
vulnerability in it is a risk to that data, and we treat every report that way.

---

## 📅 Supported Versions

| Version | Support status   | End of support |
|---------|------------------|----------------|
| 0.1.x   | ✅ Active support | -              |

Security fixes are released for the latest minor line. If you are on an older one, **upgrade before reporting**: the
fix will be published for the current line only. A newer server migrates the data of an older one forward.

---

## 🚨 Reporting a Vulnerability

Report privately. Please do **not** open a public issue for a vulnerability.

- **GitHub Security Advisories**: https://github.com/aether-framework/parison/security/advisories/new
- **Email**: `security@splatgames.de`

A useful report names:

- the Parison version (shown under **Legal information** in Parison, and at `GET /api/v1/system`);
- what you found and what an attacker could do with it;
- how to reproduce it, as short as you can make it;
- whether the vulnerability is already known to others.

Reports in English, German or Japanese are welcome.

Every running Parison server also names this contact in machine-readable form at `/.well-known/security.txt`
(RFC 9116).

### ⏱️ Response times

| Severity                 | Acknowledgment | Fix timeline |
|--------------------------|----------------|--------------|
| Critical (CVSS 9.0-10.0) | 24 hours       | 72 hours     |
| High (CVSS 7.0-8.9)      | 48 hours       | 14 days      |
| Medium (CVSS 4.0-6.9)    | 48 hours       | 30 days      |
| Low (CVSS 0.1-3.9)       | 72 hours       | Next release |

### 🤝 Disclosure process

1. You report privately.
2. We acknowledge within the window above.
3. We confirm the issue and agree a fix timeline with you.
4. The fix is released, and an advisory is published.
5. Public disclosure follows the release, crediting you if you want to be credited.

We follow coordinated disclosure and will not publish before a fix is available, unless the issue is already public.

---

## 🎯 What this policy covers

- Vulnerabilities in Parison's server, its browser application and the modules published with it.
- Vulnerabilities in a third-party library as Parison uses it. A vulnerability in the library itself also belongs
  with its maintainers.

It does not cover a particular server: questions about its accounts, its data or how it is run go to the people who
run it.

These are documented behavior rather than vulnerabilities:

- An administrator of a server reading or changing what is stored on it.
- An AI agent doing what the person who connected it allowed it to do in the browser.
- A module jar that an administrator placed in the `modules` directory running code in the server. A module runs with
  the server's rights; install only modules you trust.

A way around a permission the server checks (a project role, folder access, what an agent may do), a way to read
another person's data, or a way to make a module do what its manifest does not declare **is** in scope.

---

## 📦 Supply chain

### Release artifacts

Every release is built from its tag by the release workflow of this repository, never on a person's machine.

- **GitHub Releases** carry the server jar, the module jars, `SHA256SUMS` and a CycloneDX bill of materials (SBOM).
  Each file has a build provenance attestation, which ties it to the workflow run and the commit it was built from:

  ```bash
  sha256sum --check --ignore-missing SHA256SUMS
  gh attestation verify parison-server-0.1.0-exec.jar --repo aether-framework/parison
  ```

- **Maven Central** carries what a module author compiles against: `parison-parent`, `parison-bom`,
  `parison-module-api` and the `parison-module-<name>-api` artifacts. Every file there is **GPG signed**:

  ```bash
  gpg --verify parison-module-api-0.1.0.jar.asc parison-module-api-0.1.0.jar
  ```

An unsigned or unverifiable artifact claiming to be an official release **must not be trusted**.

### 🔑 Signing keys

The public key is in [`KEYS`](KEYS) at the root of this repository. It is the release key of the Aether family.

| | |
|---|---|
| Owner | `Splatgames.de Software CI Release Signing <release@splatgames.de>` |
| Fingerprint | `C6BE 25BF 2A46 39A6 7A49  1EBD 37B5 9B93 DC75 6EE8` |
| Key ID | `37B59B93DC756EE8` |
| Type | RSA 4096, created 2026-01-11, no expiry |

```bash
gpg --import KEYS
gpg --fingerprint 37B59B93DC756EE8
```

**Check the fingerprint against a source that is not this repository.** A `KEYS` file and the signatures it validates
can be replaced by the same person in the same push, so importing it and verifying against it proves only that the two
agree. The same key is published on `keyserver.ubuntu.com`, one of the keyservers Maven Central validates a release
against:

```bash
gpg --keyserver keyserver.ubuntu.com --recv-keys 37B59B93DC756EE8
```

- Releases are signed by a key that belongs to the release pipeline rather than to a person. The address on it is a
  role, not a mailbox a human reads; vulnerability reports go to `security@splatgames.de`.
- Private key material is never committed to this repository. It is held as a secret and reaches the build only as an
  environment variable. `KEYS` carries the public half alone.

### 🔍 Automated checks

- **Dependency Review**: flags a dependency change in a pull request, a dependency with a known vulnerability and a
  license that does not fit the project.
- **Dependabot**: Maven, npm and GitHub Actions updates, each at least two weeks old before it is proposed.
- **License policy**: the build checks the license of every third-party component the server ships, and every running
  server lists them under **Legal information**.

---

## 🍴 Modified versions

This policy and the contact above apply to the original software only. Whoever distributes a modified version (a
fork) is responsible for its security, its notices and its contact, and must keep the obligations of the Apache
License, Version 2.0.

---

## 🔬 Security Audits

Audits are welcome.

- Write to `security@splatgames.de` before you start.
- Follow responsible disclosure.
- Researchers are credited with their permission.

---

Thank you for helping keep **Parison** and the people who rely on it safe. 💜
