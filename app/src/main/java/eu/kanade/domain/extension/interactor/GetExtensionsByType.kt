package eu.kanade.domain.extension.interactor

import eu.kanade.domain.extension.model.Extensions
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import exh.util.isNsfwSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import tachiyomi.domain.library.service.LibraryPreferences

class GetExtensionsByType(
    private val preferences: SourcePreferences,
    private val extensionManager: ExtensionManager,
    private val libraryPreferences: LibraryPreferences,
) {

    @Suppress("UNCHECKED_CAST")
    fun subscribe(): Flow<Extensions> {
        return combine(
            preferences.enabledLanguages().changes(),
            preferences.showNsfwSource().changes(),
            libraryPreferences.showLewd().changes(),
            extensionManager.installedExtensionsFlow,
            extensionManager.untrustedExtensionsFlow,
            extensionManager.availableExtensionsFlow,
        ) { flows ->
            val enabledLanguages = flows[0] as Set<String>
            val showNsfwSources = flows[1] as Boolean
            val showLewd = flows[2] as Boolean
            val installedExtensions = flows[3] as List<Extension.Installed>
            val untrustedExtensions = flows[4] as List<Extension.Untrusted>
            val availableExtensions = flows[5] as List<Extension.Available>
            val showNsfw = showNsfwSources && showLewd

            val (updates, installed) = installedExtensions
                .filter {
                    showNsfw ||
                        (!it.isNsfw && it.sources.none { source -> isNsfwSource(source.id, source.name, installedExtensions) })
                }
                .sortedWith(
                    compareBy<Extension.Installed> {
                        !it.isObsolete /* SY --> */ && !it.isRedundant /* SY <-- */
                    }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
                )
                .partition { it.hasUpdate }

            val untrusted = untrustedExtensions
                .filter { showNsfw || !it.isNsfw }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            val available = availableExtensions
                .filter { extension ->
                    val isNsfwAllowed = showNsfw ||
                        (!extension.isNsfw && extension.sources.none { source -> isNsfwSource(source.id, source.name, installedExtensions) })
                    isNsfwAllowed &&
                        installedExtensions.none {
                            // KMK -->
                            it.signatureHash == extension.signatureHash &&
                                // KMK <--
                                it.pkgName == extension.pkgName
                        } &&
                        untrustedExtensions.none {
                            // KMK -->
                            it.signatureHash == extension.signatureHash &&
                                // KMK <--
                                it.pkgName == extension.pkgName
                        }
                }
                .flatMap { ext ->
                    ext.sources.filter { it.lang in enabledLanguages }
                        .map {
                            ext.copy(
                                name = it.name,
                                lang = it.lang,
                                pkgName = "${ext.pkgName}-${it.id}",
                                sources = listOf(it),
                            )
                        }
                }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            Extensions(updates, installed, available, untrusted)
        }
    }
}
