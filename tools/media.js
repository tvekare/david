/**
 * Media generation through OpenRouter.
 *
 * Only OpenRouter serves image, video and audio from one key, so these tools are added to
 * the allowlist only when the configured provider is OpenRouter. Everything is written as
 * a normal file inside a granted folder, so the gate, undo and the user's own file manager
 * treat it like anything else.
 */

import { mkdir, writeFile } from "node:fs/promises";
import { join } from "node:path";

const IMAGE_MODEL = "google/gemini-3.1-flash-image";
const ORIGIN = "https://openrouter.ai";

function targetDir() {
	const roots = String(process.env.DAVID_ROOTS ?? "")
		.split(":")
		.filter(Boolean);
	const base = roots[0] ?? process.env.DAVID_UNDO ?? process.cwd();
	return join(base, "david");
}

function stamp(ext) {
	return `${new Date().toISOString().replace(/[:.]/g, "-")}.${ext}`;
}

export async function generateImage(prompt, model = IMAGE_MODEL) {
	const key = process.env.OPENROUTER_API_KEY;
	if (!key) throw new Error("This needs an OpenRouter key.");

	const response = await fetch(`${ORIGIN}/api/v1/chat/completions`, {
		method: "POST",
		headers: { Authorization: `Bearer ${key}`, "Content-Type": "application/json" },
		body: JSON.stringify({
			model,
			modalities: ["image", "text"],
			messages: [{ role: "user", content: prompt }],
		}),
	});
	const body = await response.json();
	if (!response.ok) throw new Error(`Image request failed (${response.status})`);

	const url = body?.choices?.[0]?.message?.images?.[0]?.image_url?.url;
	if (typeof url !== "string" || !url.startsWith("data:image/")) {
		throw new Error("No image came back.");
	}

	const [meta, payload] = url.split(",", 2);
	const ext = (meta.match(/data:image\/([a-z+]+)/)?.[1] ?? "png").replace("+xml", "");
	const dir = targetDir();
	await mkdir(dir, { recursive: true });
	const path = join(dir, stamp(ext === "jpeg" ? "jpg" : ext));
	await writeFile(path, Buffer.from(payload, "base64"));
	return path;
}

export default function (pi) {
	pi.registerTool({
		name: "make_image",
		label: "Make an image",
		description: "Generate an image from a description and save it in a folder the user chose.",
		parameters: {
			type: "object",
			properties: {
				prompt: { type: "string", description: "What the image should show" },
			},
			required: ["prompt"],
			additionalProperties: false,
		},
		async execute(_id, params) {
			const path = await generateImage(params.prompt);
			return {
				content: [{ type: "text", text: `Saved the image as ${path}.` }],
				details: { path },
			};
		},
	});
}
