package com.mistakebook.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.Inflater

/**
 * 图标契约（v0.0.159）。
 *
 * ## 为什么要有这个测试
 *
 * 这类改动没有可断言的运行时行为，它退化的方式极其安静：
 *
 * - **桌面图标**：把带 3D 银框的整幅徽章当自适应图标前景，launcher 会
 *   再裁一次，用户看到「框中框」；换圆形蒙版时四角全丢。
 *   没有任何异常抛出，只是难看。
 * - **通知小图标**：拿实心山景照片当小图标，系统只取 alpha 通道，
 *   于是蒙版变成一块实心方块——通知栏里显示成空心方块。
 *   同样不报错，只是认不出是谁在响。
 *
 * 所以钉死这几条规则：
 * 1. 自适应图标前景必须居中、不越界、边缘不是银框
 *    ——用像素实测，而不是只断言「文件存在」。
 * 2. 前景的山峰轮廓必须构成 **A 字形**（两撇之间有三角形空隙）。
 * 3. 桌面底色固定纯白，明暗一致（用户定稿「白底图标」）。
 * 4. 通知小图标必须是**纯剪影矢量**，不许再用位图前景，且剪影必须连通。
 */
class LauncherIconContractTest {

    @Test
    fun `通知小图标不许用桌面前景位图`() {
        val service = readSource("src/main/java/com/mistakebook/pomodoro/PomodoroService.kt")
        assertFalse(
            "通知小图标只取 alpha 通道：实心山景位图会糊成方块，" +
                "番茄钟通知必须用纯剪影矢量",
            service.contains("setSmallIcon(R.drawable.ic_launcher_foreground)")
        )
        assertTrue(
            "番茄钟通知必须用 ic_stat_pomodoro 剪影",
            service.contains("setSmallIcon(R.drawable.ic_stat_pomodoro)")
        )
        assertTrue(
            "ic_stat_pomodoro 必须存在",
            File("src/main/res/drawable/ic_stat_pomodoro.xml").exists() ||
                File("app/src/main/res/drawable/ic_stat_pomodoro.xml").exists()
        )
    }

    @Test
    fun `所有通知小图标都是矢量剪影`() {
        // 其余三处（复习提醒 / 背单词提醒 / AI 生成）早就用矢量了，
        // 守住这条，别有人改回位图。
        val files = listOf(
            "src/main/java/com/mistakebook/review/ReviewScheduler.kt",
            "src/main/java/com/mistakebook/wordbook/notify/WordbookReminder.kt",
            "src/main/java/com/mistakebook/ui/chat/ChatGenerationService.kt"
        )
        for (path in files) {
            val src = readSource(path)
            assertFalse(
                "$path 不许拿位图当通知小图标",
                src.contains("setSmallIcon(R.drawable.ic_launcher_foreground)")
            )
            assertTrue(
                "$path 必须用 ic_stat_* 矢量",
                src.contains("setSmallIcon(R.drawable.ic_stat_")
            )
        }
    }

