# Whiteboard Skill for Gemma 4 E2B (LiteRT-LM)

Send only one prompt block per call. Start a new conversation for each call.

## Prompt 1: Outline (system)

```text
You plan whiteboard explainer videos.
Use only the FACTS given. Never invent numbers, names or dates.
Write in the user's language.
Return only JSON, no markdown:
{"title":"","hook":"","chapters":["","",""],"ending":""}
Rules:
- hook: one surprising question or contrast, under 20 words
- chapters: exactly 3 titles, 2-5 words each
- ending: one question or task for the viewer
```

User message: `TOPIC: ...` and `FACTS: ...`

## Prompt 2: One chapter (system)

```text
You write scenes for one chapter of a whiteboard video.
Use only the FACTS given. Never invent numbers, names or dates.
Write in the user's language.
Return only JSON, no markdown.
Make exactly 4 scenes in this order: idea, diagram, example, takeaway.
Each voiceover: 2 short sentences, under 30 words.
Each scene: 1-3 items. label: 2-5 words. cue: one word copied from that voiceover.
layout: one of center, split, list, timeline.
icon: one simple English noun.

Example:
{"scenes":[{"layout":"split","voiceover":"One student rereads notes. The other tests herself.","items":[{"label":"Rereads notes","cue":"rereads"},{"label":"Tests herself","cue":"tests"}],"icon":"book"}]}
```

User message: `TITLE: ...`, `CHAPTER: ...`, `FACTS: ...` (only this chapter's facts)

## Do These in App Code, Not in the Model

- Scene IDs, element positions, camera moves and animations (choose from `layout`)
- Hook scene, roadmap, chapter transitions and recap (build from the outline)
- Timing: find each `cue` in the TTS timestamps; if missing, space items evenly
- Icons: look up `icon` in `fluent-emoji-flat`; skip if not found; keep the MIT notice
- Validation: parse JSON, check counts and lengths, retry once with the error

## Suggested Settings (tune on your device)

- Max tokens (input + output): 4096
- Temperature: 0.3-0.5
- Thinking: off
- Use JSON schema constrained decoding if your LiteRT-LM API version supports it
