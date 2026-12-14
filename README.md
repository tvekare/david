# david

A chat app that can actually do the thing you asked for, on the phone you are holding.
Not a chat box that apologises and suggests you try a computer: it has a real shell, a
real Python, and real access to the folders you grant it, so "convert these to mp3",
"unzip that", "rename these photos by date", "edit this .docx", "grab that video",
"pull the tables out of this PDF" are requests rather than wishes. Paste an API key, pick
your folders, and talk to it — there is nothing else to set up. And at the top of what it
can do: **generate images, video and audio** if your key is from OpenRouter, which is
the one provider that serves all three.

Two rules shape everything else. It can only touch the folders you tick, and anything it
is about to destroy is copied first so "put it back" means what it says. The transcript
stays quiet — no tool chips, no command lines, no progress bars — because you asked for
an assistant, not a terminal with rounded corners. Long jobs keep running while you use
the app, and if the phone kills one, it resumes from where it stopped rather than making
you start again.

## How it works

The engine is [pi](https://github.com/earendil-works/pi), unmodified, running as an RPC
subprocess: JSONL on stdin/stdout. There is no forked agent loop. The app is a client,
plus the two things a client must own:

- **The gate** (`tools/guard.js`, loaded as a pi extension). Blocks paths outside the
  granted folders, asks before anything destructive, and snapshots what it touched so
  `put_it_back` can undo it. Policy, not a sandbox — the shell runs as the same uid — so
  the gate is paired with undo rather than trusted alone.
- **The UI.** Transcript, one input, three dots. Tool calls, thinking, retries and token
  counts are dropped in `Protocol.decode`, so the plumbing cannot leak into the
  conversation even by accident.

## Packaging

Everything is frozen at build time; the repo holds no binaries.

| piece | lives in | why |
|---|---|---|
| `node`, python's launcher | `jniLibs` | `nativeLibraryDir` is the only place exec is allowed on targetSdk 35 |
| pi's bundle, the interpreter, stdlib, ca roots | `runtime.zip` asset | data: read and `dlopen`ed, never executed |
| everything else | files | `tools/fetch-runtime.sh` fetches it, pinned by sha256 |

`./tools/fetch-runtime.sh` downloads the Termux packages and pi's npm tarball into
`runtime/`, which is gitignored. The app unpacks one zip on first launch (and after each
update) into `filesDir`, and symlinks `usr/bin/{node,python3}` back into `jniLibs`, which
is why exec-through-symlink works where a copied binary would not.

## Run it

```bash
./tools/fetch-runtime.sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then grant All-files access, pick folders, and put a key in place (there is no key entry
screen yet):

```bash
cat > opts.json <<'JSON'
{ "apiKey": "…", "model": "anthropic/claude-sonnet-4.5" }
JSON
adb shell run-as dev.david mkdir -p files
adb exec-out run-as dev.david sh -c 'cat > files/opts.json' < opts.json
```

Same check locally and in CI: `./gradlew spotlessCheck :app:testDebugUnitTest
:app:lintDebug :app:assembleDebug`, plus `node --test "tools/*.test.js"`.

## Known gaps

Switching conversations restarts the engine on that session's file and draws the
transcript from the JSONL, because `switch_session` never answers on this engine. Parallel
chats (a runner per conversation, dots in the drawer, notifications when a background
answer lands) are designed but not built. Media generation needs the OpenRouter-only
tools wired into the guard's allowlist. See [LATER.md](LATER.md).
