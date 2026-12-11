package com.lovebrain.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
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
import com.lovebrain.app.model.BgObservationOutput
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind
import com.lovebrain.app.model.UserProfile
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
    fun `v3 ZIP restores chat order, manual fields, memory statuses, profile and shared avatar`() = runBlocking {
        val personId = PersonId("archive_person")
        val avatar = PrivateMediaKey.avatar("png")
        val imageBytes = pngBytes()
        val full = Uri.fromFile(temporary.newFile("full.zip")).toString()
        val single = Uri.fromFile(temporary.newFile("single.zip")).toString()
        val profile = UserProfile(
            name = "备份的自己", ageText = "25", city = "测试市", job = "制图员", mbti = "INTP",
            zodiac = "水瓶座", intro = "手填简介", avatarIndex = 5, photoPath = avatar,
            customOptions = mapOf("interests" to listOf("旧电影")),
            choices = mapOf("interests" to mapOf("hobbies" to listOf("旧电影")))
        )
        val memories = listOf(
            MemoryItem("M11", "2026-01-03", "约好看画展", "艺术馆", MemoryStatus.PLANNED),
            MemoryItem("M12", "2025-12-29", "看完电影", "最后一场", MemoryStatus.OCCURRED),
            MemoryItem("M13", "2026-01-07", "取消散步", "下雨", MemoryStatus.CANCELLED)
        )
        val life = listOf(LifeItem("L8", "偏好", "喜欢黄昏散步"))
        val (expected, sourceFactsToken) = withDatabase { sourceDb ->
            val sourceMedia = PrivateMediaStore(context, sourceDb)
            val sourceRepo = RoomKnowledgeRepository(sourceDb, clock, media = sourceMedia)
            File(context.filesDir, avatar).writeBytes(imageBytes)
            assertEquals(CommitResult.Success, sourceRepo.savePerson(PersonDraft(id = personId, name = "甲", photoPath = avatar), false))
            assertEquals(CommitResult.Success, sourceRepo.replaceLifeItems(personId, life))
            assertEquals(CommitResult.Success, sourceRepo.replaceMemories(personId, memories))
            assertEquals(CommitResult.Success, sourceRepo.saveSupplement(
                SupplementItem("sup_original", personId, "2026-01-01", SupplementKind.MEET, "晚饭后一起散步", now)
            ))
            assertEquals(CommitResult.Success, sourceRepo.saveSupplement(
                SupplementItem("sup_processed", personId, "2025-12-31", SupplementKind.CALL, "午休时通电话", now)
            ))
            val supplementDao = sourceDb.supplementDao()
            val sourceToken = checkNotNull(supplementDao.getById("sup_original")?.factsPendingToken)
            val processedToken = checkNotNull(supplementDao.getById("sup_processed")?.factsPendingToken)
            supplementDao.markFactsProcessed(personId.value, "sup_processed", processedToken)
            for (index in 1..2) {
                assertEquals(CommitResult.Success, sourceRepo.commitRoundAndArchive(
                    RoundContext(RoundId("round_$index"), personId),
                    listOf(CapturedMessage("a", MessageRole.OTHER, "去哪里 $index"),
                        CapturedMessage("b", MessageRole.SELF, "去艺术馆 $index")),
                    emptyList()
                ))
            }
            val person = checkNotNull(sourceDb.personDao().getById(personId.value))
            sourceDb.personDao().upsert(person.copy(
                factsCursorRoundId = "round_1",
                profileCursorRoundId = "round_2",
                scoresJson = """{"intimacy":72,"safety":60}""",
                observationJson = """{"description":"互相尊重空间","advice":"持续观察"}"""
            ))
            assertEquals(
                CommitResult.Success,
                RoomGenerationAndUsageRepository(sourceDb, clock, sourceMedia).saveProfile(profile)
            )
            val archive = PortableKnowledgeArchive(context.contentResolver, sourceRepo, sourceMedia)
            archive.exportTo(full, null)
            archive.exportTo(single, listOf(personId))
            assertNull(archive.preview(single).userProfile)
            archive.preview(full) to sourceToken
        }

        withDatabase { targetDb ->
            val targetMedia = PrivateMediaStore(context, targetDb)
            val targetRepo = RoomKnowledgeRepository(targetDb, clock, media = targetMedia)
            val archive = PortableKnowledgeArchive(context.contentResolver, targetRepo, targetMedia)
            val preview = archive.preview(full)
            assertEquals(3, preview.version)
            assertEquals(expected, preview)
            assertEquals(CommitResult.Success, archive.importFrom(full, preview))
            val detail = checkNotNull(targetRepo.getDetail(personId))
            val restoredAvatar = checkNotNull(detail.summary.photoPath)
            assertNotEquals(avatar, restoredAvatar)
            assertEquals(listOf("午休时通电话", "晚饭后一起散步"), detail.supplements.map { it.text })
            assertArrayEquals(imageBytes, targetMedia.openAvatar(restoredAvatar)?.use { it.readBytes() })
            assertEquals(2, detail.archivedRoundCount)
            assertTrue(detail.manuallyEditedFields.isNotEmpty())
            assertEquals(memories, detail.memories)
            assertEquals(life, detail.life)
            assertEquals("round_1", detail.factsCursorRoundId)
            assertEquals("round_2", detail.profileCursorRoundId)
            val pending = targetRepo.getUnprocessedEventsForFacts(personId)
            assertEquals("round_2", pending.latestRoundId)
            assertEquals(1, pending.pendingRoundCount)
            assertNotEquals(sourceFactsToken, pending.supplements.single().token)
            assertTrue(pending.events.any { it.endsWith("晚饭后一起散步") })
            assertFalse(pending.events.any { it.endsWith("午休时通电话") })
            val restored = targetRepo.exportPreparedArchive()
            val exported = expected.records.single()
            assertEquals(exported.copy(photoPath = restoredAvatar), restored.records.single())
            assertEquals(listOf(72, null, null, 60, null), restored.records.single().scores)
            assertEquals(
                BgObservationOutput(description = "互相尊重空间", advice = "持续观察"),
                restored.records.single().observationPatch
            )
            assertEquals(expected.userProfile?.updatedAtMillis, restored.userProfile?.updatedAtMillis)
            assertEquals(profile.copy(photoPath = restoredAvatar), restored.userProfile?.profile)

            assertEquals(CommitResult.Success, archive.importFrom(full, preview))
            val copy = targetDb.personDao().getAll().single { it.id != personId.value }
            val originalChats = targetDb.chatDao().getInArchiveOrder(personId.value)
            val copiedChats = targetDb.chatDao().getInArchiveOrder(copy.id)
            assertEquals(4, originalChats.size)
            assertEquals(originalChats.map { it.text }, copiedChats.map { it.text })
            assertTrue(originalChats.map { it.id }.intersect(copiedChats.map { it.id }.toSet()).isEmpty())
            assertEquals(CommitResult.Success, targetRepo.deletePerson(personId))
            assertArrayEquals(imageBytes, targetMedia.openAvatar(restoredAvatar)?.use { it.readBytes() })
            assertEquals(CommitResult.Success, RoomGenerationAndUsageRepository(targetDb, clock, targetMedia).saveProfile(profile.copy(photoPath = null)))
            assertNull(targetMedia.openAvatar(restoredAvatar))
        }
    }

    @Test
    fun `v2 ZIP skips legacy audio and a missing avatar while restoring valid attachments`() = runBlocking {
        val missing = PrivateMediaKey.avatar("png")
        val present = PrivateMediaKey.avatar("png")
        val audio = "lb_audio_fixture.wav"
        val imageBytes = pngBytes()
        val manifest = """
            {"version":2,"records":[
                {"id":"p1","name":"未找到头像","photoPath":"$missing","supplements":[
                    {"date":"2026-01-01","kind":"VOICE","text":"旧互动","audioPath":"$audio","audioMime":"audio/wav"},
                    {"date":"2026-01-02","kind":"NOTE","text":"旧随记"}]},
                {"id":"p2","name":"有头像","photoPath":"$present"}
            ]}
        """.trimIndent()
        val source = Uri.fromFile(temporary.newFile("legacy.zip").also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                listOf("manifest.json" to manifest.toByteArray(), "media/$present" to imageBytes,
                    "media/$audio" to byteArrayOf(1, 2, 3)).forEach { (entry, bytes) ->
                    zip.putNextEntry(ZipEntry(entry))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }).toString()
        withDatabase { db ->
            val media = PrivateMediaStore(context, db)
            val repo = RoomKnowledgeRepository(db, clock, media = media)
            val archive = PortableKnowledgeArchive(context.contentResolver, repo, media)
            val preview = archive.preview(source)
            assertEquals(CommitResult.Success, archive.importFrom(source, preview))
            assertNull(repo.getDetail(PersonId("p1"))?.summary?.photoPath)
            val presentKey = checkNotNull(repo.getDetail(PersonId("p2"))?.summary?.photoPath)
            assertArrayEquals(imageBytes, media.openAvatar(presentKey)?.use { it.readBytes() })
            val supplements = db.supplementDao().getForPerson("p1")
            assertEquals(listOf("旧互动", "旧随记"), supplements.map { it.text })
            assertTrue(supplements.all {
                it.kind == "other" && it.audioPath == null && it.audioMime == null && it.factsPendingToken == null
            })
            assertFalse(File(context.filesDir, "media/audio").exists())
        }
    }

    @Test
    fun `installed manifest declares no recording permission or microphone feature`() {
        val info = context.packageManager.getPackageInfo(
            context.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_CONFIGURATIONS
        )
        assertTrue(Manifest.permission.INTERNET in info.requestedPermissions.orEmpty())
        assertFalse(Manifest.permission.RECORD_AUDIO in info.requestedPermissions.orEmpty())
        assertFalse(info.reqFeatures.orEmpty().any { it.name == PackageManager.FEATURE_MICROPHONE })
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

    private fun pngBytes() = ByteArrayOutputStream().use { output ->
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        bitmap.recycle()
        output.toByteArray()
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
