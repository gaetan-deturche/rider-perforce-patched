package org.jetbrains.idea.perforce.application

import com.intellij.ide.AppLifecycleListener
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.updateSettings.impl.PluginUpdateSourceService
import com.intellij.openapi.updateSettings.impl.UpdateSettings

// Must match the stored host string exactly - no trailing slash.
private const val UPDATE_REPOSITORY =
  "https://raw.githubusercontent.com/gaetan-deturche/rider-perforce-patched/perforce-patched/updatePlugins.xml"

private val PLUGIN_ID = PluginId.getId("PerforceDirectPlugin")

// The patched build registers its own feed and makes it this plugin's update source. Both APIs live in impl
// packages: each step is isolated so a change in either cannot stop the plugin from loading.
internal class PerforcePatchedUpdateSource : AppLifecycleListener {
  override fun appStarted() {
    val log = logger<PerforcePatchedUpdateSource>()

    runCatching {
      val hosts = UpdateSettings.getInstance().storedPluginHosts
      if (UPDATE_REPOSITORY !in hosts) hosts.add(UPDATE_REPOSITORY)
    }.onFailure { log.warn("could not register the update repository", it) }

    // Deferred: during appStarted the update-source service may still be initializing (cycle exception).
    ApplicationManager.getApplication().invokeLater {
      runCatching {
        if (!PluginUpdateSourceService.isFunctionalitySupported()) return@runCatching
        val sources = PluginUpdateSourceService.getInstance()
        val current = sources.getPluginUpdateSourceId(PLUGIN_ID)
        // Marketplace is what the bundled copy gets by default; a custom source the user chose stays.
        if (current == null || current == sources.createMarketplacePluginUpdateSourceId()) {
          sources.setPluginUpdateSourceId(PLUGIN_ID, sources.createCustomRepositoryPluginUpdateSourceId(UPDATE_REPOSITORY))
        }
      }.onFailure { log.warn("could not set the plugin update source", it) }
    }
  }
}
