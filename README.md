# david

### A zero setup AI chat app with a full toolchain and skills built in

<p align="center">
  <img src="docs/screenshot.png" width="260" alt="a conversation where david turns Moby-Dick into a single page, with every word linked to Wiktionary">
  <img src="docs/settings.png" width="260" alt="the settings page: API key and model, folders, notify me when done, show david when I select text, runtime versions, skills">
  <img src="docs/models.png" width="260" alt="choosing an OpenRouter model, with the media models for images, speech, music and video below">
</p>

The gap this is intended to fill is between AI chat apps that can't really do anything, that can't
open your files, perform operations on them, or even search the web, and full agentic developer
setups that can do all that stuff, but are annoying to install and awkward to use for everyday tasks.

david sits between them. You connect a provider with an API key, and that is the whole setup. What
you get is a chat that has the toolchain of a serious agent underneath, and can fetch extra tools
when a job needs them, so it can stand in for a lot of small specialised apps: compressing and
unpacking, converting media, handling documents, working through batches of files.

With great power comes great responsibility. This hands an agent real power over your phone: it can
delete, overwrite and run commands anywhere inside the folders you have granted it. Before anything that would change files for good, it offers to keep a copy. Undo works only if you
said yes, and there is no guarantee either way, so read what it is asking before you agree.

## Install

Download the APK from [Releases](https://github.com/tvekare/david/releases) and install it. Android
11 or later, arm64. There is no Play Store listing, and no account: the only thing it asks you for is
your provider key.

The APK is about 74 MB because the whole toolchain ships inside it. Nothing is downloaded on first
run.

## What it is for

- **Convert media.** Video to audio, audio to another format, a folder of images resized for
  sending. The conversion tools are already there.
- **Download media.** Give it a link from a video site and it fetches the file, rather than handing
  you a wall of command-line options. Subject to the restrictions of the selected model, of course.
- **Compress and unpack.** Zip, tar, gzip. "Unpack everything in Downloads", and so on.
- **Documents.** Read a .docx, edit or translate one, pull the tables out of a PDF, merge two PDFs, turn a
  document into plain text.
- **Batch work.** Rename photos by date, convert every file in a folder, work through twenty
  archives in one go.
- **Several chats at once.** Leave a long job running and start another conversation. The first
  carries on, and tells you when it lands. If Android kills a batch job while the app is closed, it
  resumes from where it stopped rather than beginning again.
- **Find and tidy.** What is eating my storage, which files are duplicates, where did that download
  go.
- **Open links and other apps.** Hand a web address, mail address or phone number to the app
  that handles it, or a link an installed app understands, once you have allowed that app.
- **Send or open a file in another app.** Share one file, read-only, with whatever app you name: a
  PDF to your mail, a voice note to a chat, a photo to a printer. Or open it in the app that reads
  that kind of file, with the same one-file grant.
- **Generate media.** Images, video, speech and music, if your key is from OpenRouter.
- **Skills.** When you ask for the same kind of job again, the app can write it down as a skill and
  reuse it. You can read the skills you have, and import existing ones.

## How it works

The engine is [pi](https://github.com/earendil-works/pi), unmodified, running as an RPC subprocess:
JSONL on stdin/stdout, described in [docs/PROTOCOL.md](docs/PROTOCOL.md). There is no forked agent loop. The app is a client, plus the two things a
client has to own:

- **The gate** (`tools/guard.js`, loaded as a pi extension). It blocks paths outside the folders you
  granted, asks before anything destructive, and copies what it touched so `put_it_back` can restore
  it. This is policy, not a sandbox, because the shell runs as the same uid. That is why it is
  paired with undo rather than trusted on its own.
- **The UI.** Transcript, one input, three dots. Tool calls, thinking, retries and token counts are
  dropped in `Protocol.decode`, so the plumbing cannot leak into the conversation by accident.

## Packaging

The repository holds no binaries. The runtime is fetched at build time from the Termux packages
current at that moment, deliberately: this is a toolkit, and shipping a Node that is two years old
so a lockfile can stay unchanged would be the wrong trade. Every build records which versions it
used in `usr/versions.txt`, inside the APK, and Settings shows that line. Release notes carry the
same list.

| piece | lives in | why |
|---|---|---|
| `node`, python's launcher | `jniLibs` | `nativeLibraryDir` is the only place exec is allowed on targetSdk 35 |
| pi's bundle, the interpreter, stdlib, ca roots | `runtime.zip` asset | data: read and `dlopen`ed, never executed |
| the rest | files | `tools/fetch-runtime.sh` fetches current Termux packages, hashes checked |

`./tools/fetch-runtime.sh` downloads the Termux packages and pi's npm tarball into `runtime/`, which
is gitignored. The app unpacks one zip on first launch and after each update into `filesDir`, then
symlinks `usr/bin/{node,python3}` back into `jniLibs`.

## Licence

MIT for this app. The APK also distributes other people's software, which is named in
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

## Run it

```bash
./tools/fetch-runtime.sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Grant All-files access, pick folders, then enter your key in Settings. Same checks locally and in
CI: `./gradlew spotlessCheck :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`, plus `node
--test "tools/*.test.js"`.
