/**
 * david's gate — the only place a tool call can still be stopped.
 *
 * A tool executes inside pi's process, so the host app cannot intercept it: by the
 * time the app sees a tool event, the command has run. Policy therefore lives here.
 *
 * POLICY, NOT A SANDBOX. The shell runs as the same uid with All-files access, so a
 * deliberate `cd / && find .` gets past any text check. What this buys is that nothing
 * happens by accident, and that destruction is a question rather than a fait accompli.
 *
 * Undo: before an approved destructive command runs, the paths it names are copied
 * into DAVID_UNDO. Only those paths — snapshotting whole folders is how you fill a
 * phone. If the copy would exceed the cap, the command is refused rather than run
 * without a way back.
 *
 * Config: DAVID_ROOTS, DAVID_UNDO (colon separated / a directory).
 */

import { cp, mkdir, readdir, readFile, rm, stat, writeFile } from "node:fs/promises";
import { existsSync, statSync } from "node:fs";
import { dirname, join } from "node:path";

const PATH_TOOLS = new Set(["read", "write", "edit", "ls", "find", "grep"]);
const SHARED_STORAGE = ["/storage/", "/sdcard/", "/mnt/sdcard/"];
const DESTRUCTIVE =
	/\b(rm|rmdir|shred|truncate)\b|\bdd\s|\bsed\s+-i\b|\bmv\b|\bgit\s+(reset|clean|checkout\s+--)\b/i;

/** One verb for the question, from the first destructive thing the command does. */
function verbOf(command) {
	if (/\brm\b|\brmdir\b|\bshred\b|\bfind\b.*-delete/.test(command)) return "Delete";
	if (/\bmv\b/.test(command)) return "Move";
	if (/\btruncate\b|\bdd\s|\bsed\s+-i\b|>/.test(command)) return "Overwrite";
	if (/\bgit\s+(reset|clean|checkout\s+--)\b/.test(command)) return "Discard changes in";
	return "Change";
}

function messageFor(verb) {
	switch (verb) {
		case "Delete":
			return "This removes it for good. Only say yes if it is the thing you meant to delete.";
		case "Move":
			return "It will be moved or renamed, so the old path will no longer hold it.";
		case "Overwrite":
			return "Its current contents will be replaced, and there is no undo unless a copy is kept.";
		default:
			return "The next step can change those files. Only say yes if it is what you asked for.";
	}
}

export function normalize(p) {
	const s = String(p ?? "").replace(/\/+$/, "");
	return s === "" ? "/" : s;
}

/**
 * No config means no access, never all access. A bare "/" is rejected for the same
 * reason: an empty variable must fail closed.
 */
export function parseRoots(raw) {
	return String(raw ?? "")
		.split(":")
		.map((r) => normalize(r.trim()))
		.filter((r) => r.startsWith("/") && r !== "/");
}

export function inside(path, roots) {
	const p = normalize(path);
	return roots.some((r) => p === r || p.startsWith(r + "/"));
}

