package com.mutesee.core.source.tools

import com.mutesee.core.source.SourceEngine
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Command-line debug entry for the engine: searches all platforms and resolves the first
 * result on a few platforms that support URL resolution. Run with `./gradlew :core:source:liveProbe`.
 */
fun main(args: Array<String>) = runBlocking {
    val keyword = args.firstOrNull()?.takeIf { it.isNotBlank() } ?: "晴天"
    val outputPath = args.getOrNull(1)
    val engine = SourceEngine()
    val report = SourceProbe.run(engine, keyword)
    val pretty = SourceProbe.pretty(report)
    println(pretty)
    if (!outputPath.isNullOrBlank()) {
        File(outputPath).writeText(pretty, Charsets.UTF_8)
        println("written: $outputPath")
    }
}
