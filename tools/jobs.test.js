import assert from "node:assert/strict";
import test from "node:test";

import { inside, outsideRoots, pathsIn } from "./jobs.js";

process.env.DAVID_ROOTS = "/storage/emulated/0/Download";

test("paths are pulled out of a command", () => {
	assert.deepEqual(pathsIn("unzip /storage/emulated/0/Download/a.zip"), [
		"/storage/emulated/0/Download/a.zip",
	]);
});

test("a command inside the granted roots is fine", () => {
	assert.deepEqual(outsideRoots("unzip /storage/emulated/0/Download/a.zip"), []);
});

test("a command reaching outside them is refused", () => {
	const outside = outsideRoots("rm -rf /storage/emulated/0/DCIM");
	assert.equal(outside.length, 1);
});

test("paths outside storage are not this check's business", () => {
	assert.deepEqual(outsideRoots("node /data/data/dev.david/files/ext/jobs.js"), []);
});

test("inside is a segment boundary", () => {
	assert.ok(inside("/storage/emulated/0/Download/a"));
	assert.ok(!inside("/storage/emulated/0/Downloads/a"));
});