/** Absolute paths mentioned in a bash command. Rough on purpose: false blocks are cheap. */
export function absolutePathsIn(command) {
	const found = new Set();
	for (const m of String(command ?? "").matchAll(/(?:^|[\s"'(=])(\/[^\s"');|&<>]*)/g)) {
		found.add(normalize(m[1]));
	}
	return [...found];
}

/** Files that are not the user's: system, runtime, devices. Never gated. */
function isSystemPath(p) {
	return (
		p.startsWith("/dev/") ||
		p.startsWith("/system/") ||
		p.startsWith("/proc/") ||
		p.startsWith("/data/") ||
		p.startsWith("/apex/") ||
		p === "/tmp"
	);
}

function isSharedStorage(p) {
	return SHARED_STORAGE.some((s) => p.startsWith(s));
}

/** The name the user actually uses: the top-level folder under shared storage. */
export function containerName(p) {
	const n = normalize(p);
	const top = n.match(/^\/storage\/emulated\/\d+\/([^/]+)/) || n.match(/^\/sdcard\/([^/]+)/);
	if (top) return top[1];
	const parts = n.split("/");
	return parts[parts.length - 1] || "your files";
}

/**
 * Pure decision, so it can be tested without pi.
 * Returns { block } | { confirm } | { destructive } | undefined.
 */
export function check(toolName, input, roots) {
	if (PATH_TOOLS.has(toolName) && typeof input?.path === "string") {
		const p = normalize(input.path);
		if (isSharedStorage(p) && !inside(p, roots)) {
			return {
				block: true,
				reason: `I'm not allowed to open ${containerName(p)} — it isn't one of the folders you gave me.`,
			};
		}
	}


	if (toolName === "bash") {
		const outside = absolutePathsIn(input?.command).filter(
			(p) => isSharedStorage(p) && !inside(p, roots) && !isSystemPath(p),
		);
		if (outside.length > 0) {
			return {
				block: true,
				reason: `That would touch ${containerName(outside[0])}, which isn't one of the folders you gave me.`,
			};
		}

		if (DESTRUCTIVE.test(String(input?.command ?? ""))) {
			// Name the folder actually being touched, not whichever root happens to be
			// first: "Change your files in Download?" while deleting from Movies is a lie
			// of exactly the kind that earns a careless yes.
			const touched = [
				...new Set(
					absolutePathsIn(input?.command)
						.filter((p) => inside(p, roots))
						.map(containerName),
				),
			];
			const where =
				touched.length === 1
					? `in ${touched[0]}`
					: touched.length > 1
						? `in ${touched.slice(0, -1).join(", ")} and ${touched[touched.length - 1]}`
						: "";
			// Name the things being changed: "in Download" is not enough to judge a yes.
			const paths = absolutePathsIn(input?.command).filter((p) => inside(p, roots));
			// A folder mentioned alongside the file (an ls after the rm) is context, not the
			// thing being changed; naming it makes the question harder to answer, not easier.
			const files = paths.filter((p) => {
				try {
					return !statSync(p).isDirectory();
				} catch {
					return true;
				}
			});
			const names = [...new Set((files.length ? files : paths).map((p) => p.split("/").filter(Boolean).pop() || p))];
			const listed =
				names.length === 1
					? names[0]
					: names.length === 2
						? `${names[0]} and ${names[1]}`
						: `${names.slice(0, 2).join(", ")} and ${names.length - 2} more`;
			// Deleted, moved and overwritten are different mistakes: say which one this is.
			const verb = verbOf(String(input?.command ?? ""));
			return {
				destructive: true,
				paths,
				confirm: {
					title: names.length
						? `${verb} ${listed} ${where}?`.replace("  ", " ")
						: `${verb} your files ${where}?`.replace("  ", " "),
					message: messageFor(verb),
				},
			};
		}
	}

	return undefined;
}

// ---------------------------------------------------------------- undo

const caps = () => ({
	bytes: Number(process.env.DAVID_UNDO_BYTES ?? 1024 ** 3),
	entries: Number(process.env.DAVID_UNDO_ENTRIES ?? 20),
	days: Number(process.env.DAVID_UNDO_DAYS ?? 14),
});

export function undoDir() {
	const raw = String(process.env.DAVID_UNDO ?? "");
	return raw.includes(":") ? raw.split(":")[0] : raw;
}

/** Size of the paths, giving up as soon as it exceeds [limit] bytes. */
export async function weigh(paths, limit) {
	let total = 0;
	const walk = async (p) => {
		let s;
		try {
			s = await stat(p);
		} catch {
			return;
		}
		total += s.size;
		if (total > limit) return;
		if (!s.isDirectory()) return;
		for (const entry of await readdir(p).catch(() => [])) {
			await walk(join(p, entry));
			if (total > limit) return;
		}
	};
	for (const p of paths) {
		await walk(p);
		if (total > limit) break;
	}
	return total;
}

/**
 * Copy [paths] into a new snapshot. Returns null if there is nothing to save, or
 * { tooBig: true } if it would exceed the cap.
 */
export async function snapshot(paths, dir = undoDir()) {
	const existing = [];
	for (const p of paths.filter(Boolean)) if (existsSync(p)) existing.push(p);
	if (existing.length === 0 || !dir) return null;

	const { bytes } = caps();
	const size = await weigh(existing, bytes);
	if (size > bytes) return { tooBig: size };

	const id = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
	const root = join(dir, id);
	const entries = [];

	for (const p of existing) {
		const stored = join("payload", p.replace(/^\/+/, ""));
		await mkdir(dirname(join(root, stored)), { recursive: true });
		await cp(p, join(root, stored), { recursive: true, force: true }).catch(() => {});
		entries.push({ src: p, stored });
	}

	await mkdir(root, { recursive: true });
	await writeFile(
		join(root, "manifest.json"),
		JSON.stringify({ at: Date.now(), bytes: size, entries }, null, 2),
	);
	return { id, bytes: size, count: entries.length };
}

/** Enforce the three caps. Oldest first. Cheap: directory stats, no recursion. */
export async function sweep(dir = undoDir()) {
	if (!dir || !existsSync(dir)) return;
	const { bytes, entries: maxEntries, days } = caps();
	const cutoff = Date.now() - days * 86_400_000;

	const found = [];
	for (const name of await readdir(dir).catch(() => [])) {
		const manifest = join(dir, name, "manifest.json");
		try {
			const m = JSON.parse(await readFile(manifest, "utf8"));
			found.push({ name, at: m.at ?? 0, bytes: m.bytes ?? 0 });
		} catch {
			continue;
		}
	}
	found.sort((a, b) => a.at - b.at);

	let total = found.reduce((n, e) => n + e.bytes, 0);
	let count = found.length;
	for (const e of found) {
		// <= so that a zero-day cap means "nothing goes stale later than now", rather
		// than depending on whether two Date.now() calls landed in the same millisecond.
		const tooOld = e.at <= cutoff;
		const over = total > bytes || count > maxEntries;
		if (!tooOld && !over) break; // oldest first, so stopping here is final
		await rm(join(dir, e.name), { recursive: true, force: true });
		total -= e.bytes;
		count -= 1;
	}
}

/** Newest snapshot that has not already been restored. */
export async function latest(dir = undoDir()) {
	if (!dir || !existsSync(dir)) return null;
	let best = null;
	for (const name of await readdir(dir).catch(() => [])) {
		const root = join(dir, name);
		try {
			const m = JSON.parse(await readFile(join(root, "manifest.json"), "utf8"));
			if (!best || (m.at ?? 0) > best.at) best = { name, at: m.at ?? 0, entries: m.entries ?? [] };
		} catch {
			continue;
		}
	}
	return best;
}

/** Put the newest snapshot back, then forget it. */
export async function restore(dir = undoDir()) {
	const snap = await latest(dir);
	if (!snap) return { restored: 0 };

	let restored = 0;
	for (const { src, stored } of snap.entries) {
		try {
			if (existsSync(src)) continue; // something is there already; never overwrite
			await mkdir(dirname(src), { recursive: true });
			await cp(join(dir, snap.name, stored), src, { recursive: true, force: false });
			restored += 1;
		} catch {
			// keep going: a partial restore beats none
		}
	}
	await rm(join(dir, snap.name), { recursive: true, force: true });

	const folders = [...new Set(snap.entries.map((e) => containerName(e.src)))];
	return { restored, where: folders.slice(0, 2).join(" and ") };
}

export default function (pi) {
	const roots = parseRoots(process.env.DAVID_ROOTS);
	const dir = undoDir();

// One approval covers the same action repeated within a turn: a batch that touches twenty
	// files is one decision, not twenty, however long the batch takes.
	const approved = new Map();

	const signature = (decision) =>
		`${decision.confirm.title}|${decision.paths.slice().sort().join(",")}`;

	pi.on("session_start", async () => {
		await sweep(dir);
	});

	// A new turn is a new decision: approvals never leak from one request to the next.
	pi.on("turn_start", async () => {
		approved.clear();
	});

	pi.on("tool_call", async (event, ctx) => {
		const decision = check(event.toolName, event.input ?? {}, roots);

		// Editing is the normal way to change a file, so it does not ask, but it does keep a
		// copy: otherwise only shell destruction would be undoable.
		if ((event.toolName === "write" || event.toolName === "edit") && typeof event.input?.path === "string") {
			const written = normalize(event.input.path);
			if (inside(written, roots) && existsSync(written)) await snapshot([written], dir);
			return undefined;
		}

		if (decision?.block) return decision;

		if (decision?.confirm) {
			const key = signature(decision);
			if (approved.has(key)) return undefined;

			if (!ctx.hasUI) {
				return { block: true, reason: "I need to ask you about this first, and I can't right now." };
			}
			const ok = await ctx.ui.confirm(decision.confirm.title, decision.confirm.message);
			if (!ok) return { block: true, reason: "You said no, so I stopped." };
			approved.set(key, true);

			// Reversible only if they want it: offer a copy, do not assume it.
			let keepCopy = false;
			if (decision.paths.length > 0) {
				keepCopy = await ctx.ui.confirm(
					"Keep a copy first?",
					"You can undo this afterwards if I do. It only costs the space.",
				);
			}

			if (!keepCopy) return undefined;

			if (decision.paths.length === 0) {
				return {
					block: true,
					reason:
						"I can only put things back when the command names the files it changes; this one did not, so I would rather not run it. Say which files, or which folder, and I will.",
				};
			}
			const saved = await snapshot(decision.paths, dir);
			if (saved?.tooBig) {
				return {
					block: true,
					reason: `That's about ${Math.round(saved.tooBig / 1024 / 1024)} MB, more than I can keep a copy of, so I won't delete it.`,
				};
			}
			await sweep(dir);
		}

		return undefined;
	});

	pi.registerTool({
		name: "put_it_back",
		label: "Put it back",
		description: "Undo the most recent file change, restoring what was deleted or moved.",
		parameters: { type: "object", properties: {}, additionalProperties: false },
		async execute() {
			const result = await restore(dir);
			if (!result.restored) {
				return { content: [{ type: "text", text: "There's nothing to put back." }], details: {} };
			}
			const files = result.restored === 1 ? "1 file" : `${result.restored} files`;
			return {
				content: [{ type: "text", text: `Put ${files} back in ${result.where || "your folders"}.` }],
				details: {},
			};
		},
	});
}
