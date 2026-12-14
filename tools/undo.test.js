import assert from "node:assert/strict";
import test from "node:test";
import { mkdir, mkdtemp, readdir, rm, writeFile } from "node:fs/promises";
import { existsSync } from "node:fs";
import { join } from "node:path";
import { tmpdir } from "node:os";

import { latest, restore, snapshot, sweep } from "./guard.js";

/** A throwaway undo directory plus a fake "phone" storage tree. */
async function world() {
	const base = await mkdtemp(join(tmpdir(), "david-undo-"));
	const undo = join(base, "undo");
	const phone = join(base, "phone", "Movies");
	await mkdir(undo, { recursive: true });
	await mkdir(phone, { recursive: true });
	process.env.DAVID_UNDO = undo;
	process.env.DAVID_UNDO_BYTES = String(1024 ** 2);
	process.env.DAVID_UNDO_ENTRIES = "20";
	process.env.DAVID_UNDO_DAYS = "14";
	return { base, undo, phone };
}

test("a deletion can be put back, exactly where it was", async () => {
	const { phone } = await world();
	const file = join(phone, "a.mp4");
	await writeFile(file, "pretend video");

	const saved = await snapshot([file]);
	assert.equal(saved.count, 1);

	await rm(file);
	assert.ok(!existsSync(file));

	const result = await restore();
	assert.equal(result.restored, 1);
	assert.equal(existsSync(file), true);
	assert.equal(await readdir(phone).then((f) => f.join(",")), "a.mp4");
});

test("restore never overwrites something that is already there", async () => {
	const { phone } = await world();
	const file = join(phone, "a.txt");
	await writeFile(file, "original");
	await snapshot([file]);

	await writeFile(file, "newer");
	const result = await restore();

	assert.equal(result.restored, 0);
	assert.equal(await readdir(phone).then((f) => f.join(",")), "a.txt");
});

test("a snapshot is consumed once used", async () => {
	const { phone } = await world();
	const file = join(phone, "a.txt");
	await writeFile(file, "x");
	await snapshot([file]);

	await restore();
	assert.equal(await latest(), null);
	assert.equal(await restore().then((r) => r.restored), 0);
});

test("something too big to copy is refused, not silently deleted", async () => {
	const { phone } = await world();
	process.env.DAVID_UNDO_BYTES = "10";
	const big = join(phone, "big.bin");
	await writeFile(big, "x".repeat(1024));

	const saved = await snapshot([big]);
	assert.ok(saved.tooBig >= 1024);
	assert.equal(existsSync(join(process.env.DAVID_UNDO, "payload")), false);
});

test("sweep drops the oldest beyond the entry cap", async () => {
	const { undo, phone } = await world();
	process.env.DAVID_UNDO_ENTRIES = "2";
	for (const name of ["a", "b", "c"]) {
		const f = join(phone, name);
		await writeFile(f, name);
		await snapshot([f]);
	}
	assert.equal((await readdir(undo)).length, 3);
	await sweep();
	const left = await readdir(undo);
	assert.equal(left.length, 2);
});

test("sweep drops entries past the age cap", async () => {
	const { undo, phone } = await world();
	process.env.DAVID_UNDO_DAYS = "0";
	const f = join(phone, "old.txt");
	await writeFile(f, "old");
	await snapshot([f]);
	assert.equal((await readdir(undo)).length, 1);
	await sweep();
	assert.equal((await readdir(undo)).length, 0);
});

test("sweep does nothing when inside every cap", async () => {
	const { undo, phone } = await world();
	const f = join(phone, "keep.txt");
	await writeFile(f, "keep");
	await snapshot([f]);
	await sweep();
	assert.equal((await readdir(undo)).length, 1);
});

test("a missing path is skipped rather than failing the snapshot", async () => {
	const { phone } = await world();
	const real = join(phone, "here.txt");
	await writeFile(real, "x");
	const saved = await snapshot([real, join(phone, "gone.txt")]);
	assert.equal(saved.count, 1);
});
