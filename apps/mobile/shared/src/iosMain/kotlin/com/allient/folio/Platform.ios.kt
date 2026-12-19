package com.allient.folio

import platform.Foundation.NSDate
import platform.Foundation.NSUUID
import platform.Foundation.timeIntervalSince1970

actual fun newId(): String = NSUUID().UUIDString().lowercase()

actual fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
