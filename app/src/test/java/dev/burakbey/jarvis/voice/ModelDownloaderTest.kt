package dev.burakbey.jarvis.voice

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class ModelDownloaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun tarBz2(vararg entries: Pair<String, String?>): File {
        val f = tmp.newFile("model.tar.bz2")
        TarArchiveOutputStream(BZip2CompressorOutputStream(f.outputStream())).use { tar ->
            for ((name, content) in entries) {
                val bytes = content?.toByteArray() ?: ByteArray(0)
                tar.putArchiveEntry(TarArchiveEntry(name).apply { size = bytes.size.toLong() })
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
        }
        return f
    }

    @Test
    fun unpacksKokoroLayoutWithoutTopFolder() {
        val archive = tarBz2(
            "kokoro-int8-en-v0_19/" to null,
            "kokoro-int8-en-v0_19/voices.bin" to "v",
            "kokoro-int8-en-v0_19/model.int8.onnx" to "m",
            "kokoro-int8-en-v0_19/espeak-ng-data/" to null,
            "kokoro-int8-en-v0_19/espeak-ng-data/en_dict" to "d",
        )
        val target = File(tmp.root, "kokoro").apply { mkdirs(); resolve("old.txt").writeText("stale") }
        ModelDownloader.unpack(archive, target, ModelDownloader::openTarBz2)
        assertEquals("v", target.resolve("voices.bin").readText())
        assertEquals("d", target.resolve("espeak-ng-data/en_dict").readText())
        assertFalse("old install replaced", target.resolve("old.txt").exists())
        assertFalse("staging cleaned up", File(tmp.root, "kokoro.new").exists())
    }

    @Test
    fun rejectsPathTraversal() {
        val archive = tarBz2("top/../../evil.txt" to "x")
        val target = File(tmp.root, "kokoro").apply { mkdirs(); resolve("keep.txt").writeText("keep") }
        val failed = runCatching { ModelDownloader.unpack(archive, target, ModelDownloader::openTarBz2) }.isFailure
        assertTrue(failed)
        assertFalse(File(tmp.root.parentFile, "evil.txt").exists())
        assertTrue("existing install untouched", target.resolve("keep.txt").exists())
    }

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Serves [archive] once and installs it with the given pins; returns whether install succeeded. */
    private fun install(archive: ByteArray, sha256: String, size: Long, target: File): Boolean =
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(Buffer().write(archive)))
            val download = File(tmp.root, "model.download")
            val result = runCatching {
                ModelDownloader.install(server.url("/m.tar.bz2").toString(), sha256, size, download, target, {}, ModelDownloader::openTarBz2)
            }
            assertFalse("download removed", download.exists())
            result.isSuccess
        }

    @Test
    fun installsArchiveMatchingPins() {
        val archive = tarBz2("top/" to null, "top/tokens.txt" to "t").readBytes()
        val target = File(tmp.root, "kws")
        assertTrue(install(archive, sha256(archive), archive.size.toLong(), target))
        assertEquals("t", target.resolve("tokens.txt").readText())
    }

    @Test
    fun rejectsWrongHashWithoutUnpacking() {
        val archive = tarBz2("top/" to null, "top/tokens.txt" to "evil").readBytes()
        val target = File(tmp.root, "kws").apply { mkdirs(); resolve("tokens.txt").writeText("good") }
        assertFalse(install(archive, "0".repeat(64), archive.size.toLong(), target))
        assertEquals("existing install untouched", "good", target.resolve("tokens.txt").readText())
        assertFalse("nothing staged", File(tmp.root, "kws.new").exists())
    }

    @Test
    fun abortsDownloadLargerThanPinnedSize() {
        val archive = tarBz2("top/" to null, "top/tokens.txt" to "t").readBytes()
        val target = File(tmp.root, "kws")
        assertFalse(install(archive, sha256(archive), archive.size - 1L, target))
        assertFalse(target.exists())
    }
}
