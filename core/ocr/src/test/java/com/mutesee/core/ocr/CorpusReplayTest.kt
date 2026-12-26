package com.mutesee.core.ocr

import org.junit.Test
import java.io.File
import java.util.Base64

class CorpusReplayTest {
    internal fun load(name: String): OcrResult {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("ocrqa/$name.tsv")) {
            "missing ocrqa/$name.tsv"
        }
        var width = 0
        var height = 0
        val blocks = ArrayList<OcrBlock>()
        var pending: OcrBlock? = null
        val symbols = ArrayList<OcrSymbol>()
        fun flush() {
            pending?.let { blocks.add(it.copy(symbols = symbols.toList())) }
            pending = null
            symbols.clear()
        }
        stream.bufferedReader(Charsets.UTF_8).forEachLine { line ->
            val p = line.split('\t')
            when (p[0]) {
                "IMAGE" -> {
                    width = p[1].toInt()
                    height = p[2].toInt()
                }
                "BLOCK" -> {
                    flush()
                    val text = String(Base64.getDecoder().decode(p[6]), Charsets.UTF_8)
                    pending = OcrBlock(
                        text = text,
                        left = p[1].toFloat(),
                        top = p[2].toFloat(),
                        right = p[3].toFloat(),
                        bottom = p[4].toFloat(),
                        confidence = p[5].toFloat(),
                    )
                }
                "SYMBOL" -> {
                    val text = String(Base64.getDecoder().decode(p[5]), Charsets.UTF_8)
                    symbols.add(OcrSymbol(text, p[1].toFloat(), p[2].toFloat(), p[3].toFloat(), p[4].toFloat()))
                }
            }
        }
        flush()
        return OcrResult(blocks, width, height)
    }

    @Test
    fun replayCorpus() {
        val dir = File("src/test/resources/ocrqa")
        val out = StringBuilder()
        dir.listFiles()?.filter { it.name.endsWith(".tsv") }?.sortedBy { it.name }?.forEach { file ->
            val name = file.nameWithoutExtension
            val result = load(name)
            val parsed = TrackParser.parse(result)
            out.append("===== $name (${result.imageWidth}x${result.imageHeight}) tracks=${parsed.tracks.size}\n")
            parsed.tracks.forEachIndexed { i, t ->
                out.append("${i + 1}\t${t.title}\t${t.artist}\t${t.album}\n")
            }
        }
        File(System.getProperty("java.io.tmpdir"), "ocrqa_parsed.txt").writeText(out.toString())
    }
}
