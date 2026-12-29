package io.github.lordeve.xgifsaver.core

/**
 * 整段动图共用的调色板（最多 255 色，留一个位置给“透明”）。
 * 先按方差切分颜色空间，再用几轮 k-means 微调。
 */
class Palette private constructor(val colors: IntArray) {
    private val lut = ShortArray(1 shl 18) { -1 }

    fun nearest(r: Int, g: Int, b: Int): Int {
        val key = (r shr 2 shl 12) or (g shr 2 shl 6) or (b shr 2)
        val hit = lut[key].toInt()
        if (hit >= 0) return hit
        val found = search(expand(r shr 2), expand(g shr 2), expand(b shr 2), colors)
        lut[key] = found.toShort()
        return found
    }

    class Builder {
        private val count = LongArray(1 shl 18)
        private val sumR = LongArray(1 shl 18)
        private val sumG = LongArray(1 shl 18)
        private val sumB = LongArray(1 shl 18)

        fun add(pixels: IntArray, size: Int) {
            for (i in 0 until size) {
                val p = pixels[i]
                val r = p shr 16 and 255
                val g = p shr 8 and 255
                val b = p and 255
                val key = (r shr 2 shl 12) or (g shr 2 shl 6) or (b shr 2)
                count[key]++
                sumR[key] += r.toLong()
                sumG[key] += g.toLong()
                sumB[key] += b.toLong()
            }
        }

        fun build(maxColors: Int = 255): Palette {
            val keys = (0 until count.size).filter { count[it] > 0 }.toIntArray()
            val n = keys.size
            require(n > 0) { "没有画面" }
            val w = FloatArray(n) { count[keys[it]].toFloat() }
            val rgb = arrayOf(sumR, sumG, sumB).map { s ->
                FloatArray(n) { s[keys[it]].toFloat() / count[keys[it]] }
            }
            val centers = split(w, rgb, maxColors)
            repeat(3) { refine(w, rgb, centers) }
            return Palette(centers.map { (r, g, b) ->
                (r.toInt8() shl 16) or (g.toInt8() shl 8) or b.toInt8()
            }.distinct().toIntArray())
        }

        private fun Float.toInt8() = (this + 0.5f).toInt().coerceIn(0, 255)

        private class Box(val from: Int, val to: Int, val axis: Int, val error: Double)

        private fun split(w: FloatArray, rgb: List<FloatArray>, maxColors: Int): MutableList<FloatArray> {
            val order = Array(w.size) { it }
            fun box(from: Int, to: Int): Box {
                var axis = 0
                var worst = -1.0
                for (c in 0..2) {
                    var sw = 0.0
                    var s = 0.0
                    var s2 = 0.0
                    for (i in from until to) {
                        val k = order[i]
                        val v = rgb[c][k].toDouble()
                        sw += w[k]
                        s += w[k] * v
                        s2 += w[k] * v * v
                    }
                    val e = s2 - s * s / sw
                    if (e > worst) {
                        worst = e
                        axis = c
                    }
                }
                return Box(from, to, axis, worst)
            }

            val boxes = arrayListOf(box(0, w.size))
            while (boxes.size < maxColors) {
                val b = boxes.filter { it.to - it.from > 1 }.maxByOrNull { it.error } ?: break
                if (b.error < 1.0) break
                val ch = rgb[b.axis]
                java.util.Arrays.sort(order, b.from, b.to) { x, y -> ch[x].compareTo(ch[y]) }
                var total = 0.0
                var sum = 0.0
                for (i in b.from until b.to) {
                    total += w[order[i]]
                    sum += w[order[i]] * ch[order[i]].toDouble()
                }
                // 找让两半方差之和最小的切点。
                var lw = 0.0
                var ls = 0.0
                var best = -1.0
                var cut = b.from + 1
                for (i in b.from until b.to - 1) {
                    lw += w[order[i]]
                    ls += w[order[i]] * ch[order[i]].toDouble()
                    val gain = ls * ls / lw + (sum - ls) * (sum - ls) / (total - lw)
                    if (gain > best) {
                        best = gain
                        cut = i + 1
                    }
                }
                boxes.remove(b)
                boxes += box(b.from, cut)
                boxes += box(cut, b.to)
            }
            return boxes.map { b ->
                val c = FloatArray(3)
                var sw = 0f
                for (i in b.from until b.to) {
                    val k = order[i]
                    sw += w[k]
                    for (a in 0..2) c[a] += w[k] * rgb[a][k]
                }
                for (a in 0..2) c[a] /= sw
                c
            }.toMutableList()
        }

        private fun refine(w: FloatArray, rgb: List<FloatArray>, centers: MutableList<FloatArray>) {
            val k = centers.size
            val packed = IntArray(k) {
                val (r, g, b) = centers[it]
                (r.toInt8() shl 16) or (g.toInt8() shl 8) or b.toInt8()
            }
            val acc = DoubleArray(k * 4)
            for (i in w.indices) {
                val j = search(rgb[0][i].toInt8(), rgb[1][i].toInt8(), rgb[2][i].toInt8(), packed) * 4
                acc[j] += w[i].toDouble()
                for (a in 0..2) acc[j + 1 + a] += w[i] * rgb[a][i].toDouble()
            }
            for (j in 0 until k) {
                if (acc[j * 4] > 0) for (a in 0..2) centers[j][a] = (acc[j * 4 + 1 + a] / acc[j * 4]).toFloat()
            }
        }
    }

    companion object {
        private fun expand(v: Int) = (v shl 2) or (v shr 4)

        private fun search(r: Int, g: Int, b: Int, colors: IntArray): Int {
            var best = 0
            var bestD = Int.MAX_VALUE
            for (i in colors.indices) {
                val c = colors[i]
                val dr = r - (c shr 16 and 255)
                val dg = g - (c shr 8 and 255)
                val db = b - (c and 255)
                val d = 2 * dr * dr + 4 * dg * dg + db * db
                if (d < bestD) {
                    bestD = d
                    best = i
                }
            }
            return best
        }
    }
}
