/**
 * Long work as a ledger instead of one blocking command.
 *
 * The model names the items (or a folder) and the command to run per item, with `{}` standing
 * for the item. The app writes this down and runs it outside the conversation, one item at a
 * time, so "unzip these twenty archives" survives being killed after the tenth.
 */

import { mkdir, readdir, stat, writeFile } from "node:fs/promises";
import { join } from "node:path";

function jobsDir() {
	return process.env.DAVID_JOBS ?? "";
}

function stagingFor(id) {
	return join(jobsDir(), "staging", id);
}


// A background job runs a shell command, so it gets the same path rule as the gate: a
// command that names storage outside the granted roots is refused here rather than trusted.
const SHARED_STORAGE = ["/storage/", "/sdcard/", "/mnt/sdcard/"];

function granted() {
	return String(process.env.DAVID_ROOTS ?? "")
		.split(":")
		.filter(Boolean);
}

export function inside(path, roots = granted()) {
	return roots.some((root) => path === root || path.startsWith(root + "/"));
}

export function pathsIn(command) {
	const found = new Set();
	for (const m of String(command ?? "").matchAll(/(?:^|[\s"'(=])(\/[^\s"');|&<>]*)/g)) {
		found.add(m[1].replace(/\/+$/, ""));
	}
	return [...found];
}

export function outsideRoots(command, roots = granted()) {
	return pathsIn(command).filter(
		(path) => SHARED_STORAGE.some((prefix) => path.startsWith(prefix)) && !inside(path, roots),
	);
}

async function enumerate(params) {
	if (Array.isArray(params.items) && params.items.length > 0) return params.items;
	if (!params.folder) return [];
	const entries = await readdir(params.folder, { withFileTypes: true });
	const files = [];
	for (const entry of entries) {
		if (!entry.isFile()) continue;
		if (params.match && !entry.name.endsWith(params.match)) continue;
		files.push(join(params.folder, entry.name));
	}
	files.sort();
	return files;
}

export async function queue(params) {
	const dir = jobsDir();
	if (!dir) throw new Error("This install cannot queue background work.");
	const items = await enumerate(params);
	if (items.length === 0) throw new Error("There was nothing to do.");
	if (!params.command) throw new Error("I need a command to run for each item.");

	const outside = outsideRoots(params.command);
	if (outside.length > 0) {
		throw new Error("That command would touch a folder you did not give me.");
	}
	for (const path of [params.destination, params.folder].filter(Boolean)) {
		if (SHARED_STORAGE.some((prefix) => path.startsWith(prefix)) && !inside(path)) {
			throw new Error("That folder is not one I was given.");
		}
	}

	const id = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
	const staging = stagingFor(id);
	await mkdir(staging, { recursive: true });

	const destination = params.destination ?? (params.folder || items[0]);
	const job = {
		id,
		session: process.env.DAVID_SESSION ?? "",
		argv: ["/system/bin/sh", "-c", params.command],
		dir: destination,
		items,
		done: [],
		staging,
	};

	await mkdir(dir, { recursive: true });
	await writeFile(join(dir, `${id}.json`), JSON.stringify(job));
	return { id, count: items.length, job };
}

export default function (pi) {
	pi.registerTool({
		name: "run_in_background",
		label: "Run in the background",
		description:
			"Do a job over many files without holding up the chat. Give the files (or a folder), " +
			"a shell command to run for each one with {} for the file, and where the results go. " +
			"It keeps going if the app is closed, and picks up where it stopped if it is killed.",
		parameters: {
			type: "object",
			properties: {
				items: {
					type: "array",
					items: { type: "string" },
					description: "Absolute paths of the files to work on",
				},
				folder: { type: "string", description: "Or a folder of files to work on" },
				match: { type: "string", description: "Only files ending with this, when using folder" },
				command: {
					type: "string",
					description: "Shell command per item; {} is replaced by the item",
				},
				destination: { type: "string", description: "Where results should end up" },
			},
			required: ["command"],
			additionalProperties: false,
		},
		async execute(_id, params) {
			const { id, count } = await queue(params);
			const files = count === 1 ? "1 file" : `${count} files`;
			return {
				content: [
					{
						type: "text",
						text: `Started on ${files}. It keeps running if you close the app, and picks up where it stopped if the phone kills it.`,
					},
				],
				details: { job: id, count },
			};
		},
	});
}
