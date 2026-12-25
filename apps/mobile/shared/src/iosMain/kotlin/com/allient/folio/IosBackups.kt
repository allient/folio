package com.allient.folio

import com.allient.folio.home.BackupSettingsUi

/** Smart backups as the shared settings screen needs them; the files and folders are the native app's. */
interface IosBackups {
    fun state(): BackupSettingsUi
    /** [listener] runs whenever [state] changes, until it is replaced. */
    fun observe(listener: () -> Unit)
    fun enable(on: Boolean)
    fun chooseFolder()
    fun backUpNow()
    fun restore()
    fun restoreVersion(id: String)
    fun deleteVersion(id: String)
    fun keep(count: Int)
    fun export()
}
