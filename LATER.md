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

## Media generation

OpenRouter serves image, video and audio. There is already a `media-generation.ts` in this
machine's `~/.pi`; with jiti shipped, porting that shape is cheaper than writing new tools.

- One key field. Detect the provider rather than asking: `sk-or-v1-` OpenRouter,
  `sk-ant-` Anthropic, `sk-proj-`/`sk-` OpenAI, confirmed with a cheap authenticated call.
- Media tools exist only when the detected provider offers them; say so in one sentence
  rather than showing a button that cannot work.
- Generated media is a file like any other: it lands in a granted root, and the same gate
  and undo apply.

## Undo cache controls

Three numbers (1 GB / 20 entries / 14 days) and a "clear now" button, in settings.

## Archives

zip and tar already work through Python's stdlib. RAR is proprietary and needs a tool pack;
say where it came from rather than bundling it silently.

## Size and packaging

- `runtime.zip` is already compressed; it should be stored, not deflated again.
- A node built with `--with-intl=none` would drop ~33 MB of ICU from a ~97 MB APK.

## Rough edges worth knowing

- `chat` switching restarts the engine on the session file (see README).
- `App.kt` and `Chat.kt` have been edited many times; reformat before adding.
- The busy dot in the drawer is keyed to the session file the engine creates; a chat that
  has not yet written one is not shown as busy.
