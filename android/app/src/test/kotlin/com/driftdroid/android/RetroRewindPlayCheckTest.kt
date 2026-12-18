package com.driftdroid.android

import com.driftdroid.android.RetroRewindCatalog.DeltaVerdict
import com.driftdroid.android.RetroRewindCatalog.PlayCheck
import com.driftdroid.android.RetroRewindCatalog.Release
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/**
 * The look at Retro Rewind's releases before a race (error 22010 is Retro WFC turning an older
 * release away), and the zip index reader that lets it judge an update without downloading it.
 */
class RetroRewindPlayCheckTest {
    @After
    fun forget() {
        RetroRewindCatalog.gamePackCodePulSha256 = null
        RetroRewindCatalog.forgetPlayCheck()
    }

    // --- Deciding what to do before a race ---

    private fun releases(vararg versions: String) =
        versions.map { Release(it, "https://cdn.update.rwfc.net/RetroRewind/zip/$it.zip") }

    private fun judged(verdicts: Map<String, DeltaVerdict>): (Release) -> DeltaVerdict = { release ->
        verdicts[release.version] ?: throw AssertionError("${release.version} shouldn't need looking at")
    }

    @Test
    fun nothingNewerMeansPlay() {
        val check = RetroRewindCatalog.checkBeforePlay("6.14.3", releases("6.13.5", "6.14.0", "6.14.3"), inspect = judged(emptyMap()))
        assertEquals(PlayCheck.UpToDate, check)
    }

    @Test
    fun newerTracksOnTheSameCodeAreTakenFirst() {
        val check =
            RetroRewindCatalog.checkBeforePlay(
                "6.14.3",
                releases("6.14.0", "6.14.3", "6.14.4", "6.14.5"),
                inspect = judged(mapOf("6.14.5" to DeltaVerdict.AssetsOnly, "6.14.4" to DeltaVerdict.AssetsOnly)),
            )
        assertEquals("6.14.5", (check as PlayCheck.Update).target.version)
        assertNull(check.blocked)
    }

    /** What happened on 2026-12-17: 6.14.0 brought new code and 6.14.3 only tracks on top of it,
     * over an install of 6.13.5 - so nothing could be taken, and online races failed with 22010. */
    @Test
    fun tracksOnTopOfNewCodeNeedAGamePack() {
        val check =
            RetroRewindCatalog.checkBeforePlay(
                "6.13.5",
                releases("6.13.4", "6.13.5", "6.14.0", "6.14.3"),
                inspect = judged(mapOf("6.14.3" to DeltaVerdict.AssetsOnly, "6.14.0" to DeltaVerdict.UnsupportedCodeChange("e".repeat(64)))),
            )
        assertEquals(PlayCheck.NeedsGamePack("6.14.3"), check)
    }

    @Test
    fun aGamePackForTheNewCodeTurnsThatIntoAnUpdate() {
        val check =
            RetroRewindCatalog.checkBeforePlay(
                "6.13.5",
                releases("6.13.5", "6.14.0", "6.14.3"),
                inspect = judged(mapOf("6.14.3" to DeltaVerdict.AssetsOnly, "6.14.0" to DeltaVerdict.SupportedCodeChange)),
            )
        assertEquals(PlayCheck.Update(releases("6.14.3").single(), null), check)
    }

    @Test
    fun whatStillRunsIsTakenAndTheRestIsNamed() {
        val check =
            RetroRewindCatalog.checkBeforePlay(
                "6.14.3",
                releases("6.14.3", "6.14.4", "6.15.0"),
                inspect = judged(mapOf("6.15.0" to DeltaVerdict.UnsupportedCodeChange("e".repeat(64)), "6.14.4" to DeltaVerdict.AssetsOnly)),
            )
        assertEquals(PlayCheck.Update(releases("6.14.4").single(), "6.15.0"), check)
    }

    @Test
    fun anUnreadableArchiveOrTooManyReleasesMeansJustPlay() {
        val failed =
            RetroRewindCatalog.checkBeforePlay("6.14.3", releases("6.14.3", "6.14.4"), inspect = judged(mapOf("6.14.4" to DeltaVerdict.Failed("timeout"))))
        assertEquals(PlayCheck.Unknown("timeout"), failed)
        val many = releases(*Array(12) { "6.15.$it" })
        assertTrue(RetroRewindCatalog.checkBeforePlay("6.14.3", many, maxProbes = 8, inspect = judged(emptyMap())) is PlayCheck.Unknown)
    }

    // --- Reading a zip from its index ---

