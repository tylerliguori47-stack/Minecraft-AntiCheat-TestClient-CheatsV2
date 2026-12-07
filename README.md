# AntiCheatElite 0.6.7 — Staff notes and simplified commands

An alert-only Paper 1.21-series plugin, targeting Java 21 and the original Paper 1.21.4 API. Rebuilt from the recovered 0.5.0 source. No automatic kicks, bans, rewards or movement corrections.

## Installation
1. Stop the Minecraft server from its console with `stop`.
2. Move the old AntiCheatElite JAR(s) out of `plugins`. For isolated testing also move MinecraftAntiCheat-0.3.0-SNAPSHOT.jar out of `plugins`; it can still generate independent false alerts. Keep backups.
3. Back up `plugins/AntiCheatElite/config.yml`. This version automatically migrates the old `bounty.enabled`, `bounty.threshold` and `bounty.expiry-seconds` values to `suspicion.*` and removes the public broadcast option. Keep existing logs if desired.
4. Place AntiCheatElite-0.6.7.jar in `plugins`, then start the server normally.
5. Run `acelite status`, `achelp` and `suspicionlist` in the console. Expect version 0.6.7 and `killaura=true` and an empty list after restart. Staff alerts default to console/file only. Optional `staff-alerts: true` sends private messages only to users with `acelite.alert`. Public suspicion broadcasts are not supported.

## Changes in 0.6.7
- `/achelp` describes each available command in plain language and shows staff-only tools only to authorized senders.
- Removed alternate command names and duplicate subcommands. Use the canonical command list below. This is a breaking command-name change; update staff macros and scripts.
- `/acnote <player> <note>` saves a timestamped observation (1–300 plain-text characters) with staff author and player name. `/acnotes <player>` reads the latest 10 notes. `/acscreen <player>` includes the latest five notes, even for a known offline player (no live scores available offline). Known offline names are resolved from the server's player records; ambiguous or unknown names are rejected.
- Notes require `acelite.admin` (OP by default), are stored by UUID in `plugins/AntiCheatElite/staff-notes/<uuid>.txt`, and survive restart, reload and score resets. Notes are append-only and do not influence scores or enforcement. Full history is available in the server files; protect backups and filesystem access. Avoid storing sensitive personal information.

## Historical changes in 0.6.6
- Scores are capped at 100 per player per check, with the original +2 speed, +1 flight/hover/combat, +4 KillAura, and -0.75 clean-evaluation increments unchanged. Overall score remains the highest enabled active check, not a sum. Defaults: alert 20, high movement 80, critical 100. Listing still requires sustained qualifying movement and confirmation; combat-only checks cannot list players. No automatic punishment.
- Existing 0–30 thresholds are converted once to the 100-point scale (6 becomes 20; 24 becomes 80). A `score-scale: 100` config marker prevents repeat conversion. Set this marker when manually configuring new-scale thresholds. Old saved log entries remain unchanged; new detection lines explicitly identify `/100`. Scores are still session-only and protective resets and decay still apply.
- `/acelite clear <player>`, `/suspicionlist clear <player>`, `/acelite reset <player>` and `/acelite dismiss <player>` reset all six scores, active history, cooldowns, pending confirmations and the target's list entry. Available for online players even if unlisted, or offline players with a current listing. Other players, bans and historical logs are untouched. Requires `acelite.admin` (OP by default). New evidence may accumulate after the normal grace period. Reset is logged privately to the server console.
- Global `/suspicionlist clear` still resets movement scores only and preserves combat evidence.

