package org.octopusden.octopus.provisioning.service.service

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel
import org.springframework.stereotype.Service
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** Fills the `${NAME}` placeholders of a template zip. */
@Service
class TemplateFiller {
    /**
     * Returns [zip] with every `${NAME}` replaced by `values[NAME]`, in the entries that are strict UTF-8 text.
     * Other `${...}` stay as they are; so do binary entries, symlinks, entry names, order and unix modes.
     */
    fun fill(
        zip: ByteArray,
        values: Map<String, String>,
    ): ByteArray {
        val result = ByteArrayOutputStream()
        ZipFile.builder().setSeekableByteChannel(SeekableInMemoryByteChannel(zip)).setCharset(StandardCharsets.UTF_8).get().use { source ->
            ZipArchiveOutputStream(result).use { target ->
                target.setEncoding(StandardCharsets.UTF_8.name())
                for (entry in source.entries) {
                    val content = source.getInputStream(entry).use { it.readBytes() }
                    target.putArchiveEntry(copyOf(entry))
                    target.write(if (entry.isDirectory || entry.isUnixSymlink) content else substitute(content, values))
                    target.closeArchiveEntry()
                }
            }
        }
        return result.toByteArray()
    }

    private fun copyOf(entry: ZipArchiveEntry): ZipArchiveEntry {
        val copy = ZipArchiveEntry(entry.name)
        copy.unixMode = entry.unixMode
        return copy
    }

    private fun substitute(
        content: ByteArray,
        values: Map<String, String>,
    ): ByteArray {
        val text = decodeUtf8(content) ?: return content
        return PLACEHOLDER.replace(text) { values[it.groupValues[1]] ?: it.value }.toByteArray(StandardCharsets.UTF_8)
    }

    private fun decodeUtf8(content: ByteArray): String? =
        try {
            StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(content))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }

    private companion object {
        val PLACEHOLDER = Regex("""\$\{([^}]*)}""")
    }
}
