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

# Direct NEEDED entries of node, plus their transitive needs. Derived, not guessed:
# verify with readelf -d on libnode.so if this ever changes.
LIBS=(
  libz.so.1 libcares.so libsqlite3.so libffi.so libcrypto.so.4 libssl.so.4
  libicui18n.so.79 libicuuc.so.79 libicudata.so.79 libc++_shared.so
)

OUT=runtime
PREFIX=data/data/com.termux/files/usr
export TMPDIR="$PWD/$OUT/tmp"

rm -rf "$OUT"
mkdir -p "$OUT/tmp/prefix" "$OUT/assets/usr/lib" "$OUT/assets/pi" "$OUT/jniLibs/arm64-v8a"

need() { command -v "$1" >/dev/null || { echo "missing tool: $1" >&2; exit 1; }; }
need curl
need ar
need tar

fetch() {
  local url=$1 dest=$2 sha=$3
  curl -fsSL -o "$dest" "$url"
  local got
  got=$(sha256sum "$dest" | cut -d' ' -f1)
  [ "$got" = "$sha" ] || { echo "sha256 mismatch for $url" >&2; echo " expected $sha" >&2; echo " got      $got" >&2; exit 1; }
}

for row in "${DEBS[@]}"; do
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
cp -r "$OUT/tmp/pi/package/dist/bundle/." "$OUT/assets/pi/"
# without this node parses the bundle as CommonJS and dies on its first import
printf '{\n  "name": "pi",\n  "type": "module"\n}\n' > "$OUT/assets/pi/package.json"

cp tools/openssl.cnf "$OUT/assets/usr/openssl.cnf"

# Our own code, not a pinned download: the tool-call gate pi loads at start.
mkdir -p "$OUT/assets/ext"
cp tools/guard.js "$OUT/assets/ext/guard.js"

# Trust store: prefer the host's, else fall back to curl's bundle. Not hash-pinned
# on purpose — a stale CA bundle is a failure, not a security property.
for ca in /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/ca-bundle.crt; do
  [ -f "$ca" ] && { cp "$ca" "$OUT/assets/usr/ca.pem"; break; }
done
if [ ! -f "$OUT/assets/usr/ca.pem" ]; then
  curl -fsSL -o "$OUT/assets/usr/ca.pem" https://curl.se/ca/cacert.pem
fi

rm -rf "$OUT/tmp"
echo
echo "runtime ready:"
du -sh "$OUT/assets" "$OUT/jniLibs"