## Historical changes in 0.6.5
- `/acscreen <player>` (alias `/acinspect <player>`) or `/acelite screen <player>` / `/acelite inspect <player>`: private, read-only online player report, restricted to `acelite.admin` (OP by default).
- Reports UUID, game mode, current ping and TPS with configured limits, tracking/grace state, enabled checks, all six current per-check scores, overall highest enabled score, suspicion-list peak and remaining lifetime, plus the count, peak and latest measurement with timestamp/ping/TPS for each check's alert-level findings. Counts are before log cooldown, not separate cheating incidents. No new packet collection or gameplay statistics.
- Recommendation is HOLD if tracking/connection/movement context is unreliable; PRIORITY STAFF REVIEW if a listed movement check is still high; MONITOR / REVIEW for alert-level or recent listed evidence otherwise; NO CURRENT BASIS FOR A BAN for low current evidence. Combat heuristics alone do not warrant a ban. Independent corroboration and staff review are required. No automatic enforcement, public messages or score changes from inspection (expired board entries may be pruned).
- Per-check summaries are bounded in memory and reset on disconnect, reload or dismissal; clearing the list resets movement summaries but preserves combat summaries and persistent logs. Offline players have no live report; review `elite-violations.log` for historical logged findings. No retrospective counts from older versions or previous sessions. Scores are not probabilities.

## Historical changes in 0.6.4
- `/suspicionlist clear` (including existing list aliases) or `/acelite clear` clears all confirmed and pending suspicion entries. Requires `acelite.admin` (OP by default); list-only viewers cannot clear the board. Console use is supported through the same permission.
- Resets movement evidence, movement alert cooldowns and sampling baselines for all currently tracked players to prevent stale scores from repopulating the list. Combat evidence, settings, historical violation logs and bans are not modified. New sustained evidence can populate the list again.
- Reports the number of entries removed privately to the sender and records the action with the sender name in the server console log. No public chat broadcast.

## Historical changes in 0.6.3 (old 30-point scale)
- Integrates the supplied `KillAuraCheck.java` with Elite's `elite.ElitePlugin` rather than the older `MinecraftAntiCheatPlugin`/`getViolations()` API. `onEnable()` registers `new KillAuraCheck(this)` exactly once in addition to the existing listener.
- `KILLAURA`: four consecutive adjacent attack-interval comparisons within 50 ms, with intervals at most two seconds, add 4 points. `KILLAURA_TARGET`: four target changes within a rolling two-second window add 4 points. Both checks have independent per-player scores capped at 30. Clean evaluations subtract 0.75; an idle gap over two seconds resets the new combat history and scores at the next direct hit. At the default alert threshold 6, one qualifying sequence alone does not alert.
- Direct player melee hits against living entities only; sweep damage, indirect damage, cancelled events and duplicate hits in one server tick are ignored. Existing lag/ping, game mode and lifecycle resets apply. Normal cooldown-based attacks and fighting groups of mobs may still look regular or rapidly switch targets, so combat findings remain heuristic-only; they never independently populate the movement suspicion list or cause punishment. Logs contain the check name and score. `staff-alerts: true` enables optional private staff chat notices.
- `killaura-enabled: true` (default) toggles the new check; `combat-enabled: false` disables both the old combat timing and new KillAura checks. `/acelite status` shows whether KillAura is active; `/acscore` explains both checks. Reload resets evidence. All other v0.6.2 commands and protections remain.

## Historical changes in 0.6.2 (old 30-point scale)
- `/acscore`, `/acelite scoring`, and `/acelite score` display the private scoring guide. They require `acelite.admin` (OP by default).
- Scoring ranges reflect the configured alert and listing thresholds. At default settings: 0 none; above 0 to below 6 low; 6 to below 24 elevated; 24 to below 30 high; 30 critical. A score of 30 is maximum suspicion, not mathematical certainty or proof.
- Staff list entries now display severity beside the peak and reason. Public notices and detection logic remain unchanged. Only actual online kicks or bans may produce public removal notices.
- Scores are independent by player and check. Speed adds 2 per suspicious evaluation; flight ascent, hover, and combat timing add 1; clean evaluations subtract 0.75. Combat timing alone cannot list a player. Review context and logs before enforcement.

