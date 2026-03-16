package com.nicks.ipfsFetcher.data

import android.annotation.SuppressLint
import com.google.protobuf.CodedInputStream
import com.nicks.ipfsFetcher.CONNECT_TIMEOUT_MS
import com.nicks.ipfsFetcher.PREVIEW_BYTE_LIMIT
import com.nicks.ipfsFetcher.PREVIEW_CHAR_LIMIT
import com.nicks.ipfsFetcher.REMOTE_NODE_MULTIADDR
import com.nicks.ipfsFetcher.REMOTE_PEER_ID
import io.ipfs.cid.Cid
import io.ipfs.multiaddr.MultiAddress
import io.libp2p.core.PeerId
import io.libp2p.core.multiformats.Multiaddr
import io.libp2p.protocol.Identify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.peergos.BlockRequestAuthoriser
import org.peergos.EmbeddedIpfs
import org.peergos.HostBuilder
import org.peergos.Want
import org.peergos.blockstore.FileBlockstore
import org.peergos.config.IdentitySection
import org.peergos.protocol.dht.RamRecordStore
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.Optional
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class NabuRepository(
    private val filesDirPath: java.nio.file.Path,
) {
    data class FetchResult(
        val cid: String,
        val sizeBytes: Int,
        val contentPreview: String,
    )

    private val initMutex = Mutex()

    @Volatile
    private var ipfs: EmbeddedIpfs? = null

    val remotePeerId = PeerId.fromBase58(REMOTE_PEER_ID)

    @SuppressLint("NewApi")
    suspend fun pingNode(): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                val client = ensureIpfs()
                val startedAt = System.nanoTime()

                Identify()
                    .dial(
                        client.node,
                        Multiaddr.fromString(REMOTE_NODE_MULTIADDR),
                    ).controller
                    .orTimeout(
                        CONNECT_TIMEOUT_MS.toLong(),
                        TimeUnit.MILLISECONDS,
                    ).join()
                    .id()
                    .orTimeout(
                        CONNECT_TIMEOUT_MS.toLong(),
                        TimeUnit.MILLISECONDS,
                    ).join()

                (System.nanoTime() - startedAt) / 1_000_000
            }
        }

    suspend fun fetchCid(cidText: String): Result<FetchResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cid = parseCid(cidText)
                val client = ensureIpfs()
                val block = getBlock(client, cid)
                val content = readInlineUnixFsText(block.block) ?: block.block.toPreviewText()

                FetchResult(
                    cid = block.hash.toString(),
                    sizeBytes = block.block.size,
                    contentPreview = content,
                )
            }
        }

    private fun parseCid(cidText: String): Cid =
        try {
            Cid.decode(cidText.trim())
        } catch (_: Throwable) {
            throw IllegalArgumentException("Некорректный CID")
        }

    private fun getBlock(
        client: EmbeddedIpfs,
        cid: Cid,
    ) = client
        .getBlocks(
            listOf(Want(cid)),
            setOf(remotePeerId),
            true,
        ).firstOrNull() ?: throw IllegalStateException("Блок по этому CID не найден")

    private fun readInlineUnixFsText(bytes: ByteArray): String? {
        val input = CodedInputStream.newInstance(bytes)
        var unixFsBytes = ByteArray(0)

        while (!input.isAtEnd) {
            when (input.readTag()) {
                0 -> break
                10 -> unixFsBytes = input.readByteArray()
                else -> input.skipField(input.lastTag)
            }
        }

        if (unixFsBytes.isEmpty()) return null

        val unixFsInput = CodedInputStream.newInstance(unixFsBytes)
        var type = -1
        var data = ByteArray(0)
        while (!unixFsInput.isAtEnd) {
            when (unixFsInput.readTag()) {
                0 -> break
                8 -> type = unixFsInput.readEnum()
                18 -> data = unixFsInput.readByteArray()
                else -> unixFsInput.skipField(unixFsInput.lastTag)
            }
        }

        if (type != 0 && type != 2) return null
        if (data.isEmpty()) return null
        return data.toPreviewText()
    }

    private suspend fun ensureIpfs(): EmbeddedIpfs {
        ipfs?.let { return it }

        return initMutex.withLock {
            ipfs?.let { return@withLock it }

            val storageDir = filesDirPath.resolve("nabu-blockstore")
            Files.createDirectories(storageDir)

            val builder = HostBuilder().generateIdentity()
            val identity = IdentitySection(builder.privateKey.bytes(), builder.peerId)
            val authorizer =
                BlockRequestAuthoriser { _, _, _ ->
                    CompletableFuture.completedFuture(true)
                }

            val created =
                EmbeddedIpfs.build(
                    RamRecordStore(),
                    FileBlockstore(storageDir),
                    false,
                    listOf(MultiAddress("/ip4/0.0.0.0/tcp/0")),
                    listOf(MultiAddress(REMOTE_NODE_MULTIADDR)),
                    identity,
                    authorizer,
                    Optional.empty(),
                )

            created.start()
            ipfs = created

            return created
        }
    }
}

private fun ByteArray.toPreviewText(): String {
    if (isEmpty()) return "<empty>"

    val text = decodeUtf8OrNull()
    if (text != null && text.isMostlyReadable()) {
        return text.take(PREVIEW_CHAR_LIMIT)
    }

    return joinToString(separator = " ", limit = PREVIEW_BYTE_LIMIT, truncated = " ...") {
        "%02x".format(it)
    }
}

private fun ByteArray.decodeUtf8OrNull(): String? =
    try {
        StandardCharsets.UTF_8
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(this))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }

private fun String.isMostlyReadable(): Boolean {
    if (isBlank()) return true
    val controlCount = count { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }
    return controlCount <= length / 20
}
