# Third party

The app itself is MIT. It runs other people's software, and this file is where that is
acknowledged. None of it is in this repository: `tools/fetch-runtime.sh` fetches the Termux
packages current at build time, and the APK distributes them.

| what | licence | from |
|---|---|---|
| pi (the engine) | MIT | npm, `@earendil-works/pi-coding-agent` |
| Node.js | MIT | Termux packages |
| Python | PSF-2.0 | Termux packages |
| busybox | GPL-2.0 | Termux packages |
| ffmpeg | GPL-2.0-or-later, as Termux builds it | Termux packages |
| openssl, zlib, readline, ncurses, libicu | OpenSSL, zlib, GPL-3.0, MIT-like, Unicode | Termux packages |
| yt-dlp and other pip packages | per package, mostly Unlicense or MIT | PyPI, installed by the user |

## What that means in practice

The GPL parts are **separate executables**, run as subprocesses. The app does not link against
them, so this is aggregation rather than a derivative work, and their licence does not reach
the app's own code.

Distributing those binaries does carry obligations: whoever ships an APK must be able to
furnish the corresponding source for the GPL components. Termux publishes both the binaries
and the source of its packages, and `tools/fetch-runtime.sh` names the exact versions, which
is what makes that possible. If you build and distribute an APK, you are the one who has to
honour it.

## Source offer

Every GPL component above is an unmodified Termux package, at the version recorded in
`usr/versions.txt` inside the APK. That is the offer: the corresponding source is the Termux
package repository, and the exact recipes are those versions. Release notes should repeat this rather than
relying on someone finding this file.

None of this is legal advice.
