package com.primadex.drawingandstory.story

/**
 * Single-stroke vector plotter font (normalized 0..1 glyphs), ported from the
 * XY Whiteboard Story Studio web prototype so text is drawn like real strokes.
 */
typealias StrokeGlyph = List<List<Pair<Float, Float>>>

object StrokeFont {

    val glyphs: Map<Char, StrokeGlyph> = mapOf(
        'A' to listOf(listOf(0f to 1f, 0.5f to 0f, 1f to 1f), listOf(0.2f to 0.65f, 0.8f to 0.65f)),
        'B' to listOf(listOf(0f to 0f, 0f to 1f, 0.7f to 1f, 0.9f to 0.85f, 0.9f to 0.6f, 0.7f to 0.5f, 0f to 0.5f), listOf(0f to 0f, 0.65f to 0f, 0.85f to 0.12f, 0.85f to 0.38f, 0.65f to 0.5f)),
        'C' to listOf(listOf(0.95f to 0.2f, 0.75f to 0f, 0.25f to 0f, 0f to 0.25f, 0f to 0.75f, 0.25f to 1f, 0.75f to 1f, 0.95f to 0.8f)),
        'D' to listOf(listOf(0f to 0f, 0f to 1f, 0.6f to 1f, 0.95f to 0.75f, 0.95f to 0.25f, 0.6f to 0f, 0f to 0f)),
        'E' to listOf(listOf(0.9f to 0f, 0f to 0f, 0f to 1f, 0.9f to 1f), listOf(0f to 0.5f, 0.7f to 0.5f)),
        'F' to listOf(listOf(0.9f to 0f, 0f to 0f, 0f to 1f), listOf(0f to 0.5f, 0.7f to 0.5f)),
        'G' to listOf(listOf(0.95f to 0.2f, 0.75f to 0f, 0.25f to 0f, 0f to 0.25f, 0f to 0.75f, 0.25f to 1f, 0.85f to 1f, 0.95f to 0.8f, 0.95f to 0.55f, 0.55f to 0.55f)),
        'H' to listOf(listOf(0f to 0f, 0f to 1f), listOf(1f to 0f, 1f to 1f), listOf(0f to 0.5f, 1f to 0.5f)),
        'I' to listOf(listOf(0.2f to 0f, 0.8f to 0f), listOf(0.5f to 0f, 0.5f to 1f), listOf(0.2f to 1f, 0.8f to 1f)),
        'J' to listOf(listOf(0.2f to 0f, 0.9f to 0f), listOf(0.7f to 0f, 0.7f to 0.78f, 0.5f to 1f, 0.2f to 1f, 0f to 0.8f)),
        'K' to listOf(listOf(0f to 0f, 0f to 1f), listOf(0.95f to 0f, 0f to 0.55f, 0.95f to 1f)),
        'L' to listOf(listOf(0f to 0f, 0f to 1f, 0.9f to 1f)),
        'M' to listOf(listOf(0f to 1f, 0f to 0f, 0.5f to 0.6f, 1f to 0f, 1f to 1f)),
        'N' to listOf(listOf(0f to 1f, 0f to 0f, 1f to 1f, 1f to 0f)),
        'O' to listOf(listOf(0.25f to 0f, 0.75f to 0f, 1f to 0.25f, 1f to 0.75f, 0.75f to 1f, 0.25f to 1f, 0f to 0.75f, 0f to 0.25f, 0.25f to 0f)),
        'P' to listOf(listOf(0f to 1f, 0f to 0f, 0.7f to 0f, 0.95f to 0.18f, 0.95f to 0.38f, 0.7f to 0.55f, 0f to 0.55f)),
        'Q' to listOf(listOf(0.25f to 0f, 0.75f to 0f, 1f to 0.25f, 1f to 0.75f, 0.75f to 1f, 0.25f to 1f, 0f to 0.75f, 0f to 0.25f, 0.25f to 0f), listOf(0.6f to 0.7f, 1f to 1.05f)),
        'R' to listOf(listOf(0f to 1f, 0f to 0f, 0.7f to 0f, 0.95f to 0.18f, 0.95f to 0.38f, 0.7f to 0.52f, 0f to 0.52f), listOf(0.5f to 0.52f, 0.95f to 1f)),
        'S' to listOf(listOf(0.95f to 0.18f, 0.75f to 0f, 0.25f to 0f, 0f to 0.18f, 0f to 0.35f, 0.25f to 0.5f, 0.75f to 0.55f, 1f to 0.7f, 1f to 0.85f, 0.75f to 1f, 0.2f to 1f, 0f to 0.82f)),
        'T' to listOf(listOf(0f to 0f, 1f to 0f), listOf(0.5f to 0f, 0.5f to 1f)),
        'U' to listOf(listOf(0f to 0f, 0f to 0.75f, 0.25f to 1f, 0.75f to 1f, 1f to 0.75f, 1f to 0f)),
        'V' to listOf(listOf(0f to 0f, 0.5f to 1f, 1f to 0f)),
        'W' to listOf(listOf(0f to 0f, 0.22f to 1f, 0.5f to 0.45f, 0.78f to 1f, 1f to 0f)),
        'X' to listOf(listOf(0f to 0f, 1f to 1f), listOf(1f to 0f, 0f to 1f)),
        'Y' to listOf(listOf(0f to 0f, 0.5f to 0.5f, 1f to 0f), listOf(0.5f to 0.5f, 0.5f to 1f)),
        'Z' to listOf(listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f)),
        '0' to listOf(listOf(0.25f to 0f, 0.75f to 0f, 1f to 0.25f, 1f to 0.75f, 0.75f to 1f, 0.25f to 1f, 0f to 0.75f, 0f to 0.25f, 0.25f to 0f), listOf(0.15f to 0.85f, 0.85f to 0.15f)),
        '1' to listOf(listOf(0.25f to 0.2f, 0.55f to 0f, 0.55f to 1f), listOf(0.2f to 1f, 0.85f to 1f)),
        '2' to listOf(listOf(0.05f to 0.22f, 0.25f to 0f, 0.75f to 0f, 0.95f to 0.2f, 0.95f to 0.4f, 0f to 1f, 1f to 1f)),
        '3' to listOf(listOf(0.05f to 0.18f, 0.25f to 0f, 0.75f to 0f, 0.95f to 0.2f, 0.95f to 0.38f, 0.65f to 0.5f, 0.95f to 0.65f, 0.95f to 0.82f, 0.75f to 1f, 0.25f to 1f, 0.05f to 0.82f)),
        '4' to listOf(listOf(0.75f to 1f, 0.75f to 0f, 0f to 0.68f, 1f to 0.68f)),
        '5' to listOf(listOf(0.95f to 0f, 0.1f to 0f, 0.05f to 0.45f, 0.7f to 0.45f, 0.95f to 0.62f, 0.95f to 0.82f, 0.7f to 1f, 0.2f to 1f, 0f to 0.84f)),
        '6' to listOf(listOf(0.85f to 0.1f, 0.65f to 0f, 0.25f to 0f, 0f to 0.28f, 0f to 0.8f, 0.25f to 1f, 0.75f to 1f, 0.95f to 0.8f, 0.95f to 0.6f, 0.75f to 0.45f, 0.2f to 0.45f, 0f to 0.62f)),
        '7' to listOf(listOf(0f to 0f, 1f to 0f, 0.35f to 1f)),
        '8' to listOf(listOf(0.25f to 0.5f, 0.05f to 0.35f, 0.05f to 0.15f, 0.25f to 0f, 0.75f to 0f, 0.95f to 0.15f, 0.95f to 0.35f, 0.75f to 0.5f, 0.25f to 0.5f, 0f to 0.68f, 0f to 0.85f, 0.25f to 1f, 0.75f to 1f, 1f to 0.85f, 1f to 0.68f, 0.75f to 0.5f)),
        '9' to listOf(listOf(0.95f to 0.38f, 0.75f to 0.55f, 0.25f to 0.55f, 0.05f to 0.38f, 0.05f to 0.18f, 0.25f to 0f, 0.75f to 0f, 0.95f to 0.2f, 0.95f to 0.75f, 0.7f to 1f, 0.25f to 1f, 0.1f to 0.9f)),
        '.' to listOf(listOf(0.45f to 0.9f, 0.55f to 0.9f, 0.55f to 1f, 0.45f to 1f, 0.45f to 0.9f)),
        ',' to listOf(listOf(0.55f to 0.88f, 0.42f to 1.1f)),
        '!' to listOf(listOf(0.5f to 0f, 0.5f to 0.72f), listOf(0.48f to 0.9f, 0.52f to 0.9f, 0.52f to 0.98f, 0.48f to 0.98f)),
        '?' to listOf(listOf(0.1f to 0.2f, 0.3f to 0f, 0.75f to 0f, 0.95f to 0.18f, 0.95f to 0.38f, 0.5f to 0.55f, 0.5f to 0.72f), listOf(0.48f to 0.9f, 0.52f to 0.9f, 0.52f to 0.98f, 0.48f to 0.98f)),
        ':' to listOf(listOf(0.48f to 0.25f, 0.52f to 0.25f, 0.52f to 0.33f, 0.48f to 0.33f), listOf(0.48f to 0.85f, 0.52f to 0.85f, 0.52f to 0.93f, 0.48f to 0.93f)),
        '-' to listOf(listOf(0.15f to 0.5f, 0.85f to 0.5f)),
        '+' to listOf(listOf(0.15f to 0.5f, 0.85f to 0.5f), listOf(0.5f to 0.2f, 0.5f to 0.8f)),
        '/' to listOf(listOf(0.9f to 0f, 0.1f to 1f)),
        '(' to listOf(listOf(0.7f to 0f, 0.35f to 0.25f, 0.35f to 0.75f, 0.7f to 1f)),
        ')' to listOf(listOf(0.3f to 0f, 0.65f to 0.25f, 0.65f to 0.75f, 0.3f to 1f)),
        '\'' to listOf(listOf(0.5f to 0f, 0.45f to 0.28f)),
        '"' to listOf(listOf(0.35f to 0f, 0.32f to 0.25f), listOf(0.65f to 0f, 0.62f to 0.25f))
    )
}
