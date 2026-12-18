#!/usr/bin/env bash
#
# Fetches the frozen runtime into runtime/ so it never lives in git.
#
# Everything is pinned by version and sha256. Bump a row deliberately: a silent
# update to a binary that gets executed on someone's phone is the whole risk.
#
set -euo pipefail
cd "$(dirname "$0")/.."

POOL="https://packages.termux.dev/apt/termux-main"
NPM="https://registry.npmjs.org/@earendil-works/pi-coding-agent/-/pi-coding-agent-1.8.0.tgz"
PI_SHA="32b0ba6dc151a4ca3ef46384e7a62835df5a785f74f81ba0cf11d7be2a5db6bc"
# pi loads every extension through jiti (docs/extensions.md), even plain .js, and its
# version is pinned by pi's own package.json. Without this, no extension can load.
JITI_URL="https://registry.npmjs.org/jiti/-/jiti-2.7.0.tgz"
JITI_SHA="8dd0d365fb49c0e7cc42d6a00df6fb2da9056fc24492094346fc34ecdbcf28ca"

# name|path|sha256 — versions are in the filenames on purpose.
DEBS=(
  "nodejs|pool/main/n/nodejs/nodejs_26.15.0-1_aarch64.deb|c4ed13b900268d643516456a2ee1b91d7b61963a0027f9de61a94d356c7b98da"
  "libc++|pool/main/libc/libc++/libc++_30_aarch64.deb|53d0b84a7ba7459024257cb94d5b136fe13ef858567f65a8064b35950799f2ca"
  "openssl|pool/main/o/openssl/openssl_1:4.1.1_aarch64.deb|7fc9cc8ce4e8212cabb70d782dbfdebffab1a42a5f9aee15b706be19e51a5368"
  "c-ares|pool/main/c/c-ares/c-ares_1.34.9_aarch64.deb|623d84855e176f3f2a415d24c0e1d2f529356f4b5439bb3313e6d7ff0da4585c"
  "libicu|pool/main/libi/libicu/libicu_79.1_aarch64.deb|83c980a010e957738e3567127801d66a1b9bd7e404a4fda98788048ee57d606c"
  "libsqlite|pool/main/libs/libsqlite/libsqlite_3.55.0_aarch64.deb|0c8374c392f60b43eb61437dae1b30d1a45807960a6b80f356a398b6b722ea3a"
  "zlib|pool/main/z/zlib/zlib_1.4_aarch64.deb|e3027565ae50bcd8ba5113c988b589754ae192c9cc3e6afbe3e4ed7c06b2598e"
  "libffi|pool/main/libf/libffi/libffi_3.8.3_aarch64.deb|b02d4d1ce52c70c621f2c550d4b79b465b5ab4b89a0f29719657ccef946de73b"
)

# ---------------------------------------------------------------- python
#
# python3.14 is a 4.6 KB launcher linked against libpython3.14.so. Only that launcher
# has to be executable (it goes to jniLibs); the interpreter, the stdlib and every
# extension module are data, loaded by dlopen. PYTHONHOME points at usr/ so the
# stdlib is found in filesDir rather than beside the launcher.
PY_DEBS=(
  "python|pool/main/p/python/python_3.14.10-3_aarch64.deb|ecf63afa6691dd41f7438caa6ca1aea3ec1e45b385c22ef8c2f8d54a074300b8"
  "python-pip|pool/main/p/python-pip/python-pip_26.3.1_all.deb|40eeca91859b0ebf3ba7d578f1c78fb8439d03d0238eeeb3b9a7a98c672c3a46"
  "gdbm|pool/main/g/gdbm/gdbm_1.26-1_aarch64.deb|c378de833aae3cf41f3028491ea11836479d9833ab653edc27d0c0e0e691d5c5"
  "libandroid-posix-semaphore|pool/main/liba/libandroid-posix-semaphore/libandroid-posix-semaphore_0.1-4_aarch64.deb|0efa8677a0166315ba4e685863712eba0ca0a1732827492f38226e2723730c7a"
  "libandroid-support|pool/main/liba/libandroid-support/libandroid-support_29-1_aarch64.deb|f2f145d6135ad4843ac9670153be3e3944dc1e6f1736d46d2306c28f2b86f517"
  "libbz2|pool/main/libb/libbz2/libbz2_1.0.8-8_aarch64.deb|4335d7f060650b0aabef545d1334c2f9f280223d5962e13c24a00ec934b794ba"
  "libcrypt|pool/main/libc/libcrypt/libcrypt_0.2-7_aarch64.deb|7b682171428cf10544313500367f918a02234b1647150db4358846640f1c1e0c"
  "libexpat|pool/main/libe/libexpat/libexpat_2.11.0_aarch64.deb|ac744cb7cd047997da4410ca11d356ca9c952aa474b14a0032414d5677e0fbf1"
  "liblzma|pool/main/libl/liblzma/liblzma_5.8.5_aarch64.deb|941f2d822b81dd649ff921d14c024f7823ae55d9ddb085292634a9eb430b0de7"
  "ncurses|pool/main/n/ncurses/ncurses_6.6.20260307+really6.5.20250830_aarch64.deb|f44bbfdc3d42ec0217bffa978309390e59cea5a48a9a83226d4a496c42ad0b99"
  "ncurses-ui-libs|pool/main/n/ncurses-ui-libs/ncurses-ui-libs_6.6.20260307+really6.5.20250830_aarch64.deb|7393f369009be189b3d4ec1f9b16ebd57621d6a1b22949ae07685573950d1f37"
  "readline|pool/main/r/readline/readline_8.3.6_aarch64.deb|616cc73009bc0223f61caed8dd09455714455aa5ea5e180126e2f69c4c775136"
  "zstd|pool/main/z/zstd/zstd_1.6.0_aarch64.deb|c487af7d68664585cc5187330acc7a7a054614cb742fcbb1d8a62e214bb3368a"
)

