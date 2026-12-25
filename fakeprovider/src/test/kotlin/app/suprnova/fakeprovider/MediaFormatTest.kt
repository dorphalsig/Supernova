package app.suprnova.fakeprovider

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The stream files keep the format that players take on an emulator: H.264 Constrained Baseline,
 * level 1.2, 4:2:0, progressive, 320 x 180 at 25 frames a second with a key frame each second, and
 * AAC LC at 44.1 kHz mono.
 */
class MediaFormatTest {
    private class Pes(val pid: Int, val pts: Long, val data: ByteArray)

    /** The PES packets of one clip. */
    private fun units(radio: Boolean): List<Pes> {
        val open = HashMap<Int, Pair<Long, java.io.ByteArrayOutputStream>>()
        val done = ArrayList<Pes>()
        fun close(pid: Int) = open.remove(pid)?.let { done.add(Pes(pid, it.first, it.second.toByteArray())) }
        for (i in 0L until Media.SEGMENTS) {
            val data = Media.segment(radio, i)
            for (at in data.indices step 188) {
                val pid = (data[at + 1].toInt() and 0x1f shl 8) or (data[at + 2].toInt() and 0xff)
                var p = at + 4
                if (data[at + 3].toInt() and 0x20 != 0) p += 1 + (data[at + 4].toInt() and 0xff)
                if (data[at + 1].toInt() and 0x40 != 0) {
                    close(pid)
                    // Tables such as PAT and PMT start without the PES prefix.
                    if (data[p].toInt() != 0 || data[p + 1].toInt() != 0 || data[p + 2].toInt() != 1) continue
                    fun b(n: Int) = data[p + 9 + n].toLong() and 0xff
                    val pts = (b(0) and 0x0e shl 29) or (b(1) shl 22) or (b(2) and 0xfe shl 14) or (b(3) shl 7) or (b(4) shr 1)
                    val body = p + 9 + (data[p + 8].toInt() and 0xff)
                    open[pid] = pts to java.io.ByteArrayOutputStream().apply { write(data, body, at + 188 - body) }
                } else {
                    open[pid]?.second?.write(data, p, at + 188 - p)
                }
            }
        }
        open.keys.toList().forEach { close(it) }
        return done
    }

    private fun isVideo(unit: Pes) = unit.data.size > 4 && unit.data[0].toInt() == 0 && unit.data[1].toInt() == 0

    private fun isAudio(unit: Pes) = unit.data[0] == 0xff.toByte() && unit.data[1].toInt() and 0xf0 == 0xf0

    /** The NAL units of an Annex B stream, without their start codes. */
    private fun nals(data: ByteArray): List<ByteArray> {
        val starts = (0..data.size - 4).filter { data[it].toInt() == 0 && data[it + 1].toInt() == 0 && data[it + 2].toInt() == 1 }
        return starts.mapIndexed { i, start -> data.copyOfRange(start + 3, starts.getOrElse(i + 1) { data.size }) }
    }

    private class Bits(private val data: ByteArray) {
        private var at = 0
        fun read(count: Int): Int = (0 until count).fold(0) { value, _ ->
            val bit = data[at / 8].toInt() shr (7 - at % 8) and 1
            at++
            value shl 1 or bit
        }

        /** An unsigned Exp-Golomb number. */
        fun number(): Int {
            var zeros = 0
            while (read(1) == 0) zeros++
            return (1 shl zeros) - 1 + read(zeros)
        }
    }

    @Test
    fun videoKeepsItsFormat() {
        val video = units(radio = false).filter(::isVideo)
        val sps = Bits(video.flatMap { nals(it.data) }.first { it[0].toInt() and 0x1f == 7 })
        sps.read(8)
        assertEquals("Baseline profile", 66, sps.read(8))
        assertEquals("constrained", 1, sps.read(8) shr 6 and 1)
        assertEquals("level 1.2", 12, sps.read(8))
        // Baseline has no chroma or bit depth fields: it is always 8-bit 4:2:0.
        sps.number() // parameter set id
        sps.number() // frame number bits
        when (sps.number()) { // picture order type
            0 -> sps.number()
            2 -> Unit
            else -> error("unexpected picture order type")
        }
        sps.number() // reference frames
        sps.read(1)
        val width = (sps.number() + 1) * 16
        val height = (sps.number() + 1) * 16
        assertEquals("progressive", 1, sps.read(1))
        sps.read(1)
        assertEquals("cropped", 1, sps.read(1))
        val (left, right, top, bottom) = List(4) { sps.number() * 2 }
        assertEquals(320 to 180, width - left - right to height - top - bottom)

        assertEquals("25 frames a second", List(video.size - 1) { 3600L }, video.map { it.pts }.sorted().zipWithNext { a, b -> b - a })
        val keys = video.filter { unit -> nals(unit.data).any { it[0].toInt() and 0x1f == 5 } }.map { it.pts }
        assertEquals("a key frame each second", List(9) { 90_000L }, keys.zipWithNext { a, b -> b - a })
    }

    @Test
    fun audioKeepsItsFormat() {
        for ((radio, tracks) in listOf(false to 2, true to 1)) {
            val audio = units(radio).filter(::isAudio)
            assertEquals("audio tracks", tracks, audio.map { it.pid }.distinct().size)
            for (unit in audio) {
                assertEquals("AAC LC", 1, unit.data[2].toInt() and 0xc0 shr 6)
                assertEquals("44.1 kHz", 4, unit.data[2].toInt() and 0x3c shr 2)
                assertEquals("mono", 1, (unit.data[2].toInt() and 1 shl 2) or (unit.data[3].toInt() and 0xc0 shr 6))
            }
        }
    }
}
