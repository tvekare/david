/**
 * Opening a link is an Android Intent, and tools run in node, which has no such thing.
 * So this writes a request and waits for the app to answer it, the same way the job ledger
 * does. The app decides which schemes are allowed; this file only carries the ask.
 */

import { mkdir, readFile, rm, writeFile } from "node:fs/promises";
import { join } from "node:path";

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function ask(body) {
	const base = directory();
	if (!base) throw new Error("Opening links is unavailable in this build");
	const queue = join(base, "queue");
	await mkdir(queue, { recursive: true });
	const id = `${Date.now()}-${Math.floor(Math.random() * 1e6)}`;
	const request = join(queue, `${id}.json`);
	const reply = join(queue, `${id}.done`);
	await writeFile(request, JSON.stringify(body));
	for (let i = 0; i < 150; i += 1) {
		const text = await readFile(reply, "utf8").catch(() => null);
		if (text !== null) {
			await rm(reply, { force: true });
			return text;
		}
		await sleep(100);
	}
	await rm(request, { force: true });
	return "The app did not answer in time.";
}

function directory() {
	return process.env.DAVID_OPEN ?? "";
}

export default function (pi) {
	pi.registerTool({
		name: "open_link",
		label: "Open a link",
		description:
			"Open a link in whatever app handles it. Works for web, mail and phone links, and " +
			"for an app's own link shape when you name the package. If nothing handles it the " +
			"answer says so; do not claim a link works without asking.",
		parameters: {
			type: "object",
			properties: {
				uri: {
					type: "string",
					description: "The link to open, such as https://example.com or spotify:album:1",
				},
				package: {
					type: "string",
					description: "Package name, when several apps could handle the link",
				},
			},
			required: ["uri"],
			additionalProperties: false,
		},
		async execute(_id, params) {
			const text = await ask({ uri: params.uri, package: params.package ?? "" });
			return { content: [{ type: "text", text }] };
		},
	});

	pi.registerTool({
		name: "open_file",
		label: "Open a file in another app",
		description:
			"Open a file in whatever app handles that kind of file: a PDF in a viewer, an image in " +
			"a gallery, a document in an editor. The app gets read-only access to that one file.",
		parameters: {
			type: "object",
			properties: {
				path: { type: "string", description: "Absolute path of the file to open" },
				type: { type: "string", description: "MIME type, if the extension is misleading" },
				package: { type: "string", description: "App to open it in, instead of the system choice" },
			},
			required: ["path"],
			additionalProperties: false,
		},
		async execute(_id, params) {
			const text = await ask({
				view: params.path,
				type: params.type ?? "",
				package: params.package ?? "",
			});
			return { content: [{ type: "text", text }] };
		},
	});

	pi.registerTool({
		name: "share_file",
		label: "Share a file with an app",
		description:
			"Hand one file to another app, the way the share sheet does. The app receives it " +
			"read-only and gets no access to anything else. Name a package to skip the chooser.",
		parameters: {
			type: "object",
			properties: {
				path: { type: "string", description: "Absolute path of the file to share" },
				type: { type: "string", description: "MIME type, if you know it better than the name does" },
				package: { type: "string", description: "App to send straight to, instead of a chooser" },
			},
			required: ["path"],
			additionalProperties: false,
		},
		async execute(_id, params) {
			const text = await ask({
				share: params.path,
				type: params.type ?? "",
				package: params.package ?? "",
			});
			return { content: [{ type: "text", text }] };
		},
	});

	pi.registerTool({
		name: "check_link",
		label: "Check a link without opening it",
		description:
			"Ask whether something on the phone would handle a link, without leaving this app. " +
			"Use it to try an app's link shapes before opening one; only the ones that answer " +
			"yes will work with open_link.",
		parameters: {
			type: "object",
			properties: {
				uri: { type: "string", description: "The link to test" },
				package: { type: "string", description: "Limit the test to this package" },
			},
			required: ["uri"],
			additionalProperties: false,
		},
		async execute(_id, params) {
			const text = await ask({ check: params.uri, package: params.package ?? "" });
			return { content: [{ type: "text", text }] };
		},
	});

	pi.registerTool({
		name: "find_apps",
		label: "Find apps on the phone",
		description:
			"List the apps installed on this phone, optionally filtered by a word. Use it before " +
			"guessing an app's name or its link shape: it only knows what is actually there.",
		parameters: {
			type: "object",
			properties: {
				query: {
					type: "string",
					description: "A word to look for in the app name, such as music or bank",
				},
			},
			additionalProperties: false,
		},
		async execute(_id, params) {
			const text = await ask({ find: params.query ?? "" });
			return { content: [{ type: "text", text }] };
		},
	});
}
