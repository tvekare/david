# Later

Things that were decided in conversation and are not built yet. Ordered by how much
they change the app, not by effort.

## Skills in settings

Skills are pi's own concept (`SKILL.md` in a directory), already discovered by the
runtime. The app's job is to make them inspectable without becoming a code editor.

- A settings screen lists installed skills: name, one line, where it came from.
- You can **import** one (from a URL or a pasted file) and **read** its text.
- You **cannot edit** one. Editing a skill is the agent's job, not the settings screen's.
- The agent may **volunteer** a skill when a request keeps repeating, and must explain
  what a skill is before creating one — in one or two sentences, no jargon.
- Importing a skill is installing someone else's instructions, which is a trust decision.
  Say so plainly at the moment of import, once, without a wall of text.

## Media generation

OpenRouter serves image, and this machine's setup also does music and video. There is
already a `media-generation.ts` extension in this user's `~/.pi` — with jiti now shipped,
porting that shape into `extensions/` is cheaper than writing new tools.

- One key field. Detect the provider rather than asking: `sk-or-v1-` is OpenRouter,
  `sk-ant-` Anthropic, `sk-proj-`/`sk-` OpenAI, and confirm with a cheap authenticated
  call rather than trusting the prefix alone.
- Media tools exist only when the detected provider offers them. If someone asks for an
  image with a non-OpenRouter key, say so in one sentence — never a dead button.
- Generated media is a file like any other: it lands in a granted root, and the same
  gate and undo apply.

## Archives

- **zip / tar / 7z-read**: free today. Python's `zipfile`, `tarfile`, `lzma` and `bz2`
  are already in the shipped stdlib, so "unzip this" works with no new bytes.
- **rar**: proprietary. Decompression needs `unrar` (or `7z` with the rar module) as a
  tool pack, gated like everything else. Do not bundle it silently; say where it came from.

## Sizes and packaging

- The APK is ~97 MB: 49 MB of `jniLibs` plus a 31 MB `runtime.zip`. `runtime.zip` is
  already compressed, so it should be stored, not re-deflated (`noCompress`), and node
  built with `--with-intl=none` would drop ~33 MB of ICU.
- Consider arm64 only for release. It already is; keep it that way until someone asks.

## Undo cache settings

Three numbers (1 GB / 20 entries / 14 days) and a "clear now" button. Deliberately not
built until the undo store has been used in anger once.
