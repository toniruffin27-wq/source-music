package com.sourcemusic.app.handoff

/** Contract with Great Source AI: cert-pinned explicit intent carrying a song search or YouTube link. */
object SongHandoff {
    const val ACTION = "com.unfiltered.chat.action.SEND_TO_MUSIC"
    const val EXTRA_QUERY = "query"
    const val EXTRA_TITLE = "title"
    const val EXTRA_AUTOSAVE = "autosave"
    const val EXTRA_SOURCE = "source"
    const val GSAI_PACKAGE = "com.unfiltered.chat"
    const val GSAI_CERT = "74e8ddb446ff9d8b98a80f271e848c950239ab4e4ff109f4c514355d0ea60683"
}
