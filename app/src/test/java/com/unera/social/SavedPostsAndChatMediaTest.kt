package com.unera.social

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.unera.social.data.ChatMediaStorageManager
import com.unera.social.data.MediaUploadHelper
import com.unera.social.model.ChatAttachment
import com.unera.social.model.Group
import com.unera.social.model.GroupPost
import com.unera.social.model.Post
import com.unera.social.model.User
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SavedPostsAndChatMediaTest {

    private lateinit var tempFilesDir: File
    private lateinit var fakeContext: FakeAppContext

    @Before
    fun setUp() {
        tempFilesDir = Files.createTempDirectory("chat_media_test").toFile()
        fakeContext = FakeAppContext(tempFilesDir)
    }

    @After
    fun tearDown() {
        tempFilesDir.deleteRecursively()
    }

    @Test
    fun receiverUnDownloadedMedia_returnsNullForZeroKbAutoFetch() {
        val remoteUrl = "https://cdn.example.com/chat/video_${System.nanoTime()}.mp4"
        // Receiver has never downloaded this attachment and has no explicit localPath
        val localFile = ChatMediaStorageManager.getLocalFile(fakeContext, remoteUrl, explicitLocalPath = null)
        assertNull("Un-downloaded receiver attachment must remain null (0 KB fetched)", localFile)
        assertFalse(ChatMediaStorageManager.isDownloaded(fakeContext, remoteUrl))
    }

    @Test
    fun senderLocalMedia_savesLocallyAndResolvesWithoutNetwork() = runBlocking {
        val sampleBytes = "feathered-local-chat-media-payload".toByteArray()
        val remoteUrl = "https://cdn.example.com/chat/voice_${System.nanoTime()}.m4a"

        val savedFile = ChatMediaStorageManager.saveBytesToLocal(
            context = fakeContext,
            bytes = sampleBytes,
            filenameHint = "voice_note.m4a",
            mimeType = "audio/mp4"
        )
        assertNotNull("Sender media must persist locally immediately", savedFile)
        assertTrue(savedFile!!.exists())
        assertEquals(sampleBytes.size.toLong(), savedFile.length())

        // Register remote URL mapping for the sender
        ChatMediaStorageManager.registerLocalFile(fakeContext, remoteUrl, savedFile)

        // Should resolve both via registered URL index and explicitLocalPath
        val resolvedByUrl = ChatMediaStorageManager.getLocalFile(fakeContext, remoteUrl)
        assertNotNull(resolvedByUrl)
        assertEquals(savedFile.absolutePath, resolvedByUrl!!.absolutePath)
        assertTrue(ChatMediaStorageManager.isDownloaded(fakeContext, remoteUrl))

        val resolvedByPath = ChatMediaStorageManager.getLocalFile(
            fakeContext,
            "https://cdn.example.com/other.m4a",
            explicitLocalPath = savedFile.absolutePath
        )
        assertNotNull(resolvedByPath)
        assertEquals(savedFile.absolutePath, resolvedByPath!!.absolutePath)
    }

    @Test
    fun deletedLocalFile_fallsBackToNullAndClearsStaleMapping() = runBlocking {
        val remoteUrl = "https://cdn.example.com/chat/stale_${System.nanoTime()}.jpg"
        val savedFile = ChatMediaStorageManager.saveBytesToLocal(
            context = fakeContext,
            bytes = byteArrayOf(1, 2, 3, 4),
            filenameHint = "photo.jpg",
            mimeType = "image/jpeg"
        )!!
        ChatMediaStorageManager.registerLocalFile(fakeContext, remoteUrl, savedFile)
        assertNotNull(ChatMediaStorageManager.getLocalFile(fakeContext, remoteUrl))

        // Delete file from disk
        assertTrue(savedFile.delete())
        val afterDelete = ChatMediaStorageManager.getLocalFile(fakeContext, remoteUrl)
        assertNull("Missing local file must return null cleanly", afterDelete)
    }

    @Test
    fun formatFileSize_formatsBytesKbMbGbCleanly() {
        assertEquals("", ChatMediaStorageManager.formatFileSize(null))
        assertEquals("", ChatMediaStorageManager.formatFileSize(0L))
        assertEquals("512 B", ChatMediaStorageManager.formatFileSize(512L))
        assertEquals("4 KB", ChatMediaStorageManager.formatFileSize(4096L))
        assertEquals("2.5 MB", ChatMediaStorageManager.formatFileSize((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.5 GB", ChatMediaStorageManager.formatFileSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun chatAttachment_defaultsAndLocalPathCopyWork() {
        val receiverAtt = ChatAttachment(
            url = "https://cdn.example.com/doc.pdf",
            fileType = "document",
            mimeType = "application/pdf",
            filename = "Contract.pdf",
            sizeBytes = 250_000L
        )
        assertNull(receiverAtt.localPath)

        val senderAtt = receiverAtt.copy(localPath = "/data/user/0/co.feathered.ap/files/chat_media/sent_1.pdf")
        assertNotNull(senderAtt.localPath)
        assertEquals(receiverAtt.url, senderAtt.url)
    }

    @Test
    fun postAndGroupPost_preserveIsSavedState() {
        val author = User(id = 7L, name = "Amina", username = "amina")
        val group = Group(id = 3L, name = "Creators", membersCount = 12)
        val groupPost = GroupPost(
            id = 55L,
            groupId = 3L,
            author = author,
            content = "Saved group post",
            isSaved = true
        )
        val converted = Post(
            id = groupPost.id,
            author = author,
            content = groupPost.content,
            isSaved = groupPost.isSaved,
            groupId = group.id,
            groupName = group.name
        )
        assertTrue(converted.isSaved)
        assertFalse(converted.copy(isSaved = false).isSaved)
    }

    @Test
    fun videoCompressionTargets_remainUntouchedAndValid() {
        val source = MediaUploadHelper.VideoSourceAnalysis(
            width = 1920,
            height = 1080,
            durationSec = 30.0,
            sourceBitrateBps = 5_000_000L,
            sourceFileSizeBytes = 18_000_000L,
            rotation = 0,
            isPortrait = false,
            isSquare = false,
            hasAudio = true
        )
        val (target1080, target720) = MediaUploadHelper.computeRenditionTargets(source)
        assertEquals(1920, target1080.targetDimensions.width)
        assertEquals(1080, target1080.targetDimensions.height)
        assertEquals(1280, target720.targetDimensions.width)
        assertEquals(720, target720.targetDimensions.height)

        val dims = MediaUploadHelper.calculateTargetDimensions(3840, 2160, 1280, 720)
        assertEquals(1280, dims.width)
        assertEquals(720, dims.height)
    }

    private class FakeAppContext(private val dir: File) : ContextWrapper(null) {
        private val prefs = mutableMapOf<String, InMemorySharedPreferences>()

        override fun getApplicationContext(): Context = this

        override fun getFilesDir(): File = dir

        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            return prefs.getOrPut(name ?: "") { InMemorySharedPreferences() }
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = (data[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = Editor(data)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private class Editor(private val backing: MutableMap<String, Any?>) : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = values?.toSet()
            }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = REMOVE_SENTINEL
            }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) backing.clear()
                for ((k, v) in pending) {
                    if (v === REMOVE_SENTINEL) backing.remove(k)
                    else backing[k] = v
                }
            }

            companion object {
                private val REMOVE_SENTINEL = Any()
            }
        }
    }
}
