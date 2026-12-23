package com.allient.folio

import platform.Foundation.NSTemporaryDirectory

/** The archive reader and writer over the app's own folders. */
fun IosArchives(media: String = documentsPath("media"), scratch: String = NSTemporaryDirectory() + "folio-archive") = FolioArchives(media, scratch)
