# Security policy

## Reporting a vulnerability

Please report vulnerabilities privately through GitHub's private vulnerability reporting: open the repository's **Security** tab and choose **Report a vulnerability**. Don't open a public issue for a security problem.

Include what you found, how to reproduce it, and which version (Settings > Apps, or the release tag) you tested.

## Scope

In scope, explicitly:

- **Credential handling:** how the app captures, stores, uses and clears your claude.ai session cookie and organization ID.
- **Certificate pinning:** the pins on connections to claude.ai, and anything that lets traffic be read or changed despite them.

Also in scope: the app's other code, and the release build and signing pipeline in `.github/workflows/`.

Out of scope: claude.ai itself and Anthropic's services (report those to Anthropic), and the `ios/` folder, which is inherited from upstream and isn't built or maintained here.

## Supported versions

Only the latest release gets fixes.
