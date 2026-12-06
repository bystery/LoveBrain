package com.lovebrain.app.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.media.PortableKnowledgeArchive
import com.lovebrain.app.data.media.PrivateMediaStore
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35])
class PortableKnowledgeArchiveTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val now = 1_767_225_600_000L
    private val clock = object : Clock {
        override fun wallClock() = "07:00"
        override fun today() = "2026-01-01"
        override fun epochMs() = now
    }

    @Test
    fun `ZIP restores legacy avatar and audio under new private keys and collects deleted references`() = runBlocking {
        val personId = PersonId("archive_person")
        val avatar = PrivateMediaKey.avatar("png")
        val audio = PrivateMediaKey.audio("wav")
        val imageBytes = ByteArrayOutputStream().use { output ->
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            bitmap.recycle()
            output.toByteArray()
        }
        val recordingBytes = "RIFF\u0026\u0000\u0000\u0000WAVEfmt ".toByteArray()
        val archiveFile = temporary.newFile("people.zip")
        withDatabase { sourceDb ->
            val sourceMedia = PrivateMediaStore(context, sourceDb)
            val sourceRepo = RoomKnowledgeRepository(sourceDb, clock, media = sourceMedia)
            File(context.filesDir, avatar).writeBytes(imageBytes)
            File(context.filesDir, audio).writeBytes(recordingBytes)
            assertEquals(CommitResult.Success, sourceRepo.savePerson(PersonDraft(id = personId, name = "甲", photoPath = avatar), false))
            assertEquals(CommitResult.Success, sourceRepo.saveSupplement(
                SupplementItem("sup_original", personId, "2026-01-01", SupplementKind.VOICE, "第一段录音", audio, "audio/wav", now)
            ))
            PortableKnowledgeArchive(context.contentResolver, sourceRepo, sourceMedia)
                .exportTo(Uri.fromFile(archiveFile).toString(), listOf(personId))
        }

        withDatabase { targetDb ->
            val targetMedia = PrivateMediaStore(context, targetDb)
            val targetRepo = RoomKnowledgeRepository(targetDb, clock, media = targetMedia)
            assertEquals(CommitResult.Success, targetRepo.savePerson(PersonDraft(id = personId, name = "原档案"), false))
            val archive = PortableKnowledgeArchive(context.contentResolver, targetRepo, targetMedia)
            val source = Uri.fromFile(archiveFile).toString()
            val preview = archive.preview(source)
            assertEquals(2, preview.version)
            assertEquals(CommitResult.Success, archive.importFrom(source, preview))

            assertEquals("原档案", targetRepo.getDetail(personId)?.summary?.name)
            val restored = targetDb.personDao().getAll().single { it.name == "甲" }
            val detail = checkNotNull(targetRepo.getDetail(PersonId(restored.id)))
            val restoredAvatar = checkNotNull(detail.summary.photoPath)
            val supplement = detail.supplements.single()
            val restoredAudio = checkNotNull(supplement.audioPath)
            assertNotEquals(avatar, restoredAvatar)
            assertNotEquals(audio, restoredAudio)
            assertEquals("第一段录音", supplement.text)
            assertArrayEquals(imageBytes, targetMedia.openAvatar(restoredAvatar)?.use { it.readBytes() })
            assertArrayEquals(recordingBytes, File(context.filesDir, "media/audio/$restoredAudio").readBytes())

            assertEquals(CommitResult.Success, targetRepo.deletePerson(PersonId(restored.id)))
            assertNull(targetMedia.openAvatar(restoredAvatar))
            assertFalse(File(context.filesDir, "media/audio/$restoredAudio").exists())
        }
    }

    @Test
    fun `ZIP with an unexpected traversal entry fails before inserting records`() = runBlocking {
        val archiveFile = temporary.newFile("invalid.zip")
        val manifest = """{"version":2,"records":[{"id":"p","name":"夹具"}]}"""
        ZipOutputStream(archiveFile.outputStream()).use {
            it.putNextEntry(ZipEntry("manifest.json"))
            it.write(manifest.toByteArray())
            it.closeEntry()
            it.putNextEntry(ZipEntry("media/../../unrelated"))
            it.write(1)
            it.closeEntry()
        }
        withDatabase { db ->
            val media = PrivateMediaStore(context, db)
            val repository = RoomKnowledgeRepository(db, clock, media = media)
            val archive = PortableKnowledgeArchive(context.contentResolver, repository, media)
            val source = Uri.fromFile(archiveFile).toString()
            val preview = archive.preview(source)
            val failure = try {
                archive.importFrom(source, preview)
                throw AssertionError("导入异常附件应失败")
            } catch (e: IOException) {
                e
            }
            assertTrue(failure.message.orEmpty().contains("未知或重复附件"))
            assertTrue(db.personDao().getAll().isEmpty())
        }
    }

    private suspend fun <T> withDatabase(block: suspend (LoveBrainDatabase) -> T): T {
        val db = Room.inMemoryDatabaseBuilder(context, LoveBrainDatabase::class.java).build()
        try {
            return block(db)
        } finally {
            db.close()
        }
    }
}