    @Test
    fun `自适应图标前景必须居中且留足安全边`() {
        // 前景是 432×432 画布（108dp @4x），内容放在中央 288×288（72dp）视窗里。
        //
        // v0.0.159 起前景是「白底 A 字形山峰」——它**故意**不铺满：
        // 自适应图标的蒙版会再裁一次，铺满会被切成一块糊。
        // 所以这里钉的是「居中 + 不越界 + 有主体」三件事。
        val fg = readPng("src/main/res/drawable-nodpi/ic_launcher_foreground.png")
        assertTrue("前景位图必须存在", fg != null)
        val png = fg!!

        val opaque = png.pixels.filter { it.a > 16 }
        assertTrue("前景不能是空的", opaque.isNotEmpty())

        assertTrue("画布必须是 108dp @4x = 432", png.width == 432 && png.height == 432)

        val minX = opaque.minOf { it.x }
        val maxX = opaque.maxOf { it.x }
        val minY = opaque.minOf { it.y }
        val maxY = opaque.maxOf { it.y }

        // 不许越出 72dp 视窗（偏移 72..360）——越界会被 launcher 切掉
        assertTrue(
            "主体不许越出遮罩视窗（x=$minX..$maxX，视窗 72..360）",
            minX >= 72 && maxX <= 360
        )
        assertTrue(
            "主体不许越出遮罩视窗（y=$minY..$maxY，视窗 72..360）",
            minY >= 72 && maxY <= 360
        )

        // 必须有主体（不能小到只剩几个像素）
        assertTrue(
            "主体太小（${maxX - minX}x${maxY - minY}），缩到 48dp 会看不见",
            maxX - minX >= 120 && maxY - minY >= 120
        )

        // 视觉居中：内容包围盒的中心要落在画布中心附近。
        val cx = (minX + maxX) / 2.0
        val cy = (minY + maxY) / 2.0
        assertTrue("主体水平没居中（中心 $cx）", kotlin.math.abs(cx - 216) <= 12)
        assertTrue("主体垂直没居中（中心 $cy）", kotlin.math.abs(cy - 216) <= 24)
    }

    @Test
    fun `自适应图标前景不该含银框的中间调边`() {
        // 旧版前景是把「3D 银框徽章」整幅塞进去，launcher 再裁一次，
        // 桌面上显示成「框中框」——银框沿边缘连成一条，
        // 而山景里的中间调（雪线、云层）只是零星几像素宽。
        //
        // 判据落在「每条边」而不是整体：新版是水墨山景，整体中间调不少
        // （皴法笔触），但**边缘不该是银灰连成一条**。
        val png = readPng("src/main/res/drawable-nodpi/ic_launcher_foreground.png")!!
        val solid = png.pixels.filter { it.a > 128 }
        assertTrue("前景必须有实心像素", solid.isNotEmpty())

        val minX = solid.minOf { it.x }
        val maxX = solid.maxOf { it.x }
        val minY = solid.minOf { it.y }
        val maxY = solid.maxOf { it.y }

        fun edgeRatio(sel: (Px) -> Boolean): Double {
            val px = png.pixels.filter { it.a > 128 && sel(it) }
            if (px.isEmpty()) return 0.0
            return px.count { it.lum >= 120 && it.lum <= 225 }.toDouble() / px.size
        }

        val edges = mapOf(
            "上" to edgeRatio { it.y <= minY + 12 },
            "下" to edgeRatio { it.y >= maxY - 12 },
            "左" to edgeRatio { it.x <= minX + 12 },
            "右" to edgeRatio { it.x >= maxX - 12 }
        )
        for ((name, ratio) in edges) {
            assertTrue(
                "前景$name 边不该是银框（银灰占比 $ratio），" +
                    "说明带框的旧素材还在，桌面上会显示成「框中框」",
                ratio < 0.45
            )
        }
    }

    @Test
    fun `桌面图标底色固定纯白不跟主题走`() {
        // 用户定稿「白底图标」：底色恒定 → launcher 无论用什么蒙版裁，
        // 露出来的都是同一个白，不会再出现「米色方块里嵌一张风景照」。
        // 底色一旦跟着夜间变炭黑，白底就没了。
        for (path in listOf(
            "src/main/res/values/colors.xml",
            "src/main/res/values-night/colors.xml"
        )) {
            val src = readSource(path)
            assertTrue(
                "$path 的桌面底色必须固定纯白",
                src.contains("<color name=\"ic_launcher_background\">#FFFFFFFF</color>")
            )
        }
    }

