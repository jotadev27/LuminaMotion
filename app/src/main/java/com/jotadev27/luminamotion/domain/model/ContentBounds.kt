package com.jotadev27.luminamotion.domain.model

/**
 * The part of a video's frame that holds the actual picture, as fractions of
 * the frame (0..1, origin at the top left). Only exists for videos that carry
 * black bars *inside* the file, e.g. a horizontal clip exported as a vertical
 * video.
 */
data class ContentBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    override fun toString(): String = "$left,$top,$right,$bottom"

    companion object {
        /** Inverse of [toString]; null if [text] isn't a valid rectangle. */
        fun parse(text: String?): ContentBounds? {
            val v = text?.split(',')?.mapNotNull { it.toFloatOrNull() } ?: return null
            if (v.size != 4) return null
            return ContentBounds(v[0], v[1], v[2], v[3])
                .takeIf { it.left in 0f..it.right && it.top in 0f..it.bottom && it.right <= 1f && it.bottom <= 1f }
        }
    }
}
