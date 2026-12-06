package tech.xerife.teledisco.ui.nav

/** Navigation routes. */
object Routes {
    const val AUTH = "auth"
    const val DASHBOARD = "dashboard"
    const val EXPLORER = "explorer"
    const val TRANSFERS = "transfers"
    const val SETTINGS = "settings"
    const val PLAYER = "player/{fileEntryId}"

    fun player(fileEntryId: Long): String = "player/$fileEntryId"
}
