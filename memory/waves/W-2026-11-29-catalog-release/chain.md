# Chain

- Orchestrator / root owns shared deletion, integration, Android builds and release checks.
- Android Compose / android_fixes owns Android app UI and lifecycle.
- iOS SwiftUI / ios_editor owns iOS UI, lifecycle and bridge.
- Client / protocol_reviewer reviews both platforms and shared changes without editing.
- Android upgrade / rehearsal_architect owns core:data Flutter legacy reader/migration record and repository transaction, the shared legacy choreography projector, Android startup handoff, and focused migration tests in this isolated worktree. Root owns build, integration and store checks.
