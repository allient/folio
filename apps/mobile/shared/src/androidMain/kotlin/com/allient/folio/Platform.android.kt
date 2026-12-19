package com.allient.folio

actual fun newId(): String = java.util.UUID.randomUUID().toString()

actual fun nowMillis(): Long = System.currentTimeMillis()
