import assert from "node:assert/strict";
import test from "node:test";

import { absolutePathsIn, check, inside, parseRoots } from "./guard.js";

const ROOTS = ["/storage/emulated/0/Pictures"];

test("roots reject empty and relative entries and lose trailing slashes", () => {
	assert.deepEqual(parseRoots(""), []);
	assert.deepEqual(parseRoots("/storage/emulated/0/Pictures/"), ["/storage/emulated/0/Pictures"]);
	assert.deepEqual(parseRoots("relative/path"), []);
});

test("inside is a segment boundary, not a prefix match", () => {
	assert.ok(inside("/storage/emulated/0/Pictures/a.jpg", ROOTS));
	assert.ok(inside("/storage/emulated/0/Pictures", ROOTS));
	assert.ok(!inside("/storage/emulated/0/PicturesOfSomeoneElse/a.jpg", ROOTS));
});

test("reads inside a root are allowed", () => {
	assert.equal(check("read", { path: "/storage/emulated/0/Pictures/a.jpg" }, ROOTS), undefined);
});

test("reads outside a root are blocked with a human reason and no path", () => {
	const d = check("read", { path: "/storage/emulated/0/DCIM/a.jpg" }, ROOTS);
	assert.equal(d.block, true);
	assert.ok(!d.reason.includes("/storage"), "must not leak a filesystem path to the user");
	assert.match(d.reason, /DCIM/);
});

test("writes outside a root are blocked", () => {
	assert.equal(check("write", { path: "/storage/emulated/0/Download/x" }, ROOTS).block, true);
});

test("bash touching storage outside a root is blocked", () => {
	const d = check("bash", { command: "ls /storage/emulated/0/DCIM" }, ROOTS);
	assert.equal(d.block, true);
});

test("bash inside a root passes", () => {
	assert.equal(check("bash", { command: "ls /storage/emulated/0/Pictures" }, ROOTS), undefined);
});

test("bash touching the runtime or system is allowed", () => {
	assert.equal(check("bash", { command: "node /data/data/dev.david/files/pi/cli.js -v" }, ROOTS), undefined);
	assert.equal(check("bash", { command: "echo hi > /dev/null" }, ROOTS), undefined);
});

test("destruction asks first, and says so in words a person can act on", () => {
	const d = check("bash", { command: "rm -rf /storage/emulated/0/Pictures/tmp" }, ROOTS);
	assert.ok(d.confirm);
	assert.ok(!d.confirm.message.includes("rm -rf"));
	assert.match(d.confirm.title, /^Delete /);
	assert.match(d.confirm.message, /removes it for good/);
});

test("the question names the folder being touched, not the first granted one", () => {
	const roots = ["/storage/emulated/0/Download", "/storage/emulated/0/Movies"];
	const d = check("bash", { command: "rm /storage/emulated/0/Movies/WhatsApp/a.mp4" }, roots);
	assert.match(d.confirm.title, /Movies/);
	assert.doesNotMatch(d.confirm.title, /Download/);
});

test("two folders touched at once are both named", () => {
	const roots = ["/storage/emulated/0/Download", "/storage/emulated/0/Movies"];
	const d = check(
		"bash",
		{ command: "mv /storage/emulated/0/Movies/a /storage/emulated/0/Download/a" },
		roots,
	);
	assert.match(d.confirm.title, /Movies/);
	assert.match(d.confirm.title, /Download/);
});

test("non-destructive commands never prompt", () => {
	assert.equal(check("bash", { command: "ls -la" }, ROOTS), undefined);
});

test("paths are extracted from quoting, redirection and assignment", () => {
	const paths = absolutePathsIn('cp "/storage/emulated/0/DCIM/a" x; F=/storage/emulated/0/b echo $F');
	assert.ok(paths.includes("/storage/emulated/0/DCIM/a"));
	assert.ok(paths.includes("/storage/emulated/0/b"));
});

test("tools we do not gate are left alone", () => {
	assert.equal(check("fetch", { url: "https://example.com" }, ROOTS), undefined);
});
