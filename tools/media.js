/**
 * Media generation through OpenRouter.
 *
 * Only OpenRouter serves image, video and audio from one key, so these tools are added to
 * the allowlist only when the configured provider is OpenRouter. Everything is written as a
 * normal file inside a granted folder, so the gate, undo and the user's own file manager
 * treat it like anything else.
 *
 * Where it goes is the user's choice, remembered per conversation: the first generated
 * image says so, and `set_media_location` records the folder they name.
 */

import { mkdir, readFile, writeFile } from "node:fs/promises";
import { dirname, join } from "node:path";

const IMAGE_MODEL = process.env.DAVID_MODEL_IMAGE || "google/gemini-3.1-flash-image";
const AUDIO_MODEL = process.env.DAVID_MODEL_AUDIO || "elevenlabs/eleven-v3";
const AUDIO_VOICE = "george";
const MUSIC_MODEL = process.env.DAVID_MODEL_MUSIC || "google/lyria-3-clip-preview";
const ORIGIN = "https://openrouter.ai";

const FIRST_TIME_NOTE =
	"This is the first image I have saved. If you would rather these went into a different " +
	"folder, say which one and I will use it from now on.";

function roots() {
	return String(process.env.DAVID_ROOTS ?? "")
		.split(":")
		.filter(Boolean);
}

function stateFile() {
	return process.env.DAVID_MEDIA_STATE ?? "";
}

export function insideRoots(path) {
	return roots().some((root) => path === root || path.startsWith(root + "/"));
}

async function savedDir() {
	const file = stateFile();
	if (!file) return null;
	try {
		const parsed = JSON.parse(await readFile(file, "utf8"));
		return typeof parsed.dir === "string" && parsed.dir ? parsed.dir : null;
	} catch {
		return null;
	}
}

async function targetDir() {
	return (await savedDir()) ?? join(roots()[0] ?? process.cwd(), "david");
}

async function rememberDir(dir) {
	const file = stateFile();
	if (!file) return;
	await mkdir(dirname(file), { recursive: true });
	await writeFile(file, JSON.stringify({ dir }));
}

/** Move the default location for generated media in this conversation. */
export async function setLocation(path) {
	const dir = path.replace(/\/+$/, "");
	if (!insideRoots(dir)) throw new Error("That folder is not one I was given.");
	await mkdir(dir, { recursive: true });
	await rememberDir(dir);
	return dir;
}

function stamp(ext) {
	return `${new Date().toISOString().replace(/[:.]/g, "-")}.${ext}`;
}

export async function generateImage(prompt, model = IMAGE_MODEL) {
	const key = process.env.OPENROUTER_API_KEY;
	if (!key) throw new Error("This needs an OpenRouter key.");

	const firstTime = (await savedDir()) === null;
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
	const dir = await targetDir();
	await mkdir(dir, { recursive: true });
	const path = join(dir, stamp(ext === "jpeg" ? "jpg" : ext));
	await writeFile(path, Buffer.from(payload, "base64"));
	return { path, firstTime };
}

export async function generateAudio(text, model = AUDIO_MODEL, voice = AUDIO_VOICE) {
	const key = process.env.OPENROUTER_API_KEY;
	if (!key) throw new Error("This needs an OpenRouter key.");

	const firstTime = (await savedDir()) === null;
	const response = await fetch(`${ORIGIN}/api/v1/audio/speech`, {
		method: "POST",
		headers: { Authorization: `Bearer ${key}`, "Content-Type": "application/json" },
		body: JSON.stringify({ model, input: text, response_format: "mp3", voice }),
	});
	if (!response.ok) throw new Error(`Speech request failed (${response.status})`);

	const dir = await targetDir();
	await mkdir(dir, { recursive: true });
	const path = join(dir, stamp("mp3"));
	await writeFile(path, Buffer.from(await response.arrayBuffer()));
	return { path, firstTime };
}

export async function generateMusic(prompt, model = MUSIC_MODEL) {
	const key = process.env.OPENROUTER_API_KEY;
	if (!key) throw new Error("This needs an OpenRouter key.");

	const firstTime = (await savedDir()) === null;
	const response = await fetch(`${ORIGIN}/api/v1/chat/completions`, {
		method: "POST",
		headers: { Authorization: `Bearer ${key}`, "Content-Type": "application/json" },
		body: JSON.stringify({
			model,
			messages: [{ role: "user", content: prompt }],
			modalities: ["text", "audio"],
			audio: { format: "pcm16" },
			stream: true,
		}),
	});
	if (!response.ok) throw new Error(`Music request failed (${response.status})`);

	// The reply is an SSE stream: audio arrives as base64 PCM in delta chunks.
	const stream = await response.text();
	let pcm = "";
	let said = "";
	for (const line of stream.split(/\r?\n/)) {
		if (!line.startsWith("data: ")) continue;
		const payload = line.slice(6).trim();
		if (!payload || payload === "[DONE]") continue;
		try {
			const chunk = JSON.parse(payload);
			const delta = chunk?.choices?.[0]?.delta;
			if (delta?.content) said += delta.content;
			if (delta?.audio?.data) pcm += delta.audio.data;
		} catch {
			// comments and partial lines are not records
		}
	}
	if (!pcm) throw new Error(`The music model returned no audio.${said ? ` It said: ${said.slice(0, 400)}` : ""}`);

	const raw = Buffer.from(pcm, "base64");
	const dir = await targetDir();
	await mkdir(dir, { recursive: true });
	const path = join(dir, stamp("wav"));
	await writeFile(path, wav(raw));
	return { path, firstTime };
}

