package com.allient.folio

/** The platform's usage statistics, implemented in Swift over Firebase. Values are short identifiers, never user text. */
interface IosAnalytics {
    val collecting: Boolean
    /** True until a person in a consent region has answered. */
    val choicePending: Boolean
    fun setEnabled(enabled: Boolean)
    fun event(name: String, key: String, value: String)
    fun screen(name: String)
}
