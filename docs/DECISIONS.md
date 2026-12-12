# Design decisions

Short notes on what was decided in this fork and why. Newest last.

## 2026-12-02: Review upstream before trusting it with a session cookie

**Decided:** read the upstream source before signing in: what it does with the claude.ai session cookie, where it stores it, and which hosts it contacts.
**Why:** the app holds a live claude.ai session. That's account access, so it had to be checked first.

## 2026-12-02: Build from source in CI

**Decided:** build the APK from this fork's source on GitHub Actions and install only that, not the upstream release APK.
**Why:** there was no way to verify the published APK was built from the published source. A CI build from source is traceable to a commit.

## 2026-12-02: Keep a stable signing key out of the repo

**Decided:** one long-lived release key, generated locally and kept outside the repository. CI receives it only through encrypted repository secrets and never prints it.
**Why:** Android installs an update in place only when it has the same signing key, which keeps you signed in across releases. A key in git would let anyone sign "updates".

## 2026-12-02: Pin ISRG roots, not Let's Encrypt intermediates

**Decided:** pin the ISRG Root X1, X2 and YE keys instead of the E5–E8 intermediates ([upstream PR #1](https://github.com/StefanosKontopoulos/claude-widget/pull/1)).
**Why:** claude.ai moved to the YE2 intermediate, so the intermediate pins failed every request. Intermediates rotate often; roots rarely do.
**Tradeoff (raised by CodeRabbit on the PR):** root pins accept any publicly trusted claude.ai certificate that chains to an ISRG key, not just the four intermediates, so the trust policy is broader. Accepted because normal chain and hostname checks still apply and pinning stays limited to ISRG. The pins could be narrowed to the current intermediates with the roots as backups.

## 2026-12-02: Read only the usage endpoint

**Decided:** the app only reads `/api/organizations/{org}/usage`. It never sends prompts, starts or schedules sessions, or automates anything else on the account.
**Why:** Anthropic's consumer terms prohibit automated access except where explicitly permitted. Reading usage with your own session is already a gray area that every usage tracker shares, so the app stops there: no prompting, no scheduling.

## 2026-12-02: Learn data fields from the real response

**Decided:** parse fields as they appear in an actual usage response: per-model weekly quotas, `seven_day_breakdown`, `spend`, `utilization_precise`. Ignore unknown and codename keys (two known promotional-credit codenames are read since 2026-12-09, see "Covered for you" below). A verbatim response with no IDs or credentials is kept as a test fixture.
**Why:** the endpoint is undocumented. Tests against a real sample catch shape changes, and guessing at fields would show wrong numbers.

## 2026-12-02: Roll back the 1×1 sizing after device testing

**Decided:** keep the original 1×1 ring and text proportions, after two attempts at a larger ring and text.
**Why:** on a Pixel, the launcher reports a smaller size for the cell than it draws. The larger text then overran the ring, and the original proportions looked right on the device.

## 2026-12-02: Show pace as a day and a rounded hour

**Decided:** "At this pace you'll run out Friday ~8 PM" ("today" or "tomorrow" when those apply), rounded to the nearest hour. The 4×2 shows "~Fri" from the same rounded time.
**Why:** "Friday evening" was vague and needed a special rule for after-midnight times. A rounded clock time is clear without one, and rounding avoids false precision from a projection.

## 2026-12-02: The Quick Settings tile updates only while the panel is open

**Decided:** the tile shows cached data when the panel opens, starts one refresh, and redraws when it finishes.
**Why:** Android lets a tile update only while the system is listening, which is while Quick Settings is visible. There's no supported way to push updates to it in the background.

## 2026-12-08: Detect paid usage from utilization and spend, not locked_reason

**Decided:** paid mode is five_hour or seven_day at 100%, `spend.enabled` true, and `extra_usage.spend_limit_reached` false. Capped is a window at 100% with `spend_limit_reached` true. In paid mode the ring stays full, dashed, in the primary color, and the time line shows the spend; capped shows a red ring and "Cap hit".
**Why:** in a real response captured while credits were paying (2026-12-07), `locked_reason` was null on both windows, so it can't tell "paying" from "blocked". A solid red ring stuck at 100% read as blocked while work was in fact continuing on credits.
**Assumption:** capped also needs a window at 100%. With plan usage left, a used-up credit cap changes nothing you can do, so the rings keep their normal display.

## 2026-12-09: Read quotas from the limits list

**Decided:** the response's `limits` list is the main source of quotas. `session` is the 5-hour limit, `weekly_all` the all-models week, and `weekly_scoped` a per-model or per-surface weekly limit, shown as "<name> only" from `scope.model` or `scope.surface`. Any other kind becomes a row named from `scope.display_name` or the kind, with its elapsed marker from `group` (session 5 h, weekly 7 d, daily 24 h, anything else none). The top-level `five_hour` / `seven_day` / `seven_day_*` fields are the fallback when `limits` is missing or empty, and win for the same limit because they carry `utilization_precise`. No model names are hard-coded.
Scoped rows never drive the rings or paid mode: a model limit at 100% is a red row (and an amber/red badge on the 1×1 from 90%), not a red session ring. With no session limit (Ultra), the 1×1, 2×2 and tile show the week as their ring, labelled "Week"; the 4×2 and the app drop the session ring and card. When the 4×2 is short on space it keeps All models and the most constrained scoped rows.
**Why:** per-model weekly limits (Max's Fable limit today) now appear only in `limits`, so the `seven_day_*` auto-detection never saw them, and Ultra has no 5-hour limit to put in the ring.
**Credit (approach only, no code copied, all MIT):** [jens-duttke/usage-monitor-for-claude](https://github.com/jens-duttke/usage-monitor-for-claude) (`_merge_scoped_limits`: scoped limits shown at 0% before first use, top-level fields not overwritten), [steipete/CodexBar](https://github.com/steipete/CodexBar) (`ClaudeScopedWeeklyLimitMapper`: "<model> only" titles, skipping an all-models scope, the most constrained scoped limit wins the small display), and [G-biggy/claude-pulse-android](https://github.com/G-biggy/claude-pulse-android) (`UsageData.parseLimits`: `limits` first with a legacy fallback, model then surface names).
**Assumptions:** the Max and Ultra shapes come from those projects' tests and our own synthetic fixtures, not from live Max or Ultra accounts. Ultra was detected as "no session limit anywhere" (`five_hour` null and no `session` entry), so a plan with a session limit that sent `five_hour: null` while idle would have been shown as Ultra. Narrowed on 2026-12-09, see "Ultra only when the limits list says so" below.

## 2026-12-09: A radial tick marks elapsed time on every ring

**Decided:** the rings (1×1, 2×2, 4×2 and the app's session ring) mark elapsed time with a radial tick that crosses the track and overshoots both edges by a fifth of the stroke, over a halo in the background colour. It replaces the dot and means the same as the tick on the weekly bars. The tick and halo fit inside the inset the dot used, so ring sizes don't change; the 2×2 draws a thinner tick because its ring is drawn larger.
**Why:** one meaning, one mark: the bars already used a tick, so the rings now match and one caption ("Ticks = how much of the session or week has passed") covers both. The halo keeps the tick visible on the coloured arc and on the track.

## 2026-12-09: Say why a refresh failed

**Decided:** a refresh returns a typed failure: no connection (unknown host, refused connection, timeout, and any other I/O error), rate-limited (429), server error (any other non-2xx, with its code), security check (`SSLPeerUnverifiedException`, which is how a pin mismatch surfaces) or unexpected data (a body that doesn't parse). 401 and 403 still sign out. The app shows "Couldn't refresh at 10:27 AM · no connection" in a banner under the title and "Data from 10:21 AM" in the header until a refresh succeeds. Widgets don't show errors; they keep their "Updated …" line.
**Why:** "Couldn't refresh" alone doesn't say whether to wait, check the network or worry. A failed pin in particular should read differently from a dropped connection.
**Assumption:** other `SSLException`s (a handshake cut off by a flaky network or a captive portal) count as no connection, not as a security check; only the pin failure gets that label.

## 2026-12-09: Ultra only when the limits list says so

**Decided:** the no-session layout (week in the rings, no session card or 4×2 ring) is used only when the `limits` list is present, with at least one usable entry, and has no `kind == "session"` entry. When the list is missing (or empty) and `five_hour` is null, the layout stays normal and the session shows as unknown: "—" in the rings, "Session —" on the tile.
**Why:** a missing `five_hour` alone doesn't prove the plan has no session limit; an idle session or an older response shape looks the same. Showing the week in the session's place then hid that a session limit exists. An empty list is treated like a missing one, as the limits-list decision above already does for parsing.

## 2026-12-09: Covered for you: promotional credits, known codenames only

**Decided:** the app shows promotional dollar credits in a "Covered for you" card below This week. Only two top-level codename objects are read, with hard-coded labels: `harbor_lantern` = "Projects credit", `maple_sundial` = "Claude Duet credit". Each needs numeric `limit_dollars` (above 0) and `used_dollars`. A credit with `listed_only` true and `started` false is hidden, and so is the card when nothing is left. The date line is "Expires Tue Dec 15, 8:32 AM" from `resets_at`, or "Resets Tue 11 PM · ends Jan 9" when `ends_at` is set. Widgets don't show credits.
**Why hard-coded:** the API sends these under internal codenames with no display name, so there is nothing to show but a mapping. A label we can't be sure of would be worse than no row, so unknown codenames with dollar fields are skipped rather than shown under a guessed name. The mapping is kept by hand: when a codename changes or a new credit appears, it stays hidden until it's added here.
**Assumption:** the dollar fields are USD.

## 2026-12-12: Clear the WebView's copy of the cookie after sign-in

**Decided:** once the session cookie is saved to the app's encrypted store, the sign-in screen stops the page and clears the WebView's cache, cookies and web storage, and closes only after the cookies are removed.
**Why:** a review found that sign-in flushed the cookie to the WebView's cookie database, a plaintext copy outside the encrypted store. Refreshes only use the stored copy, so the WebView's copy had no use.

## 2026-12-12: Sign out clears WebView data too

**Decided:** sign out clears the WebView's cookies and web storage as well as the stored credentials and the usage cache.
**Why:** the WebView is the other place claude.ai data lands on the phone. Sign out should leave nothing of the session behind.
**Limit:** this removes the cookie from the phone; it doesn't end the session on claude.ai's side.

## 2026-12-12: No backups, no phone transfers

**Decided:** `allowBackup="false"` and `fullBackupContent="false"`, plus `dataExtractionRules` that exclude every domain under both `<cloud-backup>` and `<device-transfer>`.
**Why:** with no backup attributes, Auto Backup and device-to-device transfer were on, so app data could leave the phone. On Android 12 and later `allowBackup="false"` alone doesn't stop transfers, hence the rules file.
**Tradeoff:** after moving to a new phone you sign in again. Settings (wallpaper colours) don't carry over either.

## 2026-12-12: Encrypted DataStore with Tink instead of EncryptedSharedPreferences

**Decided:** credentials (session cookie, org ID) are one `@Serializable` object in a DataStore wrapped in datastore-tink's `AeadSerializer` (AES-256-GCM, file name as associated data), as set up in the DataStore 1.3.0 release notes. The Tink keyset is protected by an Android Keystore master key. No hand-written crypto. Anything that can't be read or decrypted counts as signed out: the file is reset, or the keyset and file are reset if the key is unusable. No migration from the old store.
**Why:** `EncryptedSharedPreferences` and `MasterKey` (security-crypto) are deprecated; datastore-tink is the official replacement. No migration because 2.12's new app ID means everyone signs in fresh anyway.
**Tradeoff:** the store's functions are now suspend. The app screen reads once with `runBlocking` before its first frame, so a signed-in user doesn't see the sign-in screen flash; the old store also read synchronously there.
