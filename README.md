# Claude Usage Widget

Android home-screen widgets and a Quick Settings tile that show your Claude plan usage (5-hour session and weekly limits) at a glance.

Maintained fork of [StefanosKontopoulos/claude-widget](https://github.com/StefanosKontopoulos/claude-widget). Thanks to Stefanos for the original app.

## Unofficial

Not made by or affiliated with Anthropic. The app signs in with your own claude.ai session and reads one undocumented endpoint (your usage). Anthropic can change or block that endpoint at any time, and the app would stop working until it's updated.

<table align="center" border="0" cellspacing="0" cellpadding="12">
  <tr>
    <td align="center" valign="top">
      <img src="docs/screenshots/widgets.png" width="260" alt="1×1, 2×2 and 4×2 widgets"/>
      <br/><sub><b>Widgets: 1×1 ring, 2×2, 4×2 weekly planner</b></sub>
    </td>
    <td align="center" valign="top">
      <img src="docs/screenshots/app.png" width="220" alt="App screen"/>
      <br/><sub><b>App</b></sub>
    </td>
    <td align="center" valign="top">
      <img src="docs/screenshots/tile.png" width="240" alt="Quick Settings tile"/>
      <br/><sub><b>Quick Settings tile</b></sub>
    </td>
  </tr>
</table>

## What's different from upstream

- **Certificate pins:** ISRG root certificates instead of rotating intermediates ([upstream PR #1](https://github.com/StefanosKontopoulos/claude-widget/pull/1)).
- **1×1 ring widget.**
- **Elapsed-time markers:** a tick on the rings and bars shows how much of the window has passed.
- **Ring color** changes at 75% and 90%.
- **Weekly pace:** a "run out within 24h" warning and a forecast of when you'll hit the limit.
- **Usage by product** (Claude Code, Cowork, …).
- **Plans:** supports Pro, Max (including per-model weekly limits such as Fable, read from the `limits` list) and Ultra (no session entry in the `limits` list: the rings show the week). Max and Ultra are untested against live accounts. A response that doesn't say shows the session as "—".
- **Extra-usage spend.**
- **Paid-usage mode:** when a limit is reached and usage credits are paying, the ring turns dashed and shows the spend, and the app shows when plan usage resets and how long that is, plus the credits left when claude.ai reports a balance.
- **Covered for you:** promotional credits (Projects credit, Claude Duet credit) in the app, with the amount used and when they expire or reset.
- **Refresh errors say why:** no connection, claude.ai rate-limiting or an error code, a failed certificate check, or unexpected data, with the time of the data still shown.
- **4×2 weekly planner.**
- **Quick Settings tile.**
- **Tap to open and refresh.**
- **Material You** dynamic color.
- **Unit-tested, CI-built, signed releases.**

## Install

Version 2.12 changed the app ID: uninstall the old app first and sign in again.

1. Uninstall any upstream build first. It's signed with a different key, so this one can't install over it.
2. Download the latest `app-release.apk` from [Releases](https://github.com/hominid/claude-usage-widget/releases) and install it (allow your browser or file manager to install unknown apps when Android asks).
3. Open the app and sign in with email or Apple. Google sign-in isn't available in the app (Google blocks sign-in from embedded browsers). With email, claude.ai sends you a link; it opens a code in your browser. Copy that code back into the app.
   > **Important:** When the cookie consent prompt appears, tap **Allow** (or **Accept**). The app uses your browser session cookie to read your usage data — this prompt is part of how that works. If you dismiss it, **! the login will not complete !**
4. Add widgets from your home screen's widget picker ("Claude usage ring", "Claude usage", "Claude weekly planner"), and the tile from Quick Settings edit mode ("Claude usage").

Later releases install over the previous one in place; you stay signed in.

Or install with [Obtainium](https://github.com/ImranR98/Obtainium) for automatic updates: **[Add to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.hominid.claudeusagewidget%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fhominid%2Fclaude-usage-widget%22%2C%22author%22%3A%22hominid%22%2C%22name%22%3A%22Claude%20Usage%20Widget%22%7D)**, or in Obtainium tap **Add App** and paste `https://github.com/hominid/claude-usage-widget`.

### Verify the download

Every release is signed with the same key. To check an APK before installing it, run `apksigner` (in the Android SDK build-tools) on it:

```bash
apksigner verify --print-certs app-release.apk
```

The line `Signer #1 certificate SHA-256 digest` must read:

```
d3bb64f7b57352e26d13c2495751b6637d0d808c7222594ff23690d960c2e0b7
```

## Security notes

- You sign in on the claude.ai website inside the app.
- The session cookie is kept only in the app's encrypted store. The sign-in page's own copy is cleared as soon as you're signed in.
- The app talks only to claude.ai.
- Connections are pinned to the ISRG root certificates.
- Sign out removes the cookie from your phone. It doesn't end the session on claude.ai's side.
- The app is excluded from Android backups and phone transfers, so nothing it stores leaves your phone that way. After moving to a new phone, sign in again.
- No analytics, no tracking, no third-party servers.

Maintained while I use it; issues welcome.

Code written by Claude (Claude Code); I direct, test on my own phone, and review. Design decisions in [docs/DECISIONS.md](docs/DECISIONS.md).

---

## Build from source

```bash
git clone https://github.com/hominid/claude-usage-widget.git
cd claude-usage-widget/android
./gradlew assembleDebug        # macOS / Linux
gradlew assembleDebug          # Windows
```

Install the APK from `app/build/outputs/apk/debug/app-debug.apk`

---

## Troubleshooting

**Widget not updating after login or logout?**  
Give it a few seconds — the widget re-renders automatically. If it still looks stuck, remove the widget from your home screen and add it again.

**Found a bug?**  
Please [open an issue on GitHub](../../issues) with a description of what happened and your Android version. This helps a lot.

---

## Requirements

- Android 8.0 (API 26) or higher
- A Claude.ai account

Android only. The ios/ folder is inherited from upstream and isn't built or maintained here.

---

## License

MIT License — see [LICENSE](LICENSE)