## Historical changes in 0.6.1
- Rename bounty board to Suspicion List. `/suspicionlist`, `/suspicelist` and `/suslist` are staff-only. The old `/bounty` command is removed.
- `/achelp` and `/acelite help` explain the system to any player privately. Administrative operations are checked separately and remain OP-only by default.
- Actual online kick/ban leave messages are customized via Paper's PlayerKickEvent. A cancelled kick does not produce the custom leave message. The notice states only that a player was kicked/banned, not that they cheated. Offline bans do not trigger this event and are not announced by this plugin. Other plugins or server settings can alter/suppress leave messages. Disable these notices using `announce-removals: false`.
- No new enforcement is added. Detection thresholds and scoring from 0.6.0 remain unchanged.

## Detection changes retained from 0.6.0
- Unsupported stationary location samples do not by themselves count as hover. Active horizontal hover requires at least 35 hover ticks, including 31 active-motion ticks, and 40 unsupported ticks.
- Sustained ascent requires at least 18 consecutive upward ticks and 20 unsupported ticks.
- Speed requires two complete 20-tick halves above the speed limit; the limit is at least 10.5 blocks per second, and accounts for configured walk speed and speed potion effects.
- Faster score decay during clean samples; broader conservative support/environment checks and 4-second default movement grace. Server stalls over 125 ms and poor ping/TPS interrupt pending evidence.
- The suspicion list needs per-check sustained high evidence for 40 ticks, current default threshold 80/100, at least five samples, and no gap longer than 10 ticks. Grace events interrupt confirmation. Existing confirmed suspicion entries retain their normal expiry; moderators may dismiss them. A suspicion entry is not proof of cheating.
- Stationary hovering is intentionally not detected by this heuristic alone; a frozen client position is indistinguishable from stationary hovering using these samples. Conservative environmental exemptions and longer windows may also miss some cheating. No guarantee of zero false positives.

## Current commands (0.6.7; no aliases)
- `/achelp` — help, including commands permitted for the sender.
- `/acelite status` — plugin version and enabled checks (admin).
- `/acscreen <player>` — player evidence and recent notes (admin).
- `/acscore` — explains the 100-point scoring system (admin).
- `/suspicionlist` — recent high-suspicion players (staff).
- `/acelite clear <player>` — reset one player's evidence, keeping notes and logs (admin).
- `/suspicionlist clear` — reset board and active movement evidence; keep combat scores, notes and logs (admin).
- `/acelite reload` — reload config and reset live evidence and board entries (admin).
- `/acnote <player> <note>` — add a private staff note (admin).
- `/acnotes <player>` — read latest 10 private staff notes (admin).

## Build and verification
On a machine with Maven and access to the Paper repository: `mvn clean package`.
This delivered JAR was built using Java 21 with the compile-only API signatures included in the recovered source. Maven and the real Paper API JAR were not available in this build environment. No stand-in API classes are packaged. The offline adapter checks use stand-ins in `tests/offline-adapter/stubs` and do not validate real event dispatch or config migration on a server (synthetic config migration is tested). This is not equivalent to a live Paper integration test. The pure-Java tests were compiled and executed with javac/java; see TEST_RESULTS.txt. Test with a legitimate player first, then with controlled test movement in a private test server. The stationary-position regression is a synthetic scenario, not a replay of Bob's actual packets (those were not available).

### Re-run offline tests (Java 21)
From the source directory on a Unix shell:
```sh
mkdir -p build-offline/{stubs,plugin,tests}
javac --release 21 -d build-offline/stubs $(find tests/offline-adapter/stubs -name "*.java")
javac --release 21 -cp build-offline/stubs -d build-offline/plugin $(find src/main/java -name "*.java")
javac --release 21 -cp build-offline/stubs:build-offline/plugin -d build-offline/tests tests/*.java tests/offline-adapter/AdapterTest.java
for test in EvidenceTest SuspicionBoardTest KillAuraTest AdapterTest; do java -cp build-offline/stubs:build-offline/plugin:build-offline/tests "$test"; done
```
