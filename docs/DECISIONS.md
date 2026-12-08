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

**Decided:** parse fields as they appear in an actual usage response: per-model weekly quotas, `seven_day_breakdown`, `spend`, `utilization_precise`. Ignore unknown and codename keys. A verbatim response with no IDs or credentials is kept as a test fixture.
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
