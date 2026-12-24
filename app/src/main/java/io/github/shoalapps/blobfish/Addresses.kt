package io.github.shoalapps.blobfish

/**
 * Where the project lives online. Each build takes the GitHub owner from the repository that built
 * it, so renaming the organisation needs only a new build. GitHub redirects the old github.com
 * links, but not the old website, so nothing here spells the owner out.
 */
object Addresses {
    const val OWNER = BuildConfig.GITHUB_OWNER
    const val REPO = "https://github.com/$OWNER/butterflyfish"
    const val INSTALLER_APK = "https://github.com/$OWNER/shoal/releases/latest/download/Shoal.apk"
    val site = "https://${OWNER.lowercase()}.github.io"
}
