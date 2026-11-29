# Agent events

- Android Compose / android_fixes added catalog deletion and confirmation, migrated the element preview to a stable texture, and changed import and lifecycle behavior.
- iOS SwiftUI / ios_editor added confirmation, element bookmark parity, scene-aware playback, inline import status, UI smoke coverage, and committed-delete settings cleanup binding.
- Platform Ops / subscription_platform_ops verified the local RuStore APK and matching release key, and read App Store Connect build and compliance states.
- Client / protocol_reviewer found picker return autoplay, post-commit settings failure, and missing iOS cleanup wiring. All three were addressed. Source re-review of 1cc7e13 found no remaining P0/P1 in this wave. Runtime acceptance is separate.
- Architecture / rehearsal_architect confirmed Android Flutter startup migration is missing and mapped the data sources and safe upgrade test.
- Orchestrator / root implemented shared persistent deletion, integrated both platforms, and triggered iOS QA and signing on separate build branches after the manual branch picker failed.
- Android migration source, review, package-signature compatibility, fixture upgrade and persisted state verified on a disposable emulator. Apple verified upload 23, and RuStore requires operator sign-in.
- iOS SwiftUI / ios_editor split deletion from lifecycle verification and switched the simulator via Settings. Root verified both passed in XCTest; the narrowed job failed only the full-suite screenshot checklist.