    private class Built(val bytes: ByteArray, val codePul: ByteArray)

    private fun buildZip(comment: String? = null, storedCode: Boolean = false): Built {
        val random = Random(22010)
        val codePul = ByteArray(300_000) { (it % 251).toByte() }.also { for (i in 0 until it.size step 7) it[i] = random.nextInt().toByte() }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("RetroRewind6/"))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("RetroRewind6/Tracks/track.szs"))
            zip.write(random.nextBytes(50_000))
            zip.closeEntry()
            val entry = ZipEntry("RetroRewind6/Binaries/Code.pul")
            if (storedCode) {
                entry.method = ZipEntry.STORED
                entry.size = codePul.size.toLong()
                entry.crc = CRC32().apply { update(codePul) }.value
            }
            zip.putNextEntry(entry)
            zip.write(codePul)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("RetroRewind6/version.txt"))
            zip.write("6.14.3".toByteArray())
            zip.closeEntry()
            if (comment != null) zip.setComment(comment)
        }
        return Built(out.toByteArray(), codePul)
    }

    /** Same steps as RetroRewindCatalog.codePulByRange, with byte ranges cut from memory. */
    private fun codePulFromParts(zip: ByteArray): ByteArray? {
        val tailStart = maxOf(0L, zip.size - ZipIndex.TAIL_BYTES).toInt()
        val directory = ZipIndex.locate(zip.copyOfRange(tailStart, zip.size), tailStart.toLong()) ?: return null
        val listing = zip.copyOfRange(directory.offset.toInt(), (directory.offset + directory.size).toInt())
        val entries = ZipIndex.entries(listing) ?: return null
        assertEquals(directory.entries, entries.size)
        val entry = entries.first { it.name.endsWith("Binaries/Code.pul") }
        val local = zip.copyOfRange(entry.localOffset.toInt(), zip.size)
        return ZipIndex.extract(local, entry)
    }

    @Test
    fun codePulComesOutOfTheIndexWhole() {
        for (built in listOf(buildZip(), buildZip(storedCode = true), buildZip(comment = "PK\u0005\u0006 looks like an end record"))) {
            assertArrayEquals(built.codePul, codePulFromParts(built.bytes))
        }
    }

    @Test
    fun aDamagedFileIsRefused() {
        val built = buildZip()
        val directory = ZipIndex.locate(built.bytes, 0L)!!
        val listing = built.bytes.copyOfRange(directory.offset.toInt(), (directory.offset + directory.size).toInt())
        val entry = ZipIndex.entries(listing)!!.first { it.name.endsWith("Code.pul") }
        val local = built.bytes.copyOfRange(entry.localOffset.toInt(), built.bytes.size)
        // One byte off in the data: the CRC no longer matches.
        val start = ZipIndex.dataStart(local)!!
        local[start + 10] = (local[start + 10] + 1).toByte()
        assertNull(ZipIndex.extract(local, entry))
        // Cut short: not enough data for the entry.
        assertNull(ZipIndex.extract(local.copyOf(start + 20), entry))
        // Not a zip at all.
        assertNull(ZipIndex.locate(ByteArray(4096) { 7 }, 0L))
    }

    // --- The real server (opt in: DRIFTDROID_RR_NET=1) ---

    /** Reads the live release list and judges the newest releases from their indexes. With
     * DRIFTDROID_PACK_CODE set to a game pack's retroRewindCodeSha256, it also checks that the
     * pack's code turns up as supported. */
    @Test
    fun liveReleasesAreJudgedFromTheirIndexes() {
        assumeTrue(System.getenv("DRIFTDROID_RR_NET") == "1")
        System.getenv("DRIFTDROID_PACK_CODE")?.let { RetroRewindCatalog.gamePackCodePulSha256 = it }
        val releases = RetroRewindCatalog.fetchReleases().getOrThrow()
        val newest = RetroRewindCatalog.newest(releases)!!
        for (release in RetroRewindCatalog.atOrBelow(releases, newest.version).take(3)) {
            val started = System.nanoTime()
            val verdict = RetroRewindCatalog.inspectDelta(release)
            val ms = (System.nanoTime() - started) / 1_000_000
            println("live: ${release.version} -> $verdict in $ms ms")
            assertTrue("${release.version}: $verdict", verdict !is DeltaVerdict.Failed)
            assertTrue("${release.version} took $ms ms: the index should be enough", ms < 20_000)
        }
        val check = RetroRewindCatalog.checkBeforePlay("6.13.5", releases)
        println("live: from 6.13.5 -> $check")
        assertNotNull(check)
    }
}