    @Test
    fun `前景的山峰轮廓必须构成 A 字形`() {
        // 用户定稿：「山要长得像字母 A」——
        // 顶部一个尖锐顶点，往下分成两条斜边（两撇），中间留出三角形空隙。
        //
        // 判据（按行扫描实心像素）：
        // 中部（30%~75% 高度）必须有相当多的行**出现空隙**——
        // 这正是 A 两撇之间的三角形空隙，也是「A」和「完整三角形的山」的分界。
        val png = readPng("src/main/res/drawable-nodpi/ic_launcher_foreground.png")!!
        val solid = png.pixels.filter { it.a > 128 }
        assertTrue("前景必须有实心像素", solid.isNotEmpty())

        val minY = solid.minOf { it.y }
        val maxY = solid.maxOf { it.y }
        val h = maxY - minY

        // 每一行：实心像素的最左 x、最右 x
        val rowSpans = (minY..maxY).map { y ->
            val xs = solid.filter { it.y == y }.map { it.x }.sorted()
            if (xs.isEmpty()) null else Triple(y, xs.first(), xs.last())
        }.filterNotNull()

        val midRows = rowSpans.filter { (y, _, _) ->
            y in (minY + h * 0.30).toInt()..(minY + h * 0.75).toInt()
        }
        assertTrue("中部应该有足够多的扫描行", midRows.size >= 10)

        val gapped = midRows.count { (y, lo, hi) ->
            val count = solid.count { it.y == y }
            // 实心像素数明显少于跨度 → 中间有空隙
            count < (hi - lo + 1) * 0.9
        }
        assertTrue(
            "山的两撇之间必须留出三角形空隙（这才是 A，不是完整三角形的山）" +
                "；有空隙的中部行数 $gapped / ${midRows.size}",
            gapped >= midRows.size / 3
        )
    }

    @Test
    fun `明暗两版前景形状一致只是墨色反相`() {
        // 白底固定 → 两版前景形状必须完全一样，只有墨色反了
        // （深色主题下黑墨在炭黑底上看不见，要翻成纸白）。
        val day = readPng("src/main/res/drawable-nodpi/ic_launcher_foreground.png")!!
        val night = readPng("src/main/res/drawable-night/ic_launcher_foreground.png")!!

        val daySolid = day.pixels.filter { it.a > 128 }
        val nightSolid = night.pixels.filter { it.a > 128 }
        assertTrue("两版实心像素数应一致", daySolid.size == nightSolid.size)

        // alpha 掩码必须逐点相同（形状一致）
        val dayMask = day.pixels.filter { it.a > 128 }.map { it.x to it.y }.toSet()
        val nightMask = night.pixels.filter { it.a > 128 }.map { it.x to it.y }.toSet()
        assertTrue("两版形状必须一致（深色版只是墨色反相）", dayMask == nightMask)

        // 墨色必须反了：白天是暗墨，夜里是亮纸白
        val dayLum = daySolid.sumOf { it.lum } / daySolid.size
        val nightLum = nightSolid.sumOf { it.lum } / nightSolid.size
        assertTrue(
            "深色版应比浅色版亮（墨色反相成纸白），白天 $dayLum vs 夜 $nightLum",
            nightLum > dayLum + 100
        )
    }

