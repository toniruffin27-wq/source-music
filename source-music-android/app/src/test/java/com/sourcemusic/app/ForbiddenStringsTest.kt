package com.sourcemusic.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The repo must contain no removed music provider or assistant branding. Native audio extraction is intentional. */
class ForbiddenStringsTest {
    private val banned = listOf(
        "7" + "digital", "seven" + "digital", "massive" + "music",
        "gr" + "ok", "x" + "ai",
    )
    private val exts = setOf("kt", "kts", "swift", "md", "yml", "yaml", "xml", "xcconfig", "pro", "properties", "json", "html", "js")

    @Test fun noBannedStringsAnywhereInTheRepo() {
        var root = File(System.getProperty("user.dir")!!).absoluteFile
        while (!File(root, "source-music-android").isDirectory && root.parentFile != null) root = root.parentFile!!
        assertTrue("repo root not found from " + System.getProperty("user.dir"), File(root, "source-music-android").isDirectory)
        val hits = mutableListOf<String>()
        var scanned = 0
        root.walkTopDown()
            .onEnter { it.name !in setOf(".git", "build", ".gradle", "DerivedData", ".idea", "node_modules") }
            .filter { it.isFile && it.extension in exts }
            .forEach { f ->
                scanned++
                val text = f.readText().lowercase()
                banned.forEach { b -> if (text.contains(b)) hits += f.relativeTo(root).path + " -> " + b }
            }
        assertTrue("scanned too few files: " + scanned, scanned > 20)
        assertTrue("Banned strings found: " + hits, hits.isEmpty())
    }
}
