---
name: whiteboard-video-storytelling
description: Design and script high-retention whiteboard and 2D motion-graphics explainer videos, from research to storyboard to renderer-ready scene JSON. Use whenever the user asks for a whiteboard video script, storyboard, scene JSON, explainer or Short (history, biography, geography, science, math, tech, motivational), or an InkMotion animation sequence.
---

# Whiteboard Video Storytelling

Turn any topic into a clear whiteboard or 2D motion-graphics video.

## Workflow

1. Set format and length
2. Ground the facts
3. Write the outline
4. Write scenes, one chapter at a time
5. Record asset licences
6. Validate, then deliver

If the topic is missing, ask for it. If length, language or audience is missing, use the defaults (3 minutes, the user's language, general audience) and say so.

## 1. Format and Length

These are starting values. Adjust after hearing the real voiceover.

| Format | Duration | Voiceover words | Chapters | Scenes | TOC |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Short (9:16) | 30-60 s | 70-140 | 1 | 4-7 | No |
| Standard (16:9) | 3-5 min | 420-700 | 3 | 14-24 | Yes |
| Long (16:9) | 6-10 min | 840-1400 | 4-5 | 28-45 | Yes |

Word counts assume about 140 words per minute.

## 2. Fact Grounding

- **Factual topics:** collect 5-8 facts (3 for a Short) before scripting. Prefer primary or official sources; use Wikipedia as a starting point.
- **Motivational topics:** look up facts only when naming a study, book or real person.
- **Track sources:** give each fact an ID (`f1`, `f2`) and URL. Scenes using it list the ID in `facts`.
- **Unverified claims:** leave them out or keep them conceptual. Never invent numbers, quotes or formulas.
- **No search access:** use only the user's notes and well-established knowledge, and tell the user what needs checking.

## 3. Story Structure

**Standard and Long**
1. **Hook (0-15 s):** a contradiction, verified number or relatable dilemma. Tease the payoff.
2. **Roadmap (next 10-15 s):** 3-5 chapter titles on one board.
3. **Chapter loop:** concept, then diagram or analogy, then concrete example, then one-line takeaway.
4. **Transition:** return to the roadmap, tick the finished chapter, circle the next.
5. **Recap and close (last 30-60 s):** all takeaways on one screen, then one ending.

**Short:** hook (0-3 s), one idea, one example, payoff. No roadmap or recap.

**Ending by genre**

| Genre | Ending |
| :--- | :--- |
| Motivational, frameworks | One specific 7-day challenge |
| Science, math | One practice question |
| History, biography, geography | One reflective question or lasting impact |
| Tech | One thing to try |

## 4. Visuals and Motion

| Need | Source |
| :--- | :--- |
| Concepts, emotions | Iconify: `fluent-emoji-flat`, `noto`, `flat-color-icons`, `openmoji` |
| Math, physics | MathJax SVG, one line per beat |
| Chemistry | SmilesDrawer or `mhchem` |
| Biology | Bioicons, one labelled part at a time |
| Maps | World-Atlas TopoJSON, Historical Basemaps |
| Real people, events | Wikimedia Commons, NASA, Archive.org, Pixabay |

- Use at most 2 icons per scene, and only if they explain the narration.
- Keep 60-70% of the canvas empty.
- On-screen labels: 2-5 words. Math or list lines: 35 characters at most.
- Reveal something new every 2-4 seconds. Never show a finished diagram at once.
- Do not use the same template for 3 scenes in a row (math derivations excepted).
- Colours: green for gains, red for risks, yellow or teal for the active item.
- Save large camera moves for chapter changes and key reveals.

## 5. Asset Licences

Free to download does not mean free of conditions. Check each asset's own licence.

| Source | Condition |
| :--- | :--- |
| `fluent-emoji-flat` | MIT: keep the licence notice |
| `noto` | Check the set's licence; keep its notice |
| `openmoji` | CC BY-SA 4.0: credit in the video description; adaptations use the same licence |
| Bioicons | Differs per icon (CC0, MIT, BSD, CC BY, CC BY-SA) |
| Wikimedia Commons | Prefer CC0 or Public Domain |
| Other sources | Read the licence before use |

Prefer assets needing no on-screen or description credit. List every asset used in `credits`. If a licence is unknown, do not use the asset.

## 6. Output

First return an outline: title, hook, chapters, facts. Then generate scenes one chapter per pass, passing the outline and used IDs into each pass.

### Schema

| Field | Rule |
| :--- | :--- |
| `format` | `short`, `standard`, `long` |
| `theme` | `dot_grid`, `coral_board`, `slate_board` |
| `facts[]` | `id`, `claim`, `source` |
| `scenes[].id` | unique, such as `ch1_s1` |
| `scenes[].chapter_index` | 0-based; `-1` for hook, roadmap, recap |
| `scenes[].template` | `hook`, `toc_roadmap`, `2x2_quadrant`, `split_compare`, `itemized_math`, `timeline_pan`, `formula_derivation`, `visual_recap` |
| `camera.action` | `hold`, `zoom_in`, `zoom_out`, `pan_to` |
| `camera.target` | `canvas` or an element ID |
| `elements[]` | `id`, `kind`, `slot`, plus `text` or `asset` |
| `kind` | `label`, `shape`, `icon`, `image`, `equation`, `number` |
| `slot` | `center`, `top`, `bottom`, `left`, `right`, `top_left`, `top_right`, `bottom_left`, `bottom_right` |
| `beats[]` | `trigger_word`, `action`, `target` (element ID), `anim` |
| `action` | `show`, `highlight`, `dim`, `count`, `check`, `hide` |
| `anim` | `hand_draw`, `circle_loop`, `fade`, `pop_scale`, `slide_in`, `top_down_wipe`, `number_counter` |
| `credits[]` | `asset`, `author`, `license`, `url` |

A `number` element also needs `value`, and may have `prefix` and `suffix`.

**Timing:** do not guess milliseconds. Each `trigger_word` must appear exactly once in that scene's voiceover. The renderer gets its timestamp from the TTS or recorded audio.

**Renderer:** these names are a contract. Map them to your engine (InkMotion or other). If the user supplies an engine schema, it takes priority.

### Example

```json
{
  "title": "Effort and Direction",
  "format": "standard",
  "theme": "slate_board",
  "toc": ["Effort", "Direction", "Feedback"],
  "facts": [],
  "scenes": [
    {
      "id": "ch1_s1",
      "chapter_index": 0,
      "template": "split_compare",
      "camera": { "action": "zoom_in", "target": "canvas" },
      "voiceover": "Two students study daily. One rereads notes. The other tests herself.",
      "facts": [],
      "elements": [
        { "id": "reread", "kind": "label", "slot": "left", "text": "Rereads notes" },
        { "id": "test", "kind": "label", "slot": "right", "text": "Tests herself" }
      ],
      "beats": [
        { "trigger_word": "rereads", "action": "show", "target": "reread", "anim": "hand_draw" },
        { "trigger_word": "other", "action": "show", "target": "test", "anim": "hand_draw" },
        { "trigger_word": "tests", "action": "highlight", "target": "test", "anim": "circle_loop" }
      ]
    }
  ],
  "credits": []
}
```

## Final Checklist

Fix any failure before delivering.

- [ ] JSON parses, with no comments or trailing commas
- [ ] All IDs are unique and every target exists
- [ ] Every `trigger_word` appears exactly once in its voiceover
- [ ] Only allowed schema values are used
- [ ] Word and scene counts fit the chosen format
- [ ] Labels and lines are within limits
- [ ] Every factual claim has a source or is flagged to the user
- [ ] Every external asset is in `credits`
