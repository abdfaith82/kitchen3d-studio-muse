# Firestore emulator tests — how to run them

The three tests in
`app/src/test/java/com/example/data/remote/FirestoreKitchenRepositoryRuleTest.kt`
(create/read/update/delete a kitchen design, create/read a component,
permission-denied for unauthenticated / cross-user writes) talk to the
**Firebase emulators**, not to production Firebase:

- Firestore emulator: `127.0.0.1:8085`
- Auth emulator: `127.0.0.1:9099`
- Project id: `demo-kitchen3d-studio` (see
  `app/src/test/java/com/example/base/FirestoreEmulatorTestBase.kt`)

## They never run in normal CI

`app/build.gradle.kts` excludes the class from the default
`testDebugUnitTest` run, so a normal CI build stays green with **no
emulator running**. Two further guards keep it that way:

1. `FirestoreEmulatorTestBase.setupEmulator()` probes both ports and
   **skips** every test via JUnit `Assume` when nothing answers — an
   accidental direct run without emulators is a skip, not a failure.
2. The coroutine wait loop in the rule test (`runWithMainLooperIdle`)
   has an explicit **30 s timeout** and then fails the single test
   instead of looping forever (the audit's F-05 hang).

## Running them (opt-in)

1. Install the Firebase CLI and start only the two emulators (the
   Firestore rules in `firestore.rules` are loaded by the emulator):
   ```sh
   firebase emulators:start --only firestore,auth
   ```
2. In another terminal, from the repo root:
   ```sh
   gradle :app:testDebugUnitTest -PfirestoreEmulator=true
   ```
   The `-PfirestoreEmulator=true` property flips the test filter to run
   **only** `FirestoreKitchenRepositoryRuleTest`. Without the property
   the class is excluded again.

## If a test fails

- `PERMISSION_DENIED` assertions failing usually means the emulator
  started without the repo's `firestore.rules` — restart it from the
  repo root so it picks the rules up.
- A 30 s `runWithMainLooperIdle` timeout means the emulator answered
  the TCP probe but never completed the Auth/Firestore call — check
  the emulator log for rule or connection errors.
