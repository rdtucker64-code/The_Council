# Assistant Chat Review Notes

Snapshot date: 2026-12-15
Scope: regular assistant chat path only (not D&D, chess, or cost estimator).
Source: read-only review. Line numbers are from that snapshot and may drift.
No fixes applied yet.

## Must-fix bugs and risks

1. History summarization is dead code on the assistant path.
   - `sendHiddenMessage()` has no callers.
   - `rebuildContext()` is called only by `sendHiddenMessage()`.
   - `summarizeMessages()` is called only by `rebuildContext()`.
   - Normal chat never writes `ChatEntity.summary` or `summarizedUpTo`.
   - `newConversation()` filters history by `createdAt > summarizedUpTo` (stays 0), and `trimToBudget()` silently drops old turns.
   - The dormant path uses `DndConfig.SUMMARY_PROMPT` (a D&D story prompt) and a trigger of `8192 * 4 * 0.75 = 24576` chars, above the normal assistant history budget.
   - Files: `MainActivity.kt`, `DndConfig.kt`, `ChatDatabase.kt`.

2. The context-window setting does not reach the engine.
   - `engineCtx` is set from the startup profile once at about `MainActivity.kt:6107`.
   - Normal `ensureEngine()` calls use the default 8192.
   - The `ProfileEntity.contextWindowSize` slider is 1024..16384 but is not used by normal loads.
   - `LlmEngineManager.ensureEngine()` ignores a different `ctxSize` when an engine is already loaded (except vision reloads).
   - Files: `MainActivity.kt`, `LlmEngineManager.kt`, `ChatDatabase.kt`.

3. Prompt budget misses large injected text.
   - `newConversation()` computes the token budget before it appends `extraSystemContext`, the continuity cue, and tool definitions.
   - `send()` adds retrieval, attachment context, and the current user message after the budget calculation.
   - KB injection can add ~1000 chars plus a ~700-char active project note.
   - General chat has no equivalent of D&D's `EFFECTIVE_PLAY_CONTEXT_CAP` (~2600).
   - Files: `MainActivity.kt`, `KbUtils.kt`, `DndConfig.kt`.

4. Repetition retry duplicates the current user message.
   - On retry, `msgsForRetry = savedMsgs.filter { it.id != assistantMessageId }` still includes the current user message.
   - The next loop sends `finalPrompt` again, which already contains that message.
   - File: `MainActivity.kt` (around `send()` / retry loop).

## Other weaknesses and risks

- `ChatReplyGuard.SHORT_REPLY_THRESHOLD = 300`, but `send()` marks any final reply under 20 chars as "Reply cut short. Tap to regenerate."
- Guard classification relies on `onSources` labels. `UnifiedSearchTool` emits `"Web search \"q\": no results"` and `"Kiwix offline search: \"q\""`; these do not match `classifyToolResult()` empty/error checks.
- Prompt assembly is duplicated in places; changes can drift between copies.
- The `CLARIFY:` example in `AssistantPromptAssembler.DEFAULT_SYSTEM_PROMPT` is fixed/hard-coded.
- `ProfileEntity` flags `toolsEnabled` / `kbEnabled` do not control general-chat tool gating; `ToolGate.selectTools()` does.
- Selecting any other tool can suppress search (`UnifiedSearchTool` is only added under certain gate paths).
- Background scribes (`SessionFactsScribe`, `runBackupScribe`) compete for the single engine mutex and can delay chat or drop an older queued session-fact item.
- Shared D&D config and parsers (`DndConfig`, `DmReplyParser`, etc.) are used by assistant chat and can regress it.
- `send()` appends the retry hint to any short reply, including valid one-liners.

## Quick wins (keep separate from must-fix)

- Fix retry history duplication: do not resend `finalPrompt` with the same user message already in history.
- Match `UnifiedSearchTool` no-result/offline labels in `ChatReplyGuard.classifyToolResult()`.
- Apply the 20-char cut-short hint only when the guard actually flags a structural truncation.
- Make `contextWindowSize` flow into `ensureEngine`/`engineCtx`.
- Account for KB, retrieval, attachment, tool definitions, and current message in the prompt token budget.

## Code strengths worth protecting

- Short, clear assistant persona in `AssistantPromptAssembler.DEFAULT_SYSTEM_PROMPT`.
- Fresh `Conversation` per turn in `newConversation()`, with trimmed history.
- Keyword-gated tools in `ToolGate.selectTools()`.
- Deterministic calculator, date, KB, and codebook helpers.
- Verbatim number/code verification in `SessionFactsScribe` and deterministic `[OVERRIDE]` handling.
- Structural-first retry guard in `ChatReplyGuard`.
- Repetition trim and retry via `RepetitionGuard`.
- Bounded KB injection in `KbUtils.buildInjectionBlock`.
- Streaming-tolerant Markdown rendering in `ActiveChatScreen`.
