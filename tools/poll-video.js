/**
 * Runs as a job item: poll a video generation until it produces a file, then stage it.
 *
 * Usage: node poll-video.js <polling-url> <output-path>
 * Exits 0 when the file is written, 1 otherwise, which is what the ledger records.
 */

import { mkdir, writeFile } from "node:fs/promises";
import { dirname } from "node:path";

const [url, out] = process.argv.slice(2);
if (!url || !out) process.exit(1);

const key = process.env.OPENROUTER_API_KEY;
if (!key) process.exit(1);

const deadline = Date.now() + 20 * 60 * 1000;

while (Date.now() < deadline) {
	try {
		const response = await fetch(url, { headers: { Authorization: `Bearer ${key}` } });
		if (!response.ok) process.exit(1);
		const status = await response.json();
		const state = String(status.status ?? "");
		if (state === "failed" || state === "error" || state === "cancelled") process.exit(1);
		if (state === "completed" || state === "succeeded" || status.urls?.length) {
			const link = status.urls?.[0] ?? status.unsigned_urls?.[0];
			if (!link) process.exit(1);
			const media = await fetch(link);
			if (!media.ok) process.exit(1);
			await mkdir(dirname(out), { recursive: true });
			await writeFile(out, Buffer.from(await media.arrayBuffer()));
			process.exit(0);
		}
	} catch {
		// a transient poll failure is not a job failure
	}
	await new Promise((resolve) => setTimeout(resolve, 5_000));
}

process.exit(1);
