# david

A chat app on the phone that can actually touch the phone. This repo is the **M0 spike**:
prove that pi runs as an RPC subprocess on device and that tokens stream into Compose.

There is no harness rewrite. pi *is* the engine:

```
pi --mode rpc --no-session  ←  JSONL over stdin/stdout  ←  Kotlin client  ←  Compose
```

See [PROTOCOL.md](PROTOCOL.md) for the records we use and the ones we deliberately drop.

## What is deliberately not here

No DI, no multi-module graph, no settings screen, no tool chips, no activity log, no
progress bars. One module, one screen: transcript, one input, three dots while thinking.
Anything the user should not see is discarded in `Agent.decode`.

## Run the spike

**1. Build.** Needs Android Studio (or an SDK + JDK) and a device or emulator.

```bash
./gradlew :app:installDebug
```

`targetSdk = 28` is deliberate — it is what allows exec'ing `node` out of `filesDir`.
Do not bump it without redoing the runtime layout.

**2. Put a runtime in place.** The app looks for:

```
/data/data/dev.david/files/usr/bin/node        (executable)
/data/data/dev.david/files/usr/lib/*.so        (LD_LIBRARY_PATH)
/data/data/dev.david/files/pi/dist/bundle/cli.js
```

Take the aarch64 `node` and libs from Termux's `nodejs` package (`ar x`, then
`tar xf data.tar.xz`), and the pi bundle from `npm pack @earendil-works/pi-coding-agent`.
`run-as` cannot read `/data/local/tmp`, so pipe through stdin:

```bash
adb shell run-as dev.david mkdir -p files/usr/bin files/usr/lib files/pi/dist
adb exec-out run-as dev.david sh -c 'cat > files/usr/bin/node' < ./node
adb shell run-as dev.david chmod 755 files/usr/bin/node
for f in ./*.so; do
  adb exec-out run-as dev.david sh -c "cat > files/usr/lib/$f" < "$f"
done
tar cf - -C /path/to/pi/dist . | adb exec-out run-as dev.david tar xf - -C files/pi/dist
```

**3. Credentials.** `files/opts.json`:

```json
{ "apiKey": "…", "model": "anthropic/claude-sonnet-4.5" }
```

**4. Launch and type.** Ask something that needs a file, e.g. *"what's in my Downloads?"*.
Watch tokens arrive.

## What M0 proves, and what it does not

Proves: the process stays alive, framing is correct, streaming works, the system prompt
produces an assistant rather than a CI runner.

Does not prove: anything about the shipped bootstrap (this spike uses a hand-pushed
prefix), file access (no SAF roots yet), or approvals (the extension does not exist yet).

## Next, in order

1. Bubble the confirmed facts of a change into the permission sentence rather than
   letting the model invent them.
2. The approval extension: `tool_call` → `confirm` for paths outside granted roots.
3. SAF roots + `git init` for undo.
4. Bootstrap extraction, so step 2 above stops being manual.
