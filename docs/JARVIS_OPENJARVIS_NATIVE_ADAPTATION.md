- Added a shared native `JarvisInferenceEngine` contract and wired the existing saved-provider fallback loop through its HTTPS implementation. Gemini, Anthropic, and OpenAI-compatible formats are dispatched through one adapter; Groq and Cloudflare use the OpenAI-compatible wire protocol.
- Provider requests enforce HTTPS, disable redirects, cap response bodies at 1 MB, preserve bounded timeouts and provider cooldown/`Retry-After` handling, and retain the user's saved provider order.
- Screen-derived evidence is fail-closed to on-device inference; it is never sent to a configured cloud provider, and the request stops with a clear explanation when no tested local model is selected.
- The existing task classifier/model route policy now controls local-only versus cloud-eligible inference; local inference remains the final fallback for non-screen requests when selected.
# OpenJarvis → ChatWork JARVIS Native Adaptation

**Upstream:** https://github.com/open-jarvis/OpenJarvis  
**Reviewed ref:** `main` (reviewed 2026-12-03)  
**Upstream license:** Apache-2.0  
**Target:** `android-ai-voice` native Kotlin runtime  
**Status:** architecture audit + first trace primitive; not a full port.

## Decision

Do not embed OpenJarvis's Python runtime, Ollama service, Rust extension, desktop UI, or host-side dependencies in the Android APK. The upstream project documents Python 3.11–3.13 and a host-oriented install flow. ChatWork targets Android 16 / API 36 and a 6 GB-class phone. Port the useful contracts into the existing native Kotlin runtime instead.

No upstream source files are copied in this change. This is an independent Android implementation inspired by the documented architecture. Keep the upstream Apache-2.0 license and attribution if any upstream code is copied in a future change; retain its NOTICE and applicable license notices.

## Five-primitive mapping

| OpenJarvis primitive | Existing ChatWork implementation | Native adaptation |
|---|---|---|
| Intelligence | `AssistantModelPolicy`, `QwenModelManager`, provider configuration and model smoke tests | Keep one capability-aware catalog. A model is usable only after checksum + real inference smoke test. |
| Engine | Existing Gemini, Groq, Cloudflare and local Qwen paths | Keep provider-specific adapters. Do not add Ollama or a Python server to the phone. Normalize streaming, cancellation, timeouts and errors behind a Kotlin interface in a later pass. |
| Agents | `JarvisAgentLoop`, task manager, agent teams | Keep bounded plan → execute → verify, cancellation, deadline, idempotency and stop-on-uncertain-side-effect. |
| Tools | `JarvisSkillRegistry`, `JarvisSkillHandlerRegistry`, MCP bridge, Android accessibility/device handlers | Only registered native handlers; remote MCP metadata never grants permission. Sensitive actions require confirmation and local verification. |
| Memory | Device-local conversation, personal and semantic SQLite stores | Preserve local-only storage and explicit memory consent. Keep raw screen text, audio, credentials and payment data out of memory. |
| Learning / traces | Existing explicit pattern learning; no general execution trace sink in the reviewed AgentLoop | Add opt-in, metadata-only local SQLite traces. Never store prompts, action arguments, screen contents or provider output. |

## First implementation in this branch

- Added an optional `JarvisAgentTraceSink` to `JarvisAgentLoop`.
- The loop emits task-start, action-planned, action-executed and action-verified metadata.
- Added an app-private SQLite sink with an explicit opt-in callback, a hard 1,000-event retention bound and a clear operation.
- Trace failures are isolated and must not change task execution.
- No raw user text, tool input, screen content, audio, model output or secrets are recorded.
- Tracing remains disabled unless the application supplies an enabled sink.

## Android-specific constraints

1. AccessibilityService and Android system permissions remain the only device-control route; this framework does not bypass OS restrictions.
2. Banking/secure windows, lock screen, protected content and OEM restrictions can block screen inspection or actions.
3. Screen-bearing prompts must continue to use the selected local model and fail closed when unavailable; never silently route screenshots/OCR to a cloud provider.
4. Use current available RAM, storage and thermal state, not the phone's advertised physical RAM, for local model admission.
5. On 6 GB devices, serialize heavyweight LLM, ASR, TTS, OCR and embedding sessions through the existing runtime arbiter.
6. External side effects (WhatsApp send, calls, purchases, settings changes) require exact-target checks, risk gating and independent verification. Never retry when a side effect may already have happened.

## Remaining integration work

- Add a common Kotlin inference-engine contract and adapt each existing provider without changing current provider precedence.
- Add a read-only capability/model registry view to JARVIS Setup; never show a provider as ready before a live health/smoke check.
- Wire the trace store to the user's explicit Diagnostics/learning preference and provide a visible clear-traces control. Do not enable trace capture by default.
- Extend trace analysis with bounded latency buckets and failure categories after adding timestamps around planner/executor calls. Do not train on private prompts or screen contents.
- Add the common Kotlin inference-engine contract only alongside real adapters for Gemini, Groq, Cloudflare and the local runtime; do not introduce an unused abstraction or claim unified routing until each adapter is wired and smoke-tested.
- Add tests for trace opt-in, retention, clear, trace-sink failure isolation and cancellation.
- Run Android Gradle/JVM tests, both distribution-flavor manifest checks, APK build, then physical-device tests on RMX3999. CI success alone is not proof of phone-level functionality.

## Verification boundary

This branch is a code change, not a release. No APK is installed on the user's phone, no external account is connected, and no real-world device-control workflow is claimed as verified until the build and device tests complete.
