package com.musepipe.app

/** Pure safety rules: sensitive packages and actions that need user confirmation. */
object SafetyGuard {
    private val blockedPackageHints = listOf(
        "bank", "pay", "wallet", "password", "authenticator", "bkash", "nagad", "rocket",
    )
    private val riskyTapWords = listOf(
        "pay now", "send money", "transfer", "delete", "uninstall", "format",
        "factory reset", "confirm purchase", "place order", "buy now", "erase",
    )

    fun isBlockedPackage(pkg: String): Boolean =
        blockedPackageHints.any { pkg.contains(it, ignoreCase = true) }

    /** True when the user must confirm in-app before this action runs. */
    fun needsConfirm(action: PipeAction): Boolean = when (action) {
        is PipeAction.Tap -> riskyTapWords.any { action.text.contains(it, ignoreCase = true) }
        is PipeAction.TapDesc -> riskyTapWords.any { action.text.contains(it, ignoreCase = true) }
        is PipeAction.TapExact -> riskyTapWords.any { action.text.contains(it, ignoreCase = true) }
        is PipeAction.Open -> isBlockedPackage(action.pkg)
        else -> false
    }
}