    @Test
    fun `通知小图标剪影必须连通`() {
        // 通知小图标只有 24dp，系统只取 alpha 通道后再缩。
        // 剪影一旦碎成几块（果实一块、叶片三片），缩完就糊成一团，
        // 通知栏里根本认不出是番茄钟。
        //
        // 判据：矢量里的所有 path 在 24×24 网格上栅格化后，
        // 实心区域必须**连成一片**（从任一实心像素出发，
        // 上下左右四邻接能走遍所有实心像素）。
        val xml = readSource("src/main/res/drawable/ic_stat_pomodoro.xml")
        val paths = Regex("""android:pathData="([^"]+)"""")
            .findAll(xml)
            .map { it.groupValues[1] }
            .toList()
        assertTrue("ic_stat_pomodoro 至少要有一个 path", paths.isNotEmpty())

        val grid = rasterize(paths, size = 24)
        val solid = (0 until grid.size).filter { grid[it] }.toSet()
        assertTrue("剪影不能是空的", solid.isNotEmpty())

        val start = solid.first()
        val seen = mutableSetOf<Int>()
        val queue = ArrayDeque<Int>()
        seen.add(start)
        queue.add(start)
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            val x = p % 24
            val y = p / 24
            for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                val nx = x + dx
                val ny = y + dy
                if (nx !in 0 until 24 || ny !in 0 until 24) continue
                val np = ny * 24 + nx
                if (np in solid && seen.add(np)) queue.add(np)
            }
        }
        assertTrue(
            "通知小图标剪影碎成了 ${solid.size - seen.size}/${solid.size} 块，" +
                "24dp 下会糊成一团，认不出是番茄钟",
            seen.size == solid.size
        )
    }

    @Test
    fun `明暗两版前景都在`() {
        assertTrue(
            "浅色前景必须在 drawable-nodpi",
            File("src/main/res/drawable-nodpi/ic_launcher_foreground.png").exists() ||
                File("app/src/main/res/drawable-nodpi/ic_launcher_foreground.png").exists()
        )
        assertTrue(
            "深色前景必须在 drawable-night（少了它夜间桌面就是奶油底贴浅山景）",
            File("src/main/res/drawable-night/ic_launcher_foreground.png").exists() ||
                File("app/src/main/res/drawable-night/ic_launcher_foreground.png").exists()
        )
    }

    // ---------- 矢量 path 栅格化（纯 Kotlin，不引新依赖） ----------

    /**
     * 把若干条 pathData 光栅化成 size×size 的布尔网格（true = 实心）。
     *
     * 只支持本项目矢量用到的子集：M / L / C / Z，且全是绝对坐标——
     * 够用，且不用写完整的 SVG 路径解析器。
     */
    private fun rasterize(paths: List<String>, size: Int): BooleanArray {
        val grid = BooleanArray(size * size)
        for (d in paths) {
            for (poly in flattenPath(parsePath(d))) {
                fillPolygon(grid, poly, size)
            }
        }
        return grid
    }

    private data class Seg(val cmd: Char, val args: List<Double>)

    private fun parsePath(d: String): List<Seg> {
        val segs = mutableListOf<Seg>()
        var i = 0
        var cmd = ' '
        while (i < d.length) {
            val c = d[i]
            when {
                c.isLetter() -> {
                    cmd = c
                    i++
                    if (cmd == 'Z' || cmd == 'z') {
                        segs.add(Seg('Z', emptyList()))
                    }
                }
                c.isWhitespace() || c == ',' -> i++
                else -> {
                    val v = readNumber(d, i).also { i = it.second }.first
                    val count = when (cmd) {
                        'M', 'm', 'L', 'l' -> 2
                        'C', 'c' -> 6
                        else -> throw IllegalArgumentException("未知命令 $cmd in $d")
                    }
                    val args = mutableListOf(v)
                    var k = 1
                    while (k < count) {
                        val (num, next) = readNumber(d, i)
                        i = next
                        args.add(num)
                        k++
                    }
                    segs.add(Seg(cmd, args))
                    // M 之后的后续点按 L 处理
                    if (cmd == 'M') cmd = 'L'
                    if (cmd == 'm') cmd = 'l'
                }
            }
        }
        return segs
    }

    /** 读一个数字，返回「值 + 新位置」。数字与数字之间可以没有空格（只有逗号）。 */
    private fun readNumber(d: String, from: Int): Pair<Double, Int> {
        var i = from
        while (i < d.length && (d[i] == ' ' || d[i] == ',' || d[i] == '\n' || d[i] == '\t')) i++
        val sb = StringBuilder()
        while (i < d.length && (d[i].isDigit() || d[i] == '.' || d[i] == '-' || d[i] == '+')) {
            sb.append(d[i]); i++
        }
        if (sb.isEmpty()) throw IllegalArgumentException("位置 $from 处不是数字: $d")
        return sb.toString().toDouble() to i
    }

    private fun flattenPath(segs: List<Seg>): List<List<Pair<Double, Double>>> {
        val subpaths = mutableListOf<List<Pair<Double, Double>>>()
        var cur = mutableListOf<Pair<Double, Double>>()
        var x = 0.0
        var y = 0.0
        var sx = 0.0
        var sy = 0.0
        for (seg in segs) {
            when (seg.cmd) {
                'M' -> {
                    if (cur.isNotEmpty()) subpaths.add(cur)
                    x = seg.args[0]; y = seg.args[1]
                    sx = x; sy = y
                    cur = mutableListOf(x to y)
                }
                'L' -> {
                    x = seg.args[0]; y = seg.args[1]
                    cur.add(x to y)
                }
                'C' -> {
                    val x1 = seg.args[0]; val y1 = seg.args[1]
                    val x2 = seg.args[2]; val y2 = seg.args[3]
                    val x3 = seg.args[4]; val y3 = seg.args[5]
                    val steps = 16
                    for (k in 1..steps) {
                        val u = k.toDouble() / steps
                        val v = 1 - u
                        val px = v * v * v * x + 3 * v * v * u * x1 + 3 * v * u * u * x2 + u * u * u * x3
                        val py = v * v * v * y + 3 * v * v * u * y1 + 3 * v * u * u * y2 + u * u * u * y3
                        cur.add(px to py)
                    }
                    x = x3; y = y3
                }
                'Z' -> {
                    if (cur.isNotEmpty()) {
                        subpaths.add(cur)
                        cur = mutableListOf()
                    }
                    x = sx; y = sy
                }
            }
        }
        if (cur.isNotEmpty()) subpaths.add(cur)
        return subpaths
    }

    /** 非零环绕规则填充多边形（与 Android vector 一致）。 */
    private fun fillPolygon(grid: BooleanArray, poly: List<Pair<Double, Double>>, size: Int) {
        if (poly.size < 3) return
        var minY = Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        for ((_, py) in poly) {
            if (py < minY) minY = py
            if (py > maxY) maxY = py
        }
        val y0 = kotlin.math.floor(minY).toInt().coerceIn(0, size - 1)
        val y1 = kotlin.math.ceil(maxY).toInt().coerceIn(0, size - 1)
        for (py in y0..y1) {
            val sy = py + 0.5
            val xs = mutableListOf<Double>()
            for (i in poly.indices) {
                val (ax, ay) = poly[i]
                val (bx, by) = poly[(i + 1) % poly.size]
                if ((ay <= sy && by > sy) || (by <= sy && ay > sy)) {
                    val t = (sy - ay) / (by - ay)
                    xs.add(ax + t * (bx - ax))
                }
            }
            xs.sort()
            var i = 0
            while (i + 1 < xs.size) {
                val from = xs[i]
                val to = xs[i + 1]
                val xa = kotlin.math.ceil(from - 0.5).toInt()
                val xb = kotlin.math.floor(to - 0.5).toInt()
                for (px in xa..xb) {
                    if (px in 0 until size) grid[py * size + px] = true
                }
                i += 2
            }
        }
    }

    // ---------- PNG 解析（不引新依赖，也不依赖 javax.imageio） ----------

    private data class Px(val x: Int, val y: Int, val a: Int, val lum: Double)

    private data class Img(val width: Int, val height: Int, val pixels: List<Px>)

    private fun readPng(path: String): Img? {
        val file = listOf(
            File(path),
            File("../$path"),
            File(path.removePrefix("app/")),
            File("../" + path.removePrefix("app/"))
        ).firstOrNull { it.exists() } ?: return null

        val bytes = file.readBytes()
        var pos = 8   // 跳过 PNG 签名
        var width = 0
        var height = 0
        var bitDepth = 0
        var colorType = 0
        val idat = java.io.ByteArrayOutputStream()

        while (pos + 8 <= bytes.size) {
            val len = ((bytes[pos].toInt() and 0xFF) shl 24) or
                ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
            val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
            val dataStart = pos + 8
            when (type) {
                "IHDR" -> {
                    width = be32(bytes, dataStart)
                    height = be32(bytes, dataStart + 4)
                    bitDepth = bytes[dataStart + 8].toInt() and 0xFF
                    colorType = bytes[dataStart + 9].toInt() and 0xFF
                }
                "IDAT" -> idat.write(bytes, dataStart, len)
                "IEND" -> break
            }
            pos = dataStart + len + 4
        }

        if (width <= 0 || height <= 0) return null
        if (bitDepth != 8) return null

        val channels = when (colorType) {
            0 -> 1; 2 -> 3; 4 -> 2; 6 -> 4
            else -> return null
        }

        val inflater = Inflater()
        inflater.setInput(idat.toByteArray())
        val raw = ByteArray((width * channels + 1) * height)
        var got = 0
        while (got < raw.size && !inflater.finished()) {
            val n = inflater.inflate(raw, got, raw.size - got)
            if (n == 0) break
            got += n
        }
        inflater.end()

        // 反滤波
        //
        // 注意：所有字节都要按**无符号**取。Kotlin 的 Byte.toInt() 会符号扩展
        // （0xFF -> -1），而 PNG 规定滤波计算在无符号语义下进行——
        // 用错会让整张图解码成乱码，断言跟着全错。
        val stride = width * channels
        val out = ByteArray(stride * height)
        fun u8(b: Byte): Int = b.toInt() and 0xFF
        for (y in 0 until height) {
            val filter = u8(raw[y * (stride + 1)])
            for (x in 0 until stride) {
                val rawIdx = y * (stride + 1) + 1 + x
                val left = if (x >= channels) u8(out[y * stride + x - channels]) else 0
                val up = if (y > 0) u8(out[(y - 1) * stride + x]) else 0
                val upLeft = if (y > 0 && x >= channels) {
                    u8(out[(y - 1) * stride + x - channels])
                } else 0
                val v = u8(raw[rawIdx])
                val result = when (filter) {
                    0 -> v
                    1 -> v + left
                    2 -> v + up
                    3 -> v + ((left + up) / 2)
                    4 -> v + paeth(left, up, upLeft)
                    else -> v
                }
                out[y * stride + x] = result.toByte()
            }
        }

        val pixels = ArrayList<Px>(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val base = y * stride + x * channels
                val r: Int
                val g: Int
                val b: Int
                val a: Int
                when (channels) {
                    1 -> { r = out[base].toInt() and 0xFF; g = r; b = r; a = 255 }
                    2 -> { r = out[base].toInt() and 0xFF; g = r; b = r; a = out[base + 1].toInt() and 0xFF }
                    3 -> {
                        r = out[base].toInt() and 0xFF
                        g = out[base + 1].toInt() and 0xFF
                        b = out[base + 2].toInt() and 0xFF
                        a = 255
                    }
                    else -> {
                        r = out[base].toInt() and 0xFF
                        g = out[base + 1].toInt() and 0xFF
                        b = out[base + 2].toInt() and 0xFF
                        a = out[base + 3].toInt() and 0xFF
                    }
                }
                pixels.add(Px(x, y, a, (r + g + b) / 3.0))
            }
        }
        return Img(width, height, pixels)
    }

    private fun be32(b: ByteArray, i: Int): Int =
        ((b[i].toInt() and 0xFF) shl 24) or
            ((b[i + 1].toInt() and 0xFF) shl 16) or
            ((b[i + 2].toInt() and 0xFF) shl 8) or
            (b[i + 3].toInt() and 0xFF)

    private fun paeth(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = kotlin.math.abs(p - a)
        val pb = kotlin.math.abs(p - b)
        val pc = kotlin.math.abs(p - c)
        return if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
    }

    private fun readSource(path: String): String {
        val candidates = listOf(
            File(path),
            File("../$path"),
            File(path.removePrefix("app/")),
            File("../" + path.removePrefix("app/"))
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: throw IllegalArgumentException("Cannot find file: $path among $candidates")
        return file.readText()
    }
}