/** Raw 16-bit mono PCM into a WAV container; the model streams samples, not a file. */
function wav(pcm, rate = 24000, channels = 1) {
	const header = Buffer.alloc(44);
	const byteRate = rate * channels * 2;
	header.write("RIFF", 0);
	header.writeUInt32LE(36 + pcm.length, 4);
	header.write("WAVE", 8);
	header.write("fmt ", 12);
	header.writeUInt32LE(16, 16);
	header.writeUInt16LE(1, 20);
	header.writeUInt16LE(channels, 22);
	header.writeUInt32LE(rate, 24);
	header.writeUInt32LE(byteRate, 28);
	header.writeUInt16LE(channels * 2, 32);
	header.writeUInt16LE(16, 34);
	header.write("data", 36);
	header.writeUInt32LE(pcm.length, 40);
	return Buffer.concat([header, pcm]);
}

const VIDEO_MODEL = process.env.DAVID_MODEL_VIDEO || "google/veo-3.1-fast";

/**
 * Video is a job, not a request: submitting returns a polling URL, and the ledger polls it.
 * A twenty minute render would otherwise hold a turn open for twenty minutes and die with it.
 */
export async function submitVideo(prompt, model = VIDEO_MODEL) {
	const key = process.env.OPENROUTER_API_KEY;
	if (!key) throw new Error("This needs an OpenRouter key.");
	const jobs = process.env.DAVID_JOBS;
	if (!jobs) throw new Error("This install cannot queue background work.");

	const response = await fetch(`${ORIGIN}/api/v1/videos`, {
		method: "POST",
		headers: { Authorization: `Bearer ${key}`, "Content-Type": "application/json" },
		body: JSON.stringify({ model, prompt }),
	});
	const submitted = await response.json();
	if (!response.ok) throw new Error(`Video request failed (${response.status})`);
	const polling = submitted?.polling_url;
	if (typeof polling !== "string") throw new Error("OpenRouter did not return a polling URL.");

	const id = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
	const staging = join(jobs, "staging", id);
	await mkdir(staging, { recursive: true });
	const dir = await targetDir();
	await mkdir(dir, { recursive: true });

	const name = "clip.mp4";
	const job = {
		id,
		session: process.env.DAVID_SESSION ?? "",
		argv: [process.execPath, join(import.meta.dirname, "poll-video.js"), polling, join(staging, "{}")],
		dir,
		items: [name],
		done: [],
		staging,
	};
	await mkdir(jobs, { recursive: true });
	await writeFile(join(jobs, `${id}.json`), JSON.stringify(job));
	return { id, dir };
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
			const { path, firstTime } = await generateImage(params.prompt);
			const text = firstTime ? `Saved the image as ${path}. ${FIRST_TIME_NOTE}` : `Saved the image as ${path}.`;
			return { content: [{ type: "text", text }], details: { path, firstTime } };
		},
	});

	pi.registerTool({
		name: "make_audio",
		label: "Make audio",
		description: "Speak the given text out loud and save it as an audio file.",
		parameters: {
			type: "object",
			properties: {
				text: { type: "string", description: "What should be spoken" },
			},
			required: ["text"],
			additionalProperties: false,
		},
		async execute(_id, params) {
			const { path, firstTime } = await generateAudio(params.text);
			const text = firstTime ? `Saved the audio as ${path}. ${FIRST_TIME_NOTE}` : `Saved the audio as ${path}.`;
			return { content: [{ type: "text", text }], details: { path, firstTime } };
		},
	});

	pi.registerTool({
		name: "make_music",
		label: "Make music",
		description: "Compose a short piece of music from a description and save it as an audio file.",
		parameters: {
			type: "object",
			properties: {
				prompt: { type: "string", description: "Genre, mood, tempo, instrumentation" },
			},
			required: ["prompt"],
			additionalProperties: false,
		},
		async execute(_id, params) {
			const { path, firstTime } = await generateMusic(params.prompt);
			const text = firstTime ? `Saved the music as ${path}. ${FIRST_TIME_NOTE}` : `Saved the music as ${path}.`;
			return { content: [{ type: "text", text }], details: { path, firstTime } };
		},
	});

	if (process.env.DAVID_JOBS) {
		pi.registerTool({
			name: "make_video",
			label: "Make a video",
			description: "Generate a short video from a description. It renders in the background and lands when it is ready.",
			parameters: {
				type: "object",
				properties: {
					prompt: { type: "string", description: "What the video should show and how it should move" },
				},
				required: ["prompt"],
				additionalProperties: false,
			},
			async execute(_id, params) {
				const { dir } = await submitVideo(params.prompt);
				return {
					content: [
						{
							type: "text",
							text: `Started the video. It renders in the background and will appear in ${dir} when it is ready; you can close the app meanwhile.`,
						},
					],
					details: { dir },
				};
			},
		});
	}

	pi.registerTool({
		name: "set_media_location",
		label: "Change where media is saved",
		description:
			"Use the folder the user named as the place generated images, audio and video go from now on.",
		parameters: {
			type: "object",
			properties: {
				folder: { type: "string", description: "Absolute path of a folder the user gave me" },
			},
			required: ["folder"],
			additionalProperties: false,
		},
		async execute(_id, params) {
			const dir = await setLocation(params.folder);
			return {
				content: [{ type: "text", text: `From now on, media goes to ${dir}.` }],
				details: { dir },
			};
		},
	});
}
