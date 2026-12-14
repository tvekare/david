# david

A chat app on the phone that can actually touch the phone. This repo is the **M0 spike**:
prove that pi runs as an RPC subprocess on device and that tokens stream into Compose.

There is no harness rewrite. pi *is* the engine:

```
pi --mode rpc  ←  JSONL over stdin/stdout  ←  Kotlin client  ←  Compose M3
```

See [PROTOCOL.md](PROTOCOL.md) — the records we use, the ones we drop, and what was
verified by experiment rather than read off the docs.

## What is deliberately not here

No DI, no multi-module graph, no settings screen, no tool chips, no activity log, no
progress bars. One module, one screen: transcript, one input, three dots while thinking.
Anything the user should not see is discarded in `Agent.decode`.

## How the runtime is packaged

Everything is frozen at build time — no `apt`, no downloads, no self-updater.

| piece | lives in | why |
|---|---|---|
| `node` | `jniLibs/arm64-v8a/libnode.so` | `nativeLibraryDir` is the only place exec is still allowed |
| node's shared libs | `assets/usr/lib/` | loaded via `LD_LIBRARY_PATH` — that is `dlopen`, not `execve` |
| pi's bundle | `assets/pi/` | read by node; includes `package.json` with `"type":"module"` |
| CA roots | `assets/usr/ca.pem` | node TLS in a sandbox with no system certs |

`Bootstrap` copies the assets into `filesDir` on first launch (and after each app update),
off the main thread. That is why `targetSdk = 35` works: nothing is executed from a
writable directory.

If `libnode.so` cannot be executed from `nativeLibraryDir` on some device, the fallback
is `targetSdk = 28` with node pushed into `filesDir` — one build flag and one path, which
is why `Agent` checks both locations.

## Run it

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Credentials — the one thing not baked in:

```bash
cat > opts.json <<'JSON'
{ "apiKey": "…", "model": "anthropic/claude-sonnet-4.5" }
JSON
adb shell run-as dev.david mkdir -p files
adb exec-out run-as dev.david sh -c 'cat > files/opts.json' < opts.json
```

Then launch and ask something that needs a file.

## Verified, and not

Verified here: the bundle's module resolution, chunk completeness, the exact argv the app
passes, the persona prompt, streaming, and `agent_settled` — by running the same assets
under a Linux node against a real model. Also verified inside the APK: `targetSdk 35`,
`extractNativeLibs=true`, `libnode.so` byte-identical to Termux's, all libs and assets
present, and a valid debug signature.

Not verified: this app has never been launched. `execve` of `libnode.so` from
`nativeLibraryDir`, the asset copy on a real device, and Material You rendering are all
device-side unknowns.

## Next, in order

1. Tighten the persona prompt — it currently offers "reminders" it cannot do.
2. The approval extension: `tool_call` → `confirm` for paths outside granted roots.
3. SAF roots + `git init` for undo.
4. Python, busybox and ffmpeg as a second assets bundle.
