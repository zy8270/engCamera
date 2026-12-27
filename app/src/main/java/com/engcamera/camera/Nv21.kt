package com.engcamera.camera

// Full-range JPEG YCbCr with chroma averaged over 2x2 pixels. Repeat the
// edge pixel for odd dimensions instead of cropping a row or column.
internal fun toNv21(
    width: Int, height: Int, readPair: (IntArray, Int, Int, Int) -> Unit,
): ByteArray {
    val w = (width + 1) and -2
    val h = (height + 1) and -2
    val nv21 = ByteArray(w * h * 3 / 2)
    val pair = IntArray(w * 2)
    var uv = w * h
    for (y in 0 until h step 2) {
        readPair(pair, w, y, minOf(2, height - y))
        if (width < w) {
            pair[w - 1] = pair[w - 2]
            pair[2 * w - 1] = pair[2 * w - 2]
        }
        if (y + 1 == height) pair.copyInto(pair, w, 0, w)
        for (x in 0 until w step 2) {
            var red = 0
            var green = 0
            var blue = 0
            for (k in 0..3) {
                val i = x + (k and 1) + (k shr 1) * w
                val p = pair[i]
                val r = p shr 16 and 255
                val g = p shr 8 and 255
                val b = p and 255
                nv21[y * w + i] = ((19595*r + 38470*g + 7471*b + 32768) shr 16).toByte()
                red += r
                green += g
                blue += b
            }
            nv21[uv++] = (128 + ((32768*red - 27439*green - 5329*blue + 131072) shr 18))
                .coerceIn(0, 255).toByte()
            nv21[uv++] = (128 + ((-11059*red - 21709*green + 32768*blue + 131072) shr 18))
                .coerceIn(0, 255).toByte()
        }
    }
    return nv21
}
