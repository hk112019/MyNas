package com.hang.mynas.feature.backup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPlanTest {
    private fun state(size: Long, time: Long) = BackupFileState(size, time)
    private fun record(local: BackupFileState?, remote: BackupFileState?) = BackupSyncRecord(local, remote)

    @Test
    fun `upload only pushes new and changed local files but never downloads`() {
        val cache = mapOf(
            "same.jpg" to record(state(100, 1_000), state(100, 1_000)),
            "edited.jpg" to record(state(100, 1_000), state(100, 1_000)),
            "remote-only.jpg" to record(null, state(200, 2_000)),
        )
        val local = mapOf(
            "same.jpg" to state(100, 1_000),
            "edited.jpg" to state(120, 3_000),
            "new.jpg" to state(50, 4_000),
        )
        val remote = mapOf(
            "same.jpg" to state(100, 1_000),
            "edited.jpg" to state(100, 1_000),
            "remote-only.jpg" to state(200, 2_000),
        )
        val ops = planBackupOperations(BackupDirection.UPLOAD_ONLY, local, remote, cache)
        assertEquals(
            listOf("edited.jpg" to BackupOpKind.UPLOAD, "new.jpg" to BackupOpKind.UPLOAD),
            ops.map { it.relativePath to it.kind },
        )
    }

    @Test
    fun `download only pulls new and changed remote files but never uploads`() {
        val cache = mapOf(
            "same.jpg" to record(state(100, 1_000), state(100, 1_000)),
            "edited.jpg" to record(state(100, 1_000), state(100, 1_000)),
        )
        val local = mapOf(
            "same.jpg" to state(100, 1_000),
            "edited.jpg" to state(100, 1_000),
            "local-only.jpg" to state(50, 4_000),
        )
        val remote = mapOf(
            "same.jpg" to state(100, 1_000),
            "edited.jpg" to state(140, 3_000),
            "new.jpg" to state(80, 5_000),
        )
        val ops = planBackupOperations(BackupDirection.DOWNLOAD_ONLY, local, remote, cache)
        assertEquals(
            listOf("edited.jpg" to BackupOpKind.DOWNLOAD, "new.jpg" to BackupOpKind.DOWNLOAD),
            ops.map { it.relativePath to it.kind },
        )
    }

    @Test
    fun `bidirectional picks the side that changed`() {
        val cache = mapOf(
            "unchanged.jpg" to record(state(100, 1_000), state(100, 1_000)),
            "local-edit.jpg" to record(state(100, 1_000), state(100, 1_000)),
            "remote-edit.jpg" to record(state(100, 1_000), state(100, 1_000)),
        )
        val local = mapOf(
            "unchanged.jpg" to state(100, 1_000),
            "local-edit.jpg" to state(130, 6_000),
            "remote-edit.jpg" to state(100, 1_000),
            "local-only.jpg" to state(10, 7_000),
        )
        val remote = mapOf(
            "unchanged.jpg" to state(100, 1_000),
            "local-edit.jpg" to state(100, 1_000),
            "remote-edit.jpg" to state(160, 8_000),
            "remote-only.jpg" to state(20, 9_000),
        )
        val ops = planBackupOperations(BackupDirection.BIDIRECTIONAL, local, remote, cache)
        assertEquals(
            listOf(
                "local-edit.jpg" to BackupOpKind.UPLOAD,
                "local-only.jpg" to BackupOpKind.UPLOAD,
                "remote-edit.jpg" to BackupOpKind.DOWNLOAD,
                "remote-only.jpg" to BackupOpKind.DOWNLOAD,
            ),
            ops.map { it.relativePath to it.kind },
        )
    }

    @Test
    fun `both sides changed resolves to the newer file`() {
        val cache = mapOf("a.jpg" to record(state(100, 1_000), state(100, 1_000)))
        val local = mapOf("a.jpg" to state(200, 9_000))
        val remote = mapOf("a.jpg" to state(300, 3_000))
        assertEquals(
            listOf("a.jpg" to BackupOpKind.UPLOAD),
            planBackupOperations(BackupDirection.BIDIRECTIONAL, local, remote, cache)
                .map { it.relativePath to it.kind },
        )
        val reversed = planBackupOperations(
            BackupDirection.BIDIRECTIONAL,
            mapOf("a.jpg" to state(200, 2_000)),
            mapOf("a.jpg" to state(300, 9_000)),
            cache,
        )
        assertEquals(listOf("a.jpg" to BackupOpKind.DOWNLOAD), reversed.map { it.relativePath to it.kind })
    }

    @Test
    fun `deletions are not propagated and unchanged files produce no operations`() {
        val cache = mapOf(
            "gone-locally.jpg" to record(state(100, 1_000), state(100, 1_000)),
            "gone-remotely.jpg" to record(state(100, 1_000), state(100, 1_000)),
            "same.jpg" to record(state(100, 1_000), state(100, 1_100)),
        )
        val local = mapOf("gone-remotely.jpg" to state(100, 1_000), "same.jpg" to state(100, 1_000))
        val remote = mapOf("gone-locally.jpg" to state(100, 1_000), "same.jpg" to state(100, 1_100))
        assertEquals(
            listOf("gone-locally.jpg" to BackupOpKind.DOWNLOAD, "gone-remotely.jpg" to BackupOpKind.UPLOAD),
            planBackupOperations(BackupDirection.BIDIRECTIONAL, local, remote, cache)
                .map { it.relativePath to it.kind },
        )
        assertEquals(
            emptyList<BackupOperation>(),
            planBackupOperations(
                BackupDirection.UPLOAD_ONLY,
                mapOf("same.jpg" to state(100, 1_000)),
                mapOf("same.jpg" to state(100, 1_100)),
                mapOf("same.jpg" to record(state(100, 1_000), state(100, 1_100))),
            ),
        )
    }

    @Test
    fun `content fingerprint depends on bytes and size not on timestamps`() {
        val content = ByteArray(64) { it.toByte() }
        val fp = fingerprintOf(content, content.size.toLong())
        assertEquals(fp, fingerprintOf(content.copyOf(), content.size.toLong()))
        assertTrue(fp.isNotBlank())
        assertNotEquals(fp, fingerprintOf(content.copyOf().also { it[0] = 99 }, content.size.toLong()))
        assertNotEquals(fp, fingerprintOf(content, content.size.toLong() + 1))
        assertEquals("", fingerprintOf(null, 10))
    }

    @Test
    fun `identical content is skipped even with no cache or different timestamps`() {
        val local = mapOf("photo.jpg" to state(100, 9_000))
        val remote = mapOf("photo.jpg" to state(100, 1_000))
        val localFp = mapOf("photo.jpg" to "abc123")
        val remoteFp = mapOf("photo.jpg" to "abc123")
        BackupDirection.values().forEach { direction ->
            assertEquals(
                "direction $direction should skip identical content",
                emptyList<BackupOperation>(),
                planBackupOperations(direction, local, remote, emptyMap(), localFp, remoteFp),
            )
        }
    }

    @Test
    fun `deletion propagation is off by default`() {
        val cache = mapOf("gone.jpg" to record(state(100, 1_000), state(100, 1_000)))
        assertEquals(
            emptyList<BackupOperation>(),
            planDeletionOperations(
                BackupDirection.BIDIRECTIONAL, emptyMap(), mapOf("gone.jpg" to state(100, 1_000)), cache, false,
            ),
        )
    }

    @Test
    fun `two way deletion follows synced files only`() {
        val cache = mapOf(
            "gone-locally.jpg" to record(state(100, 1_000), state(100, 1_000)),
            "gone-remotely.jpg" to record(state(100, 1_000), state(100, 1_000)),
            "never-synced.jpg" to record(null, state(50, 2_000)),
        )
        val local = mapOf("gone-remotely.jpg" to state(100, 1_000))
        val remote = mapOf("gone-locally.jpg" to state(100, 1_000), "never-synced.jpg" to state(50, 2_000))
        assertEquals(
            listOf(
                "gone-locally.jpg" to BackupOpKind.DELETE_REMOTE,
                "gone-remotely.jpg" to BackupOpKind.DELETE_LOCAL,
            ),
            planDeletionOperations(BackupDirection.BIDIRECTIONAL, local, remote, cache, true)
                .map { it.relativePath to it.kind },
        )
    }

    @Test
    fun `one way deletion only propagates from the source side`() {
        val cache = mapOf(
            "gone-locally.jpg" to record(state(100, 1_000), state(100, 1_000)),
            "gone-remotely.jpg" to record(state(100, 1_000), state(100, 1_000)),
        )
        val local = mapOf("gone-remotely.jpg" to state(100, 1_000))
        val remote = mapOf("gone-locally.jpg" to state(100, 1_000))
        assertEquals(
            listOf("gone-locally.jpg" to BackupOpKind.DELETE_REMOTE),
            planDeletionOperations(BackupDirection.UPLOAD_ONLY, local, remote, cache, true)
                .map { it.relativePath to it.kind },
        )
        assertEquals(
            listOf("gone-remotely.jpg" to BackupOpKind.DELETE_LOCAL),
            planDeletionOperations(BackupDirection.DOWNLOAD_ONLY, local, remote, cache, true)
                .map { it.relativePath to it.kind },
        )
    }

    @Test
    fun `deletion takes priority over pulling the missing side back`() {
        val cache = mapOf("gone.jpg" to record(state(100, 1_000), state(100, 1_000)))
        val remote = mapOf("gone.jpg" to state(100, 1_000))
        assertEquals(
            emptyList<BackupOperation>(),
            planBackupOperations(
                BackupDirection.BIDIRECTIONAL, emptyMap(), remote, cache,
                suppressedKeys = setOf("gone.jpg"),
            ),
        )
    }

    @Test
    fun `different content is still transferred`() {
        val local = mapOf("photo.jpg" to state(100, 9_000))
        val remote = mapOf("photo.jpg" to state(100, 1_000))
        assertEquals(
            listOf("photo.jpg" to BackupOpKind.UPLOAD),
            planBackupOperations(
                BackupDirection.UPLOAD_ONLY, local, remote, emptyMap(),
                mapOf("photo.jpg" to "local-hash"), mapOf("photo.jpg" to "remote-hash"),
            ).map { it.relativePath to it.kind },
        )
    }
}
