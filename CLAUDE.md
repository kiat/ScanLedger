# CLAUDE.md

@AGENTS.md

## Claude Code notes

- Read [AGENTS.md](AGENTS.md) first. It holds the architecture, invariants and build commands, and applies to you.
- After any code change, run `./gradlew -q assembleDebug` (with a JDK 17 to 21 `JAVA_HOME`) and report the result honestly. You cannot test camera scanning or Canvas on a phone from here, so say when something is unverified.
- When the user asks to "build", run `assembleDebug`. "Clean and build" means `clean assembleDebug`. Afterwards give the APK path: `/Users/kiat/git/ScanLedger/app/build/outputs/apk/debug/app-debug.apk`.
- The user usually wants the README kept in sync with each feature. Update it unless told not to.
- Settings UI wording matters to end users (teachers and TAs scanning attendance). Prefer plain, specific titles with a one-line explanation.
- Ask before committing, pushing, or sending real data to Canvas. Use a test course for any live API check.
