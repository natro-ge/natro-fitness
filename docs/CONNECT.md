# GymLog's connector

How Natro (or any app signed with GymLog's key) reads and changes GymLog on the phone. It's a contract: fields are only
ever added, never renamed or removed; `about` gives its version and operations.

## Calling it

```kotlin
val out = context.contentResolver.call(Uri.parse("content://app.gymlog.connect"), op, argsJson, null)
out.getString("result")  // JSON, when it worked
out.getString("error")   // a message to show, when it didn't
```

- **Who may call:** `app.gymlog.permission.CONNECT`, `protectionLevel="signature"`. The caller declares
  `<uses-permission android:name="app.gymlog.permission.CONNECT"/>` and `<queries><package android:name="app.gymlog"/></queries>`,
  and must be signed with the same key (today both are signed with this PC's debug keystore).
- **Threads:** each call runs on GymLog's main thread through the same code the screens use, so a change shows at
  once; a call answers within 10 s or says it didn't. Call it off the caller's main thread.
- **Times** are local, `2026-12-10T18:30`; dates `2026-12-10`. Weights are in the unit they were logged in (`kg`/`lb`).
- **Undo:** every write answers with `"undo": <token>`; `undo {"token": n}` reverses it. The last 30 are kept.

## Reads

| op | args | answer |
|---|---|---|
| `about` | — | `version`, `ops` |
| `summary` | `weeks` (1–52, default 4) | `muscles` (hard sets a week against target, `volume` under/in range/over, `recovery` ready/recovering/not recovered, `fatigue`, `ready_at`, `last_trained`, `top_exercises`), `lifts` (first and last estimated 1RM in the range, `change_pct`; `counted_from` when he reset its strength baseline: nothing before that date counts for strength), `prs`, `effort` (RIR mix), `sessions` (count, per week, last), `bodyweight`, `profile`, `limits`, `gym`, `missing_here`, `live`, `notes` on how it's counted |
| `history` | `from`, `to`, `exercise_id`, `limit` (≤ 60, default 10), `include_hidden` | `sessions` newest first, each with its `sets` (with ids, for editing; `before_baseline: true` on those from before the exercise's strength baseline) |
| `exercises` | `query` (words in the name), `muscle`, `equipment`, `limit` (≤ 60) | the catalog, most used first: id, name, equipment, muscles, `sessions_done`, `last` sets, `missing_here` |
| `live` | — | `running`; the session, `queue` (each exercise's `state`: not started/started/done, its sets and target), `can_undo_change` |
| `plan` | `split` (default: the next day in the rotation) | the saved plan for that day, as the Plan screen shows it |
| `export` | `known` (the last `fingerprint`) | everything Natro's server keeps a copy of, compact: `sessions` `[id, started_ms, ended_ms, split, gym]`, `sets` `[session_id, exercise_id, kg, reps, rir, warmup 0/1, logged_ms]`, `exercises` `{id: {name, credit: {muscle: sets}}}` for those in the log, `targets` `{muscle: [low, high]}`, `fingerprint`; hidden sessions left out. When `known` is the current fingerprint: just `{"same": true, "fingerprint"}` |

## Writes

| op | args | does |
|---|---|---|
| `edit_set` | `set_id`, any of `weight`, `unit`, `reps`, `rir` (0–3, null), `warmup`, `exercise_id`, `note` | fixes a logged set; answers `before` and `after` |
| `add_set` | `session_id`, `exercise_id`, `weight`, `unit`, `reps`, `rir`, `warmup`, `at`, `note` | a set he forgot to log |
| `delete_set` | `set_id` | |
| `edit_session` | `session_id`, any of `split`, `gym`, `note`, `started`, `hidden` | |
| `plan_day` | `split`, `exercises` (as a plan: `exercise_id`, `sets`, `reps_low`, `reps_high`, `rir_target`, `weight`, `unit`, `warmups`, `cue`, `reason`), `note`, `asked` | saves it as that day's plan; he starts it from the app |
| `replace_rest` | `exercises` (as above), `missing_here` (ids this gym doesn't have), `note` | replaces the exercises not started yet in the live workout; what's started stays |
| `add_limit` | `text`, `days` or `until` (none: until removed) | |
| `remove_limit` | `id` | |
| `set_missing` | `exercise_id`, `missing` (default true), `gym` (default the current one), `note` | |
| `undo` | `token` (none: the latest) | |

Starting a workout isn't here: Android doesn't let a background call start GymLog's foreground service. `plan_day`
saves the plan and he taps Start.

## Checking it

`gradlew connectedDebugAndroidTest` runs `ConnectorTest` on the phone, through the provider, on the real data: reads,
an edit and a limit each undone and checked back, and refusals. `gradle.properties` keeps GymLog installed afterwards
(`android.injected.androidTest.leaveApksInstalledAfterRun`): without it Gradle uninstalls the app, which erases every
workout on the phone (it did once, 2026-12-10; restored from a backup). Back up first all the same:
`adb exec-out run-as app.gymlog sh -c 'tar cf - databases files shared_prefs' > backup.tar`.

## Changes

Every database write (Db.onWrite) leads, 20 s after the last of a burst, to a broadcast `app.gymlog.CHANGED` to Natro's phone app (`dev.natro`), heard only with `app.gymlog.permission.CONNECT` (connect/Changes.kt). Natro's brain then asks for `export` with the fingerprint it has.