# Closure of python3.14 plus every lib-dynload/*.so, resolved against the packages above.
PY_LIBS=(
  libandroid-posix-semaphore.so libandroid-support.so libbz2.so.1.0 libcrypto.so.4
  libexpat.so.1 libffi.so libgdbm.so libgdbm_compat.so liblzma.so.5 libncursesw.so.6
  libpanelw.so.6 libpython3.14.so libreadline.so.8 libsqlite3.so libssl.so.4
  libz.so.1 libzstd.so.1
)

# Direct NEEDED entries of node, plus their transitive needs. Derived, not guessed:
# verify with readelf -d on libnode.so if this ever changes.
LIBS=(
  libz.so.1 libcares.so libsqlite3.so libffi.so libcrypto.so.4 libssl.so.4
  libicui18n.so.79 libicuuc.so.79 libicudata.so.79 libc++_shared.so
)

OUT=runtime

# A prepared runtime can be used instead of rebuilding one. Termux deletes old package
# versions from its pool, so the pinned fetch below stops working the day it does; the
# app depended on those exact bytes, so the bytes are what gets pinned. Set
# DAVID_RUNTIME_BUNDLE to a tar of assets/ and jniLibs/ and DAVID_RUNTIME_SHA to its
# checksum, and this script only verifies and unpacks.
if [ -n "${DAVID_RUNTIME_BUNDLE:-}" ]; then
  : "${DAVID_RUNTIME_SHA:?DAVID_RUNTIME_SHA must accompany DAVID_RUNTIME_BUNDLE}"
  work=$(mktemp -d)
  trap 'rm -rf "$work"' EXIT
  curl -fsSL -o "$work/runtime.tar" "$DAVID_RUNTIME_BUNDLE"
  echo "$DAVID_RUNTIME_SHA  $work/runtime.tar" | sha256sum -c -
  rm -rf "$OUT"
  mkdir -p "$OUT"
  tar -xf "$work/runtime.tar" -C "$OUT"
  echo "runtime unpacked from $DAVID_RUNTIME_BUNDLE"
  exit 0
fi
PREFIX=data/data/com.termux/files/usr
export TMPDIR="$PWD/$OUT/tmp"

rm -rf "$OUT"
mkdir -p "$OUT/tmp/prefix" "$OUT/assets/usr/lib" "$OUT/assets/pi" "$OUT/jniLibs/arm64-v8a"

need() { command -v "$1" >/dev/null || { echo "missing tool: $1" >&2; exit 1; }; }
need curl
need ar
need tar
need zip

fetch() {
  local url=$1 dest=$2 sha=$3
  curl -fsSL -o "$dest" "$url"
  local got
  got=$(sha256sum "$dest" | cut -d' ' -f1)
  [ "$got" = "$sha" ] || { echo "sha256 mismatch for $url" >&2; echo " expected $sha" >&2; echo " got      $got" >&2; exit 1; }
}

