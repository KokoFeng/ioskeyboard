package com.feng.ioskeyboard

import kotlin.math.hypot
import kotlin.math.ln

/**
 * QuickPath: mengubah jalur jari di atas keyboard menjadi kata. Kandidat diambil dari kamus
 * (huruf awal/akhir cocok dengan titik awal/akhir jalur), disaring dengan jarak tiap huruf ke jalur,
 * lalu diurutkan menurut kemiripan bentuk jalur ideal kata itu dengan jalur jari, dibantu frekuensi kata.
 */
object Swipe {
    private const val N = 28

    private fun resample(p: List<FloatArray>, n: Int): Array<FloatArray> {
        if (p.size == 1) return Array(n) { floatArrayOf(p[0][0], p[0][1]) }
        var len = 0f
        for (i in 1 until p.size) len += hypot(p[i][0] - p[i - 1][0], p[i][1] - p[i - 1][1])
        if (len < 1e-3f) return Array(n) { floatArrayOf(p[0][0], p[0][1]) }
        val step = len / (n - 1)
        val out = ArrayList<FloatArray>(n)
        out.add(floatArrayOf(p[0][0], p[0][1]))
        var acc = 0f
        var i = 1
        var ax = p[0][0]; var ay = p[0][1]
        while (i < p.size && out.size < n) {
            val bx = p[i][0]; val by = p[i][1]
            val d = hypot(bx - ax, by - ay)
            if (acc + d >= step && d > 0f) {
                val t = (step - acc) / d
                val nx = ax + (bx - ax) * t; val ny = ay + (by - ay) * t
                out.add(floatArrayOf(nx, ny))
                ax = nx; ay = ny; acc = 0f
            } else { acc += d; ax = bx; ay = by; i++ }
        }
        while (out.size < n) out.add(floatArrayOf(p.last()[0], p.last()[1]))
        return out.toTypedArray()
    }

    /** @param centers pusat tiap huruf (koordinat desain), @param keyW lebar tombol, @param pts jalur jari. */
    fun decode(pred: Predictor, centers: Map<Char, FloatArray>, keyW: Float, pts: List<FloatArray>, max: Int = 3): List<String> {
        if (pts.size < 2 || centers.isEmpty()) return emptyList()
        fun nearest(x: Float, y: Float, within: Float): List<Char> =
            centers.entries.filter { hypot(it.value[0] - x, it.value[1] - y) <= within }.sortedBy { hypot(it.value[0] - x, it.value[1] - y) }.map { it.key }.take(3)
        val first = pts.first(); val last = pts.last()
        var starts = nearest(first[0], first[1], keyW * 0.8f)
        var ends = nearest(last[0], last[1], keyW * 0.8f)
        if (starts.isEmpty()) starts = nearest(first[0], first[1], keyW * 1.6f).take(1)
        if (ends.isEmpty()) ends = nearest(last[0], last[1], keyW * 1.6f).take(1)
        if (starts.isEmpty() || ends.isEmpty()) return emptyList()

        val user = resample(pts, N)
        val dense = resample(pts, 64)
        val thr = keyW * 1.25f
        val scored = ArrayList<Pair<Float, String>>()
        for (a in starts) for (b in ends) {
            for (c in pred.swipeWords(a, b)) {
                val w = c.base
                if (w.length > 24) continue
                var ok = true
                val ideal = ArrayList<FloatArray>()
                var prev: Char? = null
                for (ch in w) {
                    val ctr = centers[ch]
                    if (ctr == null) { ok = false; break }
                    // setiap huruf harus dilewati jalur (jarak ke titik jalur terdekat)
                    var md = Float.MAX_VALUE
                    for (q in dense) { val d = hypot(q[0] - ctr[0], q[1] - ctr[1]); if (d < md) md = d }
                    if (md > thr) { ok = false; break }
                    if (ch != prev) ideal.add(ctr)
                    prev = ch
                }
                if (!ok || ideal.size < 1) continue
                val path = if (ideal.size == 1) listOf(ideal[0], ideal[0]) else ideal
                val ir = resample(path, N)
                var sum = 0f
                for (i in 0 until N) sum += hypot(ir[i][0] - user[i][0], ir[i][1] - user[i][1])
                val shape = sum / N / keyW
                // kata terlalu pendek dibanding jalur panjang dihukum ringan
                val freq = 0.22f * ln(1f + c.rank / 150f)
                val bonus = if (a == starts[0] && b == ends[0]) 0f else 0.25f
                scored.add(Pair(shape + freq + bonus, c.word))
            }
        }
        scored.sortBy { it.first }
        val out = ArrayList<String>()
        for ((_, w) in scored) { if (w !in out) out.add(w); if (out.size >= max) break }
        return out
    }
}
