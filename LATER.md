# Later

Decided in conversation, not yet built. Roughly in the order I would attempt them.

## Resuming a killed task (the job ledger)

The one piece that makes long work trustworthy. Android kills background work, and a task
that has to start over is worse than one that never began.

- A long operation becomes a **job**: id, argv, working dir, the enumerated list of items,
  a done flag per item, and a staging directory.
- Outputs are staged and moved into the user's folder only when a job completes, so a kill
  never leaves half-written files where they would be seen.
- On restart the app reads the ledger, resumes at the first unfinished item, and tells the
  model what happened ("interrupted after 231 of 400; resumed") so the next turn is not
  confused by a session that ends with an unanswered tool call.
- Resume granularity is the listed item, not the instruction: an interrupted encode redoes
  that item and nothing else.

## Where resume happens

Not on reopening the chat. Resume belongs to **starting an engine for a conversation**, because
that is the first moment the app knows the session and can look at its ledger. Three places
call it: the first launch, switching back to a chat whose runner had to be evicted, and the
foreground service restarting after a kill.

The user should never watch a loading screen for it. What they see on reopening:

1. The transcript, drawn from the session file, immediately. That already works.
2. A dot on that chat, because a runner is working, and the assistant saying in one line what
   it is doing: *"Picking up where the last job stopped; 7 of 40 left."*
3. When it finishes, the result as a normal message, plus a notification if they have moved on
   to another chat.

So the honest answer to "does he see it loading and then get the result" is: he sees the
conversation, not a spinner. The engine start is the only latency, and it happens behind
content that is already on screen.

What resume does with the ledger:

- Items already marked done are skipped.
- The item that was in flight is discarded from staging and run again, because a half-written
  output is worse than a repeated one.
- Staged output is moved into the user's folder only when the last item finishes.
- Then the app tells the model, in the conversation, that the interrupted work completed. The
  session would otherwise end with a tool call that never returned, which confuses the next
  turn.
`

## Media generation

OpenRouter serves image, video and audio. There is already a `media-generation.ts` in this
machine's `~/.pi`; with jiti shipped, porting that shape is cheaper than writing new tools.

- One key field. Detect the provider rather than asking: `sk-or-v1-` OpenRouter,
  `sk-ant-` Anthropic, `sk-proj-`/`sk-` OpenAI, confirmed with a cheap authenticated call.
- Media tools exist only when the detected provider offers them; say so in one sentence
  rather than showing a button that cannot work.
- Generated media is a file like any other: it lands in a granted root, and the same gate
  and undo apply.

## Dropped, and why

**Undo cache caps as settings.** The caps are fixed at 1 GB / 20 entries / 14 days and there is
a "clear now" button. Editing the numbers is a preference nobody has asked for.

**Deleting a skill from the list.** Skills are read-only in the UI on purpose. If one has to go,
the files are plain and the assistant can be asked.

**An ICU-free node.** Node ships full ICU because the alternative is dates, numbers and collation
quietly answering in English. It is 33 MB of the APK and worth it.

## Archives

zip and tar already work through Python's stdlib. RAR is proprietary and needs a tool pack;
say where it came from rather than bundling it silently.

## Size and packaging

`runtime.zip` is no longer deflated twice, which is what took the APK from 97 MB to 75 MB.
Everything else is deliberate.

## Rough edges worth knowing

- `chat` switching restarts the engine on the session file (see README).
- `App.kt` and `Chat.kt` have been edited many times; reformat before adding.
- The busy dot in the drawer is keyed to the session file the engine creates; a chat that
  has not yet written one is not shown as busy.
