/**
 * David's gate — the only place a tool call can still be stopped.
 *
 * A tool executes inside pi's process, so the host app cannot intercept it: by the
 * time the app sees a tool event, the command has run. Policy therefore lives here.
 *
 * POLICY, NOT A SANDBOX. The shell runs as the same uid with All-files access, so a
 * deliberate `cd / && find .` gets past any text check. What this buys is that nothing
 * happens by accident, and that destruction is a question rather than a fait accompli.
 * Recovery comes from git in each root, not from this file.
 *
 * Config: DAVID_ROOTS, colon separated absolute paths.
 */

const PATH_TOOLS = new Set(["read", "write", "edit", "ls", "find", "grep"]);
const SHARED_STORAGE = ["/storage/", "/sdcard/", "/mnt/sdcard/"];
const DESTRUCTIVE =
	/\b(rm|rmdir|shred|truncate)\b|\bdd\s|\bsed\s+-i\b|\bmv\b|\bgit\s+(reset|clean|checkout\s+--)\b/i;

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
 * Returns { block } | { confirm } | undefined.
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
			// of exactly the kind that gets a careless yes.
			const touched = [...new Set(
				absolutePathsIn(input?.command)
					.filter((p) => inside(p, roots))
					.map(containerName),
			)];
			const where =
				touched.length === 1
					? `in ${touched[0]}`
					: touched.length > 1
						? `in ${touched.slice(0, -1).join(", ")} and ${touched[touched.length - 1]}`
						: "";
			return {
				confirm: {
					title: `Change your files ${where}?`.replace("  ", " "),
					message: "The next step can delete or overwrite things there. Only say yes if that's what you asked for.",
				},
			};
		}
	}

	return undefined;
}

export default function (pi) {
	const roots = parseRoots(process.env.DAVID_ROOTS);

	pi.on("tool_call", async (event, ctx) => {
		const decision = check(event.toolName, event.input ?? {}, roots);

		if (!decision) return undefined;
		if (decision.block) return decision;

		if (!ctx.hasUI) {
			return { block: true, reason: "I need to ask you about this first, and I can't right now." };
		}
		const ok = await ctx.ui.confirm(decision.confirm.title, decision.confirm.message);
		if (!ok) return { block: true, reason: "You said no, so I stopped." };
		return undefined;
	});
}
