package com.luncher.home

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * On-device "what's in front" estimate for the spatial wallpaper — pure code, no network, no model.
 *
 * The photo's border colours are taken as the background. Every pixel that looks like them AND is
 * connected to the edge is background; everything else (the subject, plus enclosed dark/bright
 * parts of it) is foreground. The result is softened so the cut-out has no hard or jagged edge.
 * When a photo has no clear subject (busy, full-frame), it falls back to a gentle floor-to-sky
 * depth so the effect still feels layered instead of cutting out a wrong shape.
 */
object DepthMask {
    class Result(val alpha: IntArray, val w: Int, val h: Int, val coverage: Float, val subject: Boolean)

    /** [px] = ARGB pixels of a small copy (about 160 px on the long side). */
    fun estimate(px: IntArray, w: Int, h: Int): Result {
        require(w > 2 && h > 2 && px.size >= w * h)
        val n = w * h
        // 1. Background samples: the outer ring of the picture.
        val ring = max(1, min(w, h) / 25)
        val samples = ArrayList<Int>()
        val step = max(1, (2 * (w + h)) / 96)
        var i = 0
        for (y in 0 until h) for (x in 0 until w) {
            val edge = x < ring || y < ring || x >= w - ring || y >= h - ring
            if (edge && i++ % step == 0) samples += px[y * w + x]
        }
        // 2. Distance of every pixel to the nearest background colour.
        val d = FloatArray(n)
        for (p in 0 until n) {
            val c = px[p]; var best = Float.MAX_VALUE
            for (s in samples) { val v = dist(c, s); if (v < best) best = v }
            d[p] = best
        }
        // 3. Background = background-like pixels reachable from the edge (flood fill).
        val far = 78f
        val bg = BooleanArray(n)
        val queue = IntArray(n); var head = 0; var tail = 0
        for (y in 0 until h) for (x in 0 until w) {
            if ((x == 0 || y == 0 || x == w - 1 || y == h - 1)) { val p = y * w + x; if (d[p] < far && !bg[p]) { bg[p] = true; queue[tail++] = p } }
        }
        while (head < tail) {
            val p = queue[head++]; val x = p % w; val y = p / w
            fun visit(q: Int) { if (!bg[q] && d[q] < far * 0.75f) { bg[q] = true; queue[tail++] = q } }
            if (x > 0) visit(p - 1); if (x < w - 1) visit(p + 1); if (y > 0) visit(p - w); if (y < h - 1) visit(p + w)
        }
        // 4. Clean the shape: keep the main subject (drop specks like small text), and close small
        //    gaps so dark parts of the subject that touch the background stay with it.
        var hard = BooleanArray(n) { !bg[it] }
        hard = keepMain(hard, w, h)
        val rc = max(1, min(w, h) / 36)
        hard = erode(dilate(hard, w, h, rc), w, h, rc)
        val a = IntArray(n)
        for (p in 0 until n) a[p] = if (hard[p]) 255 else 0
        // 4. Soften (no jagged rim) and measure.
        var soft = blur(a, w, h, max(1, min(w, h) / 80)); soft = blur(soft, w, h, max(1, min(w, h) / 80))
        var sum = 0L; for (v in soft) sum += v
        val coverage = sum / (255f * n)
        if (coverage < 0.02f || coverage > 0.82f) return Result(fallback(w, h), w, h, coverage, false)
        return Result(soft, w, h, coverage, true)
    }

    /** Keeps connected regions at least 12% the size of the largest one. */
    fun keepMain(m: BooleanArray, w: Int, h: Int): BooleanArray {
        val label = IntArray(m.size); val sizes = ArrayList<Int>(); sizes += 0
        val queue = IntArray(m.size)
        for (s in m.indices) {
            if (!m[s] || label[s] != 0) continue
            val id = sizes.size; var head = 0; var tail = 0; queue[tail++] = s; label[s] = id
            while (head < tail) {
                val p = queue[head++]; val x = p % w; val y = p / w
                fun visit(q: Int) { if (m[q] && label[q] == 0) { label[q] = id; queue[tail++] = q } }
                if (x > 0) visit(p - 1); if (x < w - 1) visit(p + 1); if (y > 0) visit(p - w); if (y < h - 1) visit(p + w)
            }
            sizes += tail
        }
        val biggest = sizes.maxOrNull() ?: 0
        return BooleanArray(m.size) { label[it] != 0 && sizes[label[it]] * 100 >= biggest * 12 }
    }

    fun dilate(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray = box(m, w, h, r, true)
    fun erode(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray = box(m, w, h, r, false)
    /** Square-window max (dilate) or min (erode), separable. Outside the picture counts as background for dilate only. */
    private fun box(m: BooleanArray, w: Int, h: Int, r: Int, any: Boolean): BooleanArray {
        val t = BooleanArray(m.size); val o = BooleanArray(m.size)
        for (y in 0 until h) for (x in 0 until w) {
            var v = !any
            for (k in -r..r) { val xx = (x + k).coerceIn(0, w - 1); if (m[y * w + xx] == any) { v = any; break } }
            t[y * w + x] = v
        }
        for (y in 0 until h) for (x in 0 until w) {
            var v = !any
            for (k in -r..r) { val yy = (y + k).coerceIn(0, h - 1); if (t[yy * w + x] == any) { v = any; break } }
            o[y * w + x] = v
        }
        return o
    }

    /** No clear subject: nearer toward the bottom, like the ground in front of you. */
    fun fallback(w: Int, h: Int): IntArray = IntArray(w * h) { p -> (smooth(0.35f, 1f, (p / w).toFloat() / (h - 1)) * 150f).toInt() }

    fun dist(a: Int, b: Int): Float {
        val dr = ((a shr 16) and 255) - ((b shr 16) and 255)
        val dg = ((a shr 8) and 255) - ((b shr 8) and 255)
        val db = (a and 255) - (b and 255)
        return sqrt((dr * dr * 0.3f + dg * dg * 0.59f + db * db * 0.11f) * 3f)
    }

    fun smooth(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /** Separable box blur. */
    fun blur(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        val tmp = IntArray(src.size); val out = IntArray(src.size)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0; var c = 0
            for (k in -r..r) { val xx = x + k; if (xx in 0 until w) { s += src[y * w + xx]; c++ } }
            tmp[y * w + x] = s / c
        }
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0; var c = 0
            for (k in -r..r) { val yy = y + k; if (yy in 0 until h) { s += tmp[yy * w + x]; c++ } }
            out[y * w + x] = s / c
        }
        return out
    }
}