for row in "${DEBS[@]}" "${PY_DEBS[@]}"; do
  IFS='|' read -r name path sha <<<"$row"
  echo "fetch $name"
  fetch "$POOL/$path" "$OUT/tmp/$name.deb" "$sha"
  member=$(ar t "$OUT/tmp/$name.deb" | grep '^data\.tar')
  case "$member" in
    *.xz) ar p "$OUT/tmp/$name.deb" "$member" | tar -xJ --warning=no-timestamp -C "$OUT/tmp/prefix" ;;
    *.zst) ar p "$OUT/tmp/$name.deb" "$member" | zstd -dc | tar -x --warning=no-timestamp -C "$OUT/tmp/prefix" ;;
    *.gz) ar p "$OUT/tmp/$name.deb" "$member" | tar -xz --warning=no-timestamp -C "$OUT/tmp/prefix" ;;
    *) ar p "$OUT/tmp/$name.deb" "$member" | tar -x --warning=no-timestamp -C "$OUT/tmp/prefix" ;;
  esac
done

echo "fetch pi"
fetch "$NPM" "$OUT/tmp/pi.tgz" "$PI_SHA"
mkdir -p "$OUT/tmp/pi"
tar -xzf "$OUT/tmp/pi.tgz" -C "$OUT/tmp/pi"

echo "fetch jiti"
fetch "$JITI_URL" "$OUT/tmp/jiti.tgz" "$JITI_SHA"
mkdir -p "$OUT/tmp/jiti"
tar -xzf "$OUT/tmp/jiti.tgz" -C "$OUT/tmp/jiti"
mkdir -p "$OUT/assets/pi/node_modules"
cp -r "$OUT/tmp/jiti/package" "$OUT/assets/pi/node_modules/jiti"

cp "$OUT/tmp/prefix/$PREFIX/bin/node" "$OUT/jniLibs/arm64-v8a/libnode.so"
chmod 0755 "$OUT/jniLibs/arm64-v8a/libnode.so"
for lib in "${LIBS[@]}"; do
  cp -L "$OUT/tmp/prefix/$PREFIX/lib/$lib" "$OUT/assets/usr/lib/$lib"
done

cp "$OUT/tmp/prefix/$PREFIX/bin/python3.14" "$OUT/jniLibs/arm64-v8a/libpython3.so"
chmod 0755 "$OUT/jniLibs/arm64-v8a/libpython3.so"
for lib in "${PY_LIBS[@]}"; do
  cp -L "$OUT/tmp/prefix/$PREFIX/lib/$lib" "$OUT/assets/usr/lib/$lib"
done
cp -r "$OUT/tmp/prefix/$PREFIX/lib/python3.14" "$OUT/assets/usr/lib/python3.14"
# pyc files are pointless for us and cost 20 MB of APK
find "$OUT/assets/usr/lib/python3.14" -name "__pycache__" -type d -prune -exec rm -rf {} +
cp -r "$OUT/tmp/pi/package/dist/bundle/." "$OUT/assets/pi/"
# without this node parses the bundle as CommonJS and dies on its first import
printf '{\n  "name": "pi",\n  "type": "module"\n}\n' > "$OUT/assets/pi/package.json"

cp tools/openssl.cnf "$OUT/assets/usr/openssl.cnf"

# Our own code, not a pinned download: the tool-call gate pi loads at start.
mkdir -p "$OUT/assets/ext"
cp tools/guard.js "$OUT/assets/ext/guard.js"
cp tools/media.js "$OUT/assets/ext/media.js"
cp tools/jobs.js "$OUT/assets/ext/jobs.js"
cp tools/open.js "$OUT/assets/ext/open.js"
cp tools/poll-video.js "$OUT/assets/ext/poll-video.js"

# Trust store: prefer the host's, else fall back to curl's bundle. Not hash-pinned
# on purpose — a stale CA bundle is a failure, not a security property.
for ca in /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/ca-bundle.crt; do
  [ -f "$ca" ] && { cp "$ca" "$OUT/assets/usr/ca.pem"; break; }
done
if [ ! -f "$OUT/assets/usr/ca.pem" ]; then
  curl -fsSL -o "$OUT/assets/usr/ca.pem" https://curl.se/ca/cacert.pem
fi

# fail confusingly at runtime, so point pip's trust store at ours and drop the rest.
find "$OUT/assets" -xtype l | while read -r link; do
  case "$link" in
    */certifi/cacert.pem)
      rm -f "$link"
      cp "$OUT/assets/usr/ca.pem" "$link"
      ;;
    *) rm -f "$link" ;;
  esac
done

rm -rf "$OUT/tmp"

# One archive instead of a directory walk: AssetManager.list() silently skipped whole
# subtrees (539 of 1209 files, with no error), and a single stream cannot lie. Built last,
# so every fix above is already in the tree.
( cd "$OUT/assets" && rm -f runtime.zip && zip -qr -6 runtime.zip usr pi ext && rm -rf usr pi ext )

echo
echo "runtime ready:"
du -sh "$OUT/assets" "$OUT/jniLibs"
