# ChatWork JARVIS-style Android upgrade

## Outcome
Upgrade the existing ChatWork Android app into a more capable, phone-first assistant inspired by JARVIS/ULTRON, while keeping the ChatWork app identity and its offline-first Hindi, Gujarati, and English experience.

## Work
1. Expand the device profile using the current Android resource metrics. Show phone compatibility and current model readiness clearly, and keep the profile privacy-safe; do not collect device-unique IDs, contacts, or screen contents.
2. Connect voice requests to a small, explicit Android action catalog. The assistant must identify a supported action, show exactly what it will do, and wait for confirmation before running it. Free-form model output must never execute commands or taps. Preserve the visible microphone notification, Stop control, and local audit trail.
3. Bring chat, voice, plan review, device readiness, and approved phone actions into a coherent assistant flow. Keep existing model downloads and offline inference behavior; do not silently download, enable, or run models/actions.
4. Strengthen the ChatWork GitHub workflow with automated checks for the action rules and device-profile decisions before producing the existing APK/AAB artifacts. Preserve current signing and production publishing conditions.
5. Verify the Android build, tests, manifest permissions, and workflow artifact checks. Treat real-device wake-word, microphone, battery, and model tests as unverified until tested on a physical phone.

## Integration boundary
The checked-in app has no confirmed Windows companion or named smart-home platform. This update will be phone-first; actual PC and Smart Home control is deferred until the target system is identified. Any later connection must be explicitly paired, revocable, allowlisted, and confirmed per action; no hidden or unattended PC control.

## Technical details
- Keep changes in the existing `android-ai-voice/` Android project and `.github/workflows/chatwork-android.yml`.
- Reuse the current device metrics, offline assistant, and limited accessibility service; do not add screen-reading or arbitrary command execution.
- Add focused Kotlin unit tests for device readiness and supported-action authorization, and run them in GitHub Actions before release builds.
- Do not move app data, authentication, or functions to another backend, and do not add backend schema changes for this phone-first update.