package io.github.omegadestroyer.pairfree.shell

/** How this copy of Sonin was installed, which decides who may replace the program file. */
enum class InstallChannel {
    /** GitHub installer or portable copy for the current user: Sonin may swap its own exe after signature checks. */
    GITHUB_PER_USER,

    /** GitHub installer for all users: replacing the exe needs the installer and administrator approval. */
    GITHUB_ALL_USERS,

    /** Microsoft Store MSIX package: WindowsApps is read-only and the Store owns updates. */
    MICROSOFT_STORE,
}

object InstallChannels {
    /**
     * Classifies an install from facts the platform can prove. Package identity wins over every other
     * marker, because a Store package must never fall back to GitHub self-update. The WindowsApps path
     * is only a fallback for a packaged copy whose identity call failed. [installerScope] is the value
     * written by the GitHub installer ("user" or "all"); older per-user installs have no marker.
     */
    fun classify(hasPackageIdentity: Boolean, installerScope: String?, programPath: String): InstallChannel = when {
        hasPackageIdentity -> InstallChannel.MICROSOFT_STORE
        programPath.replace('/', '\\').contains("\\WindowsApps\\", ignoreCase = true) -> InstallChannel.MICROSOFT_STORE
        installerScope.equals("all", ignoreCase = true) -> InstallChannel.GITHUB_ALL_USERS
        else -> InstallChannel.GITHUB_PER_USER
    }

    /** Only a per-user GitHub copy may replace its own program file. */
    fun canSelfUpdate(channel: InstallChannel): Boolean = channel == InstallChannel.GITHUB_PER_USER

    /** Store copies do not ask GitHub about releases; all other copies may, with the user's permission. */
    fun canCheckGitHub(channel: InstallChannel): Boolean = channel != InstallChannel.MICROSOFT_STORE
}
