/**
 * Opening a link is an Android Intent, and tools run in node, which has no such thing.
 * So this writes a request and waits for the app to answer it, the same way the job ledger
 * does. The app decides which schemes are allowed; this file only carries the ask.
 */

import { mkdir, readFile, rm, writeFile } from "node:fs/promises";
import { join } from "node:path";

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

function directory() {
	return process.env.DAVID_OPEN ?? "";
}

export default function (pi) {
	pi.registerTool({
		name: "open_link",
		label: "Open a link",
		description:
			"Open a web address, mail address or phone number in whatever app handles it. " +
			"Use this instead of telling the user to copy a link.",
		parameters: {
			type: "object",
			properties: {
				uri: {
					type: "string",
					description: "The link to open, such as https://example.com or mailto:a@b.c",
				},
			},
			required: ["uri"],
			additionalProperties: false,
		},
		async execute(_id, params) {
			const base = directory();
			if (!base) throw new Error("Opening links is unavailable in this build");

			const queue = join(base, "queue");
			await mkdir(queue, { recursive: true });
			const id = `${Date.now()}-${Math.floor(Math.random() * 1e6)}`;
			const request = join(queue, `${id}.json`);
			const reply = join(queue, `${id}.done`);
			await writeFile(request, JSON.stringify({ uri: params.uri }));

			for (let i = 0; i < 150; i += 1) {
				const text = await readFile(reply, "utf8").catch(() => null);
				if (text !== null) {
					await rm(reply, { force: true });
					return { content: [{ type: "text", text }] };
				}
				await sleep(100);
			}
			await rm(request, { force: true });
			return { content: [{ type: "text", text: "The app did not answer in time." }] };
		},
	});
}
