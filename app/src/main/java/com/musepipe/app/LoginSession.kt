package com.musepipe.app

enum class SessionState { LoggedIn, LoginNeeded, Loading, Unknown }

object LoginSession {
    private val threadRegex = Regex("""^https://muse\.ai/thread/([A-Za-z0-9-]+)(?:[/?#].*)?$""")

    fun threadId(url: String?): String? =
        url?.trim()?.let { threadRegex.find(it)?.groupValues?.get(1) }

    fun isThreadUrl(url: String?): Boolean = threadId(url) != null

    fun isMuseUrl(url: String?): Boolean =
        url != null && (url.startsWith("https://muse.ai/") || url == "https://muse.ai")

    fun startUrl(savedChatUrl: String?): String {
        val saved = savedChatUrl?.trim().orEmpty()
        return if (isThreadUrl(saved)) saved else "https://muse.ai/"
    }

    /** Signals come from a JS probe: composer present, login text present, readyState. */
    fun classify(hasComposer: Boolean, hasLoginText: Boolean, ready: Boolean): SessionState = when {
        hasComposer -> SessionState.LoggedIn
        hasLoginText -> SessionState.LoginNeeded
        !ready -> SessionState.Loading
        else -> SessionState.Unknown
    }

    fun viewportScript(wide: Boolean): String {
        val content = if (wide) "width=1280, initial-scale=0.35" else "width=device-width, initial-scale=1"
        return "(function(){var m=document.querySelector('meta[name=viewport]');" +
            "if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}" +
            "m.content='$content';return m.content;})()"
    }

    const val CHATS_SCRIPT: String =
        "(function(){var b=document.querySelector('[data-testid=\"hatch-chat-switcher-trigger\"]," +
            "button[aria-label*=\"chat\" i],button[aria-label*=\"menu\" i]');" +
            "if(b){b.click();return 'clicked';}return 'not-found';})()"

    const val PROBE_SCRIPT: String =
        "(function(){var t=(document.body?document.body.innerText:'').toLowerCase();" +
            "var c=Boolean(document.querySelector('textarea,[contenteditable=true]');" +
            "var l=t.indexOf('log in')>=0||t.indexOf('sign in')>=0||t.indexOf('continue with')>=0;" +
            "return JSON.stringify({composer:c,login:l,ready:document.readyState==='complete'," +
            "title:document.title,url:location.href});})()"
}
