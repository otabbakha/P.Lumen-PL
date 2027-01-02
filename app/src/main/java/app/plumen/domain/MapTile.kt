package app.plumen.domain

/**
 * Reads a tile of the map ("Mapbox Vector Tile 2.1", a protobuf message). Only what is needed here:
 * names, tags, points and lines. A broken tile ends in an exception, never in an endless loop, and
 * nothing is set aside for a length that the tile only claims.
 */
internal object MapTile {
    data class Pt(val x: Int, val y: Int)
    class Feature(val id: Long?, val tags: Map<String, Any?>, val parts: List<List<Pt>>)
    class Layer(val name: String, val extent: Int)

    fun read(bytes: ByteArray, layers: Set<String>, each: (Layer, Feature) -> Unit) {
        Msg(bytes, 0, bytes.size).fields { tag, m -> if (tag == 3) m.message()?.let { layer(it, layers, each) } }
    }

    private fun layer(msg: Msg, wanted: Set<String>, each: (Layer, Feature) -> Unit) {
        var name = ""; var extent = 4096
        val keys = mutableListOf<String>(); val values = mutableListOf<Any?>(); val features = mutableListOf<Msg>()
        msg.fields { tag, m ->
            when (tag) {
                1 -> name = m.text()
                2 -> m.message()?.let { features += it }
                3 -> keys += m.text()
                4 -> values += m.message()?.let(::value)
                5 -> extent = m.number.toInt()
            }
        }
        if (name !in wanted) return
        require(extent > 0)
        val layer = Layer(name, extent)
        features.forEach { each(layer, feature(it, keys, values)) }
    }

    /** Only texts matter here. */
    private fun value(msg: Msg): Any? {
        var v: Any? = null
        msg.fields { tag, m -> if (tag == 1) v = m.text() }
        return v
    }

    private fun feature(msg: Msg, keys: List<String>, values: List<Any?>): Feature {
        var id: Long? = null; var tags = emptyList<Int>(); var shape = emptyList<Int>()
        msg.fields { tag, m ->
            when (tag) {
                1 -> id = m.number
                2 -> tags = m.message()?.numbers().orEmpty()
                4 -> shape = m.message()?.numbers().orEmpty()
            }
        }
        return Feature(id, tags.chunked(2).filter { it.size == 2 }.associate { (k, v) -> keys[k] to values[v] }, parts(shape))
    }

    private fun parts(c: List<Int>): List<List<Pt>> {
        val out = mutableListOf<MutableList<Pt>>()
        var i = 0; var x = 0; var y = 0
        while (i < c.size) {
            val what = c[i] and 7; val times = c[i] ushr 3; i++
            if (what == CLOSE) continue
            require(what == MOVE || what == LINE)
            repeat(times) {
                x += signed(c[i]); y += signed(c[i + 1]); i += 2
                if (what == MOVE) out += mutableListOf<Pt>()
                out.last() += Pt(x, y)
            }
        }
        return out
    }

    private fun signed(n: Int) = (n ushr 1) xor -(n and 1)

    private const val MOVE = 1
    private const val LINE = 2
    private const val CLOSE = 7

    /** A part of the bytes; [number] is the last one read by [fields]. */
    private class Msg(private val b: ByteArray, private var i: Int, private val end: Int) {
        var number = 0L; private set
        private var inner: Msg? = null

        /** What the field holds, if it is not a number. */
        fun message() = inner
        fun text() = inner?.let { String(it.b, it.i, it.end - it.i, Charsets.UTF_8) }.orEmpty()

        fun fields(each: (Int, Msg) -> Unit) {
            while (i < end) {
                val head = varint(); inner = null
                when ((head and 7).toInt()) {
                    0 -> number = varint()
                    1 -> skip(8)
                    2 -> { val n = varint(); val from = i; skip(n); inner = Msg(b, from, i) }
                    5 -> skip(4)
                    else -> error("tile")
                }
                each((head ushr 3).toInt(), this)
            }
        }

        fun numbers(): List<Int> = buildList { while (i < end) add(varint().toInt()) }

        private fun skip(n: Long) { require(n in 0..(end - i).toLong()); i += n.toInt() }

        private fun varint(): Long {
            var r = 0L; var s = 0
            while (true) {
                require(i < end && s < 64)
                val c = b[i++].toLong()
                r = r or ((c and 127) shl s)
                if (c >= 0) return r
                s += 7
            }
        }
    }
}
