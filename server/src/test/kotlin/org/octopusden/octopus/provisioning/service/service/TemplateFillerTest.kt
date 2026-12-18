package org.octopusden.octopus.provisioning.service.service

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8

class TemplateFillerTest {
    private val filler = TemplateFiller()
    private val values = mapOf("NAME" to "demo")

    private class Item(
        val name: String,
        val content: ByteArray = ByteArray(0),
        val mode: Int = 0b110_100_100,
    )

    private fun text(
        name: String,
        content: String,
    ) = Item(name, content.toByteArray(UTF_8))

    private fun zipOf(vararg items: Item): ByteArray {
        val out = ByteArrayOutputStream()
        ZipArchiveOutputStream(out).use { zip ->
            zip.setEncoding("UTF-8")
            for (item in items) {
                val entry = ZipArchiveEntry(item.name)
                entry.unixMode = item.mode
                zip.putArchiveEntry(entry)
                zip.write(item.content)
                zip.closeArchiveEntry()
            }
        }
        return out.toByteArray()
    }

    private fun entriesOf(zip: ByteArray): List<ZipArchiveEntry> =
        ZipFile
            .builder()
            .setSeekableByteChannel(SeekableInMemoryByteChannel(zip))
            .setCharset(UTF_8)
            .get()
            .use { it.entries.toList() }

    private fun contentOf(
        zip: ByteArray,
        name: String,
    ): ByteArray =
        ZipFile.builder().setSeekableByteChannel(SeekableInMemoryByteChannel(zip)).setCharset(UTF_8).get().use { file ->
            file.getInputStream(file.getEntry(name)).use { it.readBytes() }
        }

    private fun stringOf(
        zip: ByteArray,
        name: String,
    ) = String(contentOf(zip, name), UTF_8)

    @Test
    fun `replaces a placeholder everywhere in an entry and in several entries`() {
        val result = filler.fill(zipOf(text("a.txt", "\${NAME} and \${NAME}"), text("b/c.txt", "x-\${NAME}")), values)
        assertEquals("demo and demo", stringOf(result, "a.txt"))
        assertEquals("x-demo", stringOf(result, "b/c.txt"))
    }

    @Test
    fun `keeps a placeholder that is not declared`() {
        val result = filler.fill(zipOf(text("a.txt", "\${OTHER} \${NAME} \${}")), values)
        assertEquals("\${OTHER} demo \${}", stringOf(result, "a.txt"))
    }

    @Test
    fun `copies a binary entry byte for byte`() {
        val binary = byteArrayOf(0xC3.toByte(), 0x28) + "\${NAME}".toByteArray(UTF_8)
        val result = filler.fill(zipOf(Item("bin", binary)), values)
        assertArrayEquals(binary, contentOf(result, "bin"))
    }

    @Test
    fun `substitutes a UTF-8 entry with non-ASCII text`() {
        val result = filler.fill(zipOf(text("a.txt", "Grüße \${NAME} 日本")), values)
        assertEquals("Grüße demo 日本", stringOf(result, "a.txt"))
    }

    @Test
    fun `keeps a non-ASCII entry name`() {
        val result = filler.fill(zipOf(text("dossier/été-\${NAME}.txt", "x")), values)
        assertEquals(listOf("dossier/été-\${NAME}.txt"), entriesOf(result).map { it.name })
    }

    @Test
    fun `keeps directory entries`() {
        val result = filler.fill(zipOf(Item("dir/", mode = 0b111_101_101), text("dir/a.txt", "x")), values)
        val entries = entriesOf(result)
        assertEquals(listOf("dir/", "dir/a.txt"), entries.map { it.name })
        assertTrue(entries[0].isDirectory)
    }

    @Test
    fun `keeps the mode of an executable entry`() {
        val result = filler.fill(zipOf(Item("run.sh", "echo \${NAME}".toByteArray(UTF_8), 0b111_101_101)), values)
        assertEquals(0b111_101_101, entriesOf(result).single().unixMode and 0b111_111_111)
        assertEquals("echo demo", stringOf(result, "run.sh"))
    }

    @Test
    fun `keeps a symlink and its target`() {
        val symlinkMode = 0xA000 or 0b111_111_111
        val result = filler.fill(zipOf(Item("link", "\${NAME}.txt".toByteArray(UTF_8), symlinkMode)), values)
        val entry = entriesOf(result).single()
        assertTrue(entry.isUnixSymlink)
        assertEquals("\${NAME}.txt", stringOf(result, "link"))
    }

    @Test
    fun `inserts a value literally`() {
        val result = filler.fill(zipOf(text("a.txt", "[\${NAME}]")), mapOf("NAME" to "\$1 \\ \$"))
        assertEquals("[\$1 \\ \$]", stringOf(result, "a.txt"))
    }

    @Test
    fun `keeps the content with no values`() {
        val input = zipOf(text("a.txt", "\${NAME}"), Item("bin", byteArrayOf(0xFF.toByte())))
        val result = filler.fill(input, emptyMap())
        assertEquals("\${NAME}", stringOf(result, "a.txt"))
        assertArrayEquals(byteArrayOf(0xFF.toByte()), contentOf(result, "bin"))
    }

    @Test
    fun `lists the same entry names in the same order`() {
        val input = zipOf(text("z.txt", "1"), Item("d/"), text("d/a.txt", "2"), text("b.txt", "3"))
        assertEquals(entriesOf(input).map { it.name }, entriesOf(filler.fill(input, values)).map { it.name })
    }
}
