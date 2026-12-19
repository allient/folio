package com.allient.folio

/** A new random id (UUID text) for a notebook, page, stroke or other item. */
expect fun newId(): String

/** Milliseconds since the Unix epoch. */
expect fun nowMillis(): Long
