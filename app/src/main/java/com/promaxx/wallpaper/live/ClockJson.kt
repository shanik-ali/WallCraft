package com.promaxx.wallpaper.live

import org.json.JSONArray
import org.json.JSONObject

// Saving and loading the clock settings as JSON. Kept apart from ClockModel.kt so that file has no Android classes.
// Numbers that are not finite (NaN, infinity) would make JSONObject throw, so they are replaced by a default when saving,
// and every number read back is kept inside a sane range.

private fun JSONObject.putF(key: String, v: Float, fallback: Float): JSONObject = put(key, v.finiteOr(fallback).toDouble())

private fun partJson(ps: PartStyle): JSONObject = JSONObject()
    .put("color", ps.color).put("outline", ps.outline).put("visible", ps.visible)
    .put("font", ps.font ?: "")
    .putF("scale", ps.scale, 1f).putF("dx", ps.dx, 0f).putF("dy", ps.dy, 0f).putF("rot", ps.rot, 0f).putF("spacing", ps.spacing, 0f)
    .put("fx", ps.effect.id).put("c2", ps.color2).putF("fxs", ps.strength, 0.6f)

private fun partFrom(j: JSONObject?): PartStyle {
    if (j == null) return PartStyle()
    val d = PartStyle()
    val font = j.optString("font", "")
    return PartStyle(
        color = j.optInt("color", d.color),
        outline = j.optBoolean("outline", false),
        visible = j.optBoolean("visible", true),
        font = if (font.isBlank()) null else font,
        scale = j.optDouble("scale", 1.0).toFloat().finiteOr(1f).coerceIn(0.1f, 8f),
        dx = j.optDouble("dx", 0.0).toFloat().finiteOr(0f).coerceIn(-20f, 20f),
        dy = j.optDouble("dy", 0.0).toFloat().finiteOr(0f).coerceIn(-20f, 20f),
        rot = j.optDouble("rot", 0.0).toFloat().finiteOr(0f),
        spacing = j.optDouble("spacing", 0.0).toFloat().finiteOr(0f).coerceIn(-0.5f, 2f),
        effect = Effect.fromId(j.optString("fx", "")),
        color2 = j.optInt("c2", d.color2),
        strength = j.optDouble("fxs", 0.6).toFloat().finiteOr(0.6f).coerceIn(0f, 1f),
    )
}

fun ClockSettings.toJson(): String {
    val o = JSONObject()
    o.putF("x", x, 0.5f).putF("y", y, 0.26f).putF("size", size, 0.12f)
    o.putF("rotation", rotation, 0f).putF("sx", stretchX, 1f).putF("sy", stretchY, 1f)
    o.put("style", style).put("font", font).putF("spacing", spacing, 0f).put("captionText", captionText).put("num", numerals.name).put("dfmt", dateFormat).put("plain", plainBackground)
    for (p in ClockPart.values()) {
        if (p.captionIndex > 0 && p.captionIndex - 1 !in moreCaptions.indices) continue     // a caption that was never added
        val j = partJson(part(p))
        if (p.captionIndex > 0) j.put("text", captionText(p))
        o.put(p.id, j)
    }
    return o.toString()
}

fun ClockSettings.Companion.fromJson(s: String?): ClockSettings {
    if (s.isNullOrBlank()) return ClockSettings()
    return try {
        val o = JSONObject(s)
        val d = ClockSettings()
        val extras = ArrayList<Caption>()
        for (i in 1 until MAX_CAPTIONS) {
            val p = ClockPart.caption(i) ?: break
            val j = o.optJSONObject(p.id) ?: break            // captions are added in order, so the first gap ends the list
            extras.add(Caption(j.optString("text", ""), partFrom(j)))
        }
        ClockSettings(
            x = o.optDouble("x", d.x.toDouble()).toFloat().finiteOr(d.x).coerceIn(0f, 1f),
            y = o.optDouble("y", d.y.toDouble()).toFloat().finiteOr(d.y).coerceIn(0f, 1f),
            size = o.optDouble("size", d.size.toDouble()).toFloat().finiteOr(d.size).coerceIn(0.03f, 0.5f),
            rotation = o.optDouble("rotation", 0.0).toFloat().finiteOr(0f),
            stretchX = o.optDouble("sx", 1.0).toFloat().finiteOr(1f).coerceIn(0.3f, 4f),
            stretchY = o.optDouble("sy", 1.0).toFloat().finiteOr(1f).coerceIn(0.3f, 4f),
            style = StyleIds.migrate(o.optString("style", d.style), ClockStyles.all.map { it.id }.toSet(), d.style),
            font = o.optString("font", d.font),
            spacing = o.optDouble("spacing", 0.0).toFloat().finiteOr(0f),
            face = partFrom(o.optJSONObject(ClockPart.FACE.id)),
            hour = partFrom(o.optJSONObject(ClockPart.HOUR.id)),
            minute = partFrom(o.optJSONObject(ClockPart.MINUTE.id)),
            date = partFrom(o.optJSONObject(ClockPart.DATE.id)),
            caption = partFrom(o.optJSONObject(ClockPart.CAPTION.id)),
            captionText = o.optString("captionText", ""),
            numerals = try { Numerals.valueOf(o.optString("num", "WESTERN")) } catch (e: Exception) { Numerals.WESTERN },
            plainBackground = o.optBoolean("plain", false),
            dateFormat = o.optString("dfmt", "").takeIf { id -> DateFormats.all.any { it.id == id } } ?: "",
            moreCaptions = extras,
        )
    } catch (e: Exception) {
        ClockSettings()
    }
}
