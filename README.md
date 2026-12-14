# david

An attempt at a phone app that lets you do what you actually want, without arbitrary
restrictions and without needing a computer, a terminal, or a developer environment
somewhere else. It aims to be usable by anyone who can install an app, while still having
the reach of a real toolkit underneath. That reach can grow: skills are plain files,
listed and readable in Settings, and ones you are given can be imported there, so new
abilities arrive without opening a terminal. When a job keeps recurring, the assistant can
write it down as a skill itself.

Built for requests like "convert these to mp3",
"unzip that", "rename these photos by date", "edit this .docx", "grab that video", "pull
the tables out of this PDF", "merge these two PDFs", "strip the location data off these
screenshots". You paste an API key, choose which folders it may touch, and talk to it. If
your key is from OpenRouter it can also make images, video and audio.

It isn't finished, and some of it is rough. A long running task can be left in the
background to notify you when it's done, either by indicator within the app or with an
android notification. Resuming work that Android killed mid-task is designed but not built
yet. The transcript stays quiet: no tool chips, no command lines, no progress bars, because
the point is an assistant rather than a terminal with rounded corners.

## How it works

The engine is [pi](https://github.com/earendil-works/pi), unmodified, running as an RPC
subprocess: JSONL on stdin/stdout. There is no forked agent loop. The app is a client, plus
the two things a client has to own:

- **The gate** (`tools/guard.js`, loaded as a pi extension). It blocks paths outside the
  folders you granted, asks before anything destructive, and copies what it touched so
  `put_it_back` can restore it. This is policy, not a sandbox, because the shell runs as the
  same uid. That is why it is paired with undo rather than trusted on its own.
- **The UI.** Transcript, one input, three dots. Tool calls, thinking, retries and token
  counts are dropped in `Protocol.decode`, so the plumbing cannot leak into the
  conversation even by accident.

## Packaging

Everything is frozen at build time; the repository holds no binaries.

| piece | lives in | why |
|---|---|---|
| `node`, python's launcher | `jniLibs` | `nativeLibraryDir` is the only place exec is allowed on targetSdk 35 |
| pi's bundle, the interpreter, stdlib, ca roots | `runtime.zip` asset | data: read and `dlopen`ed, never executed |
| the rest | files | `tools/fetch-runtime.sh` fetches it, pinned by sha256 |

`./tools/fetch-runtime.sh` downloads the Termux packages and pi's npm tarball into
`runtime/`, which is gitignored. The app unpacks one zip on first launch and after each
update into `filesDir`, then symlinks `usr/bin/{node,python3}` back into `jniLibs`. That is
why exec through a symlink works where a copied binary would not.

## Run it

```bash
./tools/fetch-runtime.sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Grant All-files access, pick folders, then set your key in Settings → "API key and model".

Same checks locally and in CI: `./gradlew spotlessCheck :app:testDebugUnitTest
:app:lintDebug :app:assembleDebug`, plus `node --test "tools/*.test.js"`.

## Where it is rough

Switching conversations restarts the engine on that session's file and draws the transcript
from the JSONL, because `switch_session` never answers on this engine. Parallel chats and
notifications exist but are new. The job ledger for resuming a killed task, the media tools,
and undo-cache settings are still to come. [LATER.md](LATER.md) has the details.
