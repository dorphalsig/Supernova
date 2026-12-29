package app.suprnova.fakeprovider

/**
 * The stream files: a clip of [SEGMENTS] MPEG-TS segments that repeats without end. Each repeat gets
 * later timestamps, so a player sees one long live stream.
 */
internal object Media {
    const val SEGMENTS = 5
    const val SEGMENT_SECONDS = 2

    /** Length of `movie.mp4`, the one file of all movies. */
    const val MOVIE_SECONDS = 600
    private const val PACKET = 188

    /** One clip in the 90 kHz units of MPEG-TS. */
    private const val CLIP_TICKS = 90_000L * SEGMENTS * SEGMENT_SECONDS

    private val cache = HashMap<String, ByteArray>()

    @Synchronized
    fun file(name: String): ByteArray = cache.getOrPut(name) {
        checkNotNull(Media::class.java.getResourceAsStream("/fakeprovider/$name")) { "missing resource $name" }.use { it.readBytes() }
    }

    /** Segment number [index] of the endless stream. */
    fun segment(radio: Boolean, index: Long): ByteArray =
        shift(if (radio) "radio" else "tv", (index % SEGMENTS).toInt(), index / SEGMENTS)

    /**
     * Moves PCR, PTS and DTS of one segment by [loop] clips. ffmpeg starts the continuity counters again
     * in every segment, so they are numbered as if everything before had been sent.
     */
    private fun shift(kind: String, segment: Int, loop: Long): ByteArray {
        val data = file("$kind$segment.ts").copyOf()
        val added = loop * CLIP_TICKS
        val perClip = packetsPerPid(kind, SEGMENTS)
        val before = packetsPerPid(kind, segment)
        val here = HashMap<Int, Int>()
        for (at in data.indices step PACKET) {
            val pid = pid(data, at)
            if (hasPayload(data, at)) {
                val number = loop * perClip.getValue(pid) + (before[pid] ?: 0) + (here[pid] ?: 0)
                here[pid] = (here[pid] ?: 0) + 1
                data[at + 3] = ((data[at + 3].toInt() and 0xf0) or (number.toInt() and 0x0f)).toByte()
            }
            var payload = at + 4
            if (data[at + 3].toInt() and 0x20 != 0) {
                val length = data[at + 4].toInt() and 0xff
                if (length >= 7 && data[at + 5].toInt() and 0x10 != 0) shiftPcr(data, at + 6, added)
                payload += 1 + length
            }
            val startsUnit = data[at + 1].toInt() and 0x40 != 0
            if (!startsUnit || payload + 19 > at + PACKET) continue
            if (data[payload].toInt() != 0 || data[payload + 1].toInt() != 0 || data[payload + 2].toInt() != 1) continue
            val flags = data[payload + 7].toInt()
            if (flags and 0x80 != 0) shiftStamp(data, payload + 9, added)
            if (flags and 0x40 != 0) shiftStamp(data, payload + 14, added)
        }
        return data
    }

    private fun pid(data: ByteArray, at: Int) = (data[at + 1].toInt() and 0x1f shl 8) or (data[at + 2].toInt() and 0xff)

    private fun hasPayload(data: ByteArray, at: Int) = data[at + 3].toInt() and 0x10 != 0

    private val counts = HashMap<String, Map<Int, Int>>()

    /** Packets with a payload for each PID in the first [segments] segments of the clip. */
    @Synchronized
    private fun packetsPerPid(kind: String, segments: Int): Map<Int, Int> = counts.getOrPut("$kind $segments") {
        val result = HashMap<Int, Int>()
        for (i in 0 until segments) {
            val data = file("$kind$i.ts")
            for (at in data.indices step PACKET) {
                if (hasPayload(data, at)) result[pid(data, at)] = (result[pid(data, at)] ?: 0) + 1
            }
        }
        result
    }

    private fun shiftPcr(data: ByteArray, at: Int, added: Long) {
        var base = 0L
        for (i in 0..3) base = base shl 8 or (data[at + i].toLong() and 0xff)
        base = (base shl 1 or (data[at + 4].toLong() and 0x80 shr 7)) + added
        for (i in 0..3) data[at + i] = (base shr (25 - 8 * i)).toByte()
        data[at + 4] = ((data[at + 4].toInt() and 0x7f) or ((base and 1).toInt() shl 7)).toByte()
    }

    /** A PTS or DTS: 33 bits in 5 bytes with marker bits between them. */
    private fun shiftStamp(data: ByteArray, at: Int, added: Long) {
        fun byte(i: Int) = data[at + i].toLong() and 0xff
        val old = (byte(0) and 0x0e shl 29) or (byte(1) shl 22) or (byte(2) and 0xfe shl 14) or (byte(3) shl 7) or (byte(4) shr 1)
        val new = old + added and 0x1_ffff_ffffL
        data[at] = ((byte(0) and 0xf1) or (new shr 29 and 0x0e)).toByte()
        data[at + 1] = (new shr 22).toByte()
        data[at + 2] = ((new shr 14 and 0xfe) or 1).toByte()
        data[at + 3] = (new shr 7).toByte()
        data[at + 4] = ((new shl 1 and 0xfe) or 1).toByte()
    }
}
