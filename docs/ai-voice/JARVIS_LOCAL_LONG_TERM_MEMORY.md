# JARVIS local long-term memory

## Storage and retrieval responsibilities

- Android personal facts and preferences are stored in the app-private SQLite database `jarvis_personal_memory.db`. This database is the source of truth for the original memory text and profile name.
- `JarvisPersonalMemoryStore` performs local CRUD, normalized deduplication, bounded retention, and one-time migration from the former `chatwork_user_memory` SharedPreferences store. Legacy copies are removed only after the SQLite migration transaction commits.
- The separate `jarvis_semantic_personal_memory_search.db` SQLite index stores E5-generated vectors and text chunks for retrieval. It is a rebuildable index, not the authoritative personal-memory store.
- Multilingual E5 Small ONNX runs locally. It uses `query:` and `passage:` prefixes, masked mean pooling, and normalized vectors. The retrieval path fuses semantic similarity with lexical ranking.
- When E5 assets are missing, Qwen owns the local inference budget, RAM is low, or thermal pressure is severe, JARVIS falls back to lexical retrieval rather than claiming semantic search succeeded.
- Indexing is bounded to the 500 most recent personal memories. Background indexing is scheduled by WorkManager; a query can also index a small bounded batch.

## Memory maintenance and deletion policy

- Explicit voice requests can save or remove memories. Duplicate saves update the existing row rather than creating another copy.
- AI maintenance may add, correct, and deduplicate memories. AI deletion remains denied unless the caller supplies explicit user approval for the exact target.
- Clearing all memories requires a separate confirmation phrase. The SQLite records and saved profile name are cleared only after confirmation.
- Deleting an assistant response or chat turn does not delete rows from the personal-memory database.

## PC storage

- The PC companion stores that PC's memories in `~/.workly-jarvis/memory.sqlite3` using SQLite.
- PC memory is isolated to that host. Android and PC databases are not automatically synchronized.
- The PC companion does not use Android's E5 ONNX model; its recall path currently uses bounded local SQLite keyword matching.

## Diagnostics and limits

- The E5 diagnostics panel reports model asset verification, ONNX session state, embedding counts/dimensions, semantic searches/hits, indexed vector counts, fallback counts/reasons, and inference latency. It does not record memory text, prompts, or vectors.
- SQLite persists across ordinary app restarts and app updates. Android uninstall, clearing ChatWork app data, device loss, or storage corruption can still remove local-only memories. Export/restore backup is a separate future safeguard and is not implied by local SQLite persistence.
- CI compilation/unit tests and real-device retrieval/thermal/RAM behavior must be checked independently. A successful build alone does not prove E5 retrieval quality or RMX3999 performance.
