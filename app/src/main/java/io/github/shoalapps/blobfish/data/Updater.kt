package io.github.shoalapps.blobfish.data

import io.github.shoalapps.common.update.GitHubUpdater

/** Keeps CuttleFeed up to date from its GitHub Releases, with the shared Shoal library's updater. */
object Updater : GitHubUpdater(io.github.shoalapps.blobfish.Addresses.REPO, "CuttleFeed.apk")
