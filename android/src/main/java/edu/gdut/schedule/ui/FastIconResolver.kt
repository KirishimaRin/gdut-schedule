package edu.gdut.schedule.ui

import androidx.compose.ui.graphics.vector.ImageVector
import io.github.neoruaa.glasmio.icons.GlasmioIconResolver
import io.github.neoruaa.glasmio.icons.MaterialGlasmioIconResolver

/**
 * Synchronous in-memory vector icon resolver for GlasmioIconProvider.
 * Delegates to Glasmio's built-in MaterialGlasmioIconResolver as a distinct resolver instance
 * so SfIcon resolves every glyph synchronously in memory without ever touching the excluded
 * 72 MB sfcompose .sfc catalog (cutting APK size ~90% & .apk mmap RAM ~30 MB).
 */
object FastIconResolver : GlasmioIconResolver {
    private val aliases = mapOf(
        "calendar.day.timeline.left" to "list.bullet",
        "calendar.badge.clock" to "calendar",
    )

    override fun resolve(systemName: String): ImageVector? {
        val mapped = aliases[systemName] ?: systemName
        MaterialGlasmioIconResolver.resolve(mapped)?.let { return it }
        if (mapped.endsWith(".fill")) {
            MaterialGlasmioIconResolver.resolve(mapped.removeSuffix(".fill"))?.let { return it }
        }
        return MaterialGlasmioIconResolver.resolve("circle")
    }
}
