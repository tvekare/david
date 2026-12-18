#!/usr/bin/env bash
#
# Fetches the frozen runtime into runtime/ so it never lives in git.
#
# Versions are resolved from the index Termux publishes, and every download is checked against
# the hash that index gives. That keeps the toolkit current by design; what was used is written
# into usr/versions.txt so a build can always be identified afterwards.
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
# The runtime tracks what Termux publishes now, on purpose: this is a toolkit, and shipping
# a Node from two years ago because it was convenient would be worse than rebuilding. Each
# build records the versions it used in usr/versions.txt, and that file travels inside the
# APK. Fetching the index each time costs one request and removes every stale pin.
NODE_PKGS=(nodejs libc++ openssl c-ares libicu libsqlite zlib libffi)
PY_PKGS=(python python-pip gdbm libandroid-posix-semaphore libandroid-support libbz2 libcrypt libexpat liblzma ncurses ncurses-ui-libs readline zstd)
INDEX_URL="$POOL/dists/stable/main/binary-aarch64/Packages.gz"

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
# versions from its pool, so the fetch below stops working the day it does. Set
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
need gzip

fetch() {
  local url=$1 dest=$2 sha=$3
  curl -fsSL -o "$dest" "$url"
  local got
  got=$(sha256sum "$dest" | cut -d' ' -f1)
  [ "$got" = "$sha" ] || { echo "sha256 mismatch for $url" >&2; echo " expected $sha" >&2; echo " got      $got" >&2; exit 1; }
}

echo "index"
fetch_index() {
  curl -fsSL "$INDEX_URL" | gzip -dc > "$OUT/tmp/Packages"
  [ -s "$OUT/tmp/Packages" ] || { echo "empty package index" >&2; exit 1; }
}
fetch_index

# name -> "path|sha256|version" from the index Termux publishes today.
resolve() {
  awk -v want="$1" '
    BEGIN { RS = ""; FS = "\n" }
    {
      pkg = ""; ver = ""; file = ""; sha = ""
      for (i = 1; i <= NF; i++) {
        if ($i ~ /^Package: /) pkg = substr($i, 10)
        else if ($i ~ /^Version: /) ver = substr($i, 10)
        else if ($i ~ /^Filename: /) file = substr($i, 11)
        else if ($i ~ /^SHA256: /) sha = substr($i, 9)
      }
      if (pkg == want) { print file "|" sha "|" ver; exit }
    }' "$OUT/tmp/Packages"
}

VERSIONS=()
for name in "${NODE_PKGS[@]}" "${PY_PKGS[@]}"; do
  row=$(resolve "$name")
  [ -n "$row" ] || { echo "Termux no longer lists $name; the index changed shape" >&2; exit 1; }
  IFS='|' read -r path sha ver <<<"$row"
  echo "fetch $name $ver"
  fetch "$POOL/$path" "$OUT/tmp/$name.deb" "$sha"
  VERSIONS+=("$name $ver")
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
{
  echo "fetched $(date -u +%Y-%m-%dT%H:%M:%SZ) from Termux stable, aarch64"
  for row in "${VERSIONS[@]}"; do echo "$row"; done
} > "$OUT/assets/usr/versions.txt"
cp "$OUT/assets/usr/versions.txt" "$OUT/versions.txt"

( cd "$OUT/assets" && rm -f runtime.zip && zip -qr -6 runtime.zip usr pi ext && rm -rf usr pi ext )

echo
echo "runtime ready:"
du -sh "$OUT/assets" "$OUT/jniLibs"
