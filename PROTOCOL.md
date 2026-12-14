# RPC protocol notes

Verified against pi 1.8.0 by piping records into a live `pi --mode rpc --no-session`,
not read off the docs alone. Everything here is what `Agent.kt` relies on.

## Framing

Strict JSONL: one JSON object per line, LF terminated, optional trailing CR stripped.
Split on **LF only**. `U+2028`/`U+2029` are legal inside JSON strings and will break a
generic line reader — `Agent.events()` reads bytes and splits by hand.

Read stdout continuously. pi honours backpressure, and a client that stops reading
stalls the process. Worse: closing stdout early kills it — observed directly, `EPIPE`
in stderr and the process exits. Never wrap stdout in something that closes on the way
out of a composable.

Diagnostics go to stderr. Never parse stderr as protocol.

## Verified by experiment (1.8.0)

Three things that reading the docs alone would have gotten wrong or left ambiguous:

**Closing stdin is a shutdown request.** A prompt piped in and immediately followed by
EOF produced `disposition: "started"`, then `agent_start`, `turn_start`, `message_start`
— and then a clean `exit=0` with no text and no `agent_settled`. pi disposed the runtime
mid-run because stdin had closed. The client must hold stdin open for the life of the
session; EOF means "quit".

**Thinking arrives before text, and shares the stream.** With thinking on (default
`medium`), `message_update` carries `thinking_delta` events first, then `text_delta`.
`contentIndex` differs between them (`0` for thinking, `1` for text) — so never key on
`contentIndex`, and never render `thinking_delta`. It is plumbing, and it is also the
model's private reasoning; it goes in the bin with the tool events.

**`agent_settled` carries `aborted`.** `{"type":"agent_settled","aborted":false}`. Useful
for distinguishing "finished" from "user stopped it" without parsing prose.

Simplification accepted: we render from `text_delta` only and ignore `message_end`, which
is the authoritative completed message. If the rendered text is ever truncated relative to
`message_end`, reconcile against it instead of trusting the delta stream.

## Records we send

```json
{"id":"p1","type":"prompt","message":"hi"}
{"type":"extension_ui_response","id":"uuid-2","confirmed":true}
{"type":"abort"}
```

`id` on commands is optional but correlating by ID is required in practice, because
command handling is asynchronous and responses can interleave.

## Records we read

| type | shape | what the UI does |
|---|---|---|
| `message_update` | `assistantMessageEvent.type == "text_delta"`, `.delta` | appends text |
| `agent_settled` | `.aborted` | stops the dots; pi will not continue automatically |
| `extension_ui_request` | `method == "confirm"`, `.id`, `.title`, `.message`, `.timeout` | one bubble with Yes / No |
| `response` | `.success == false`, `.error` | one bubble of prose |

`agent_settled`, not `agent_end`: retries, compaction, and queued follow-ups can still
follow `agent_end`.

## Records we receive and drop

`tool_execution_start/end`, `tool_result`, queue and retry events, token accounting,
`extension_ui_request` methods other than `confirm`, and every `response` with
`success == true`.

This is the whole minimal-UI decision, in one place: the agent's plumbing never becomes
the user's interface. If the plumbing is ever needed for debugging, it goes behind a
setting, not into the transcript.
