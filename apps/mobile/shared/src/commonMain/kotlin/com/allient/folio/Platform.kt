package com.allient.folio

/** A new random id (UUID text) for a notebook, page, stroke or other item. */
expect fun newId(): String

/** Milliseconds since the Unix epoch. */
expect fun nowMillis(): Long

/** Degrees as radians. */
fun toRadians(degrees: Double): Double = degrees * (kotlin.math.PI / 180.0)
