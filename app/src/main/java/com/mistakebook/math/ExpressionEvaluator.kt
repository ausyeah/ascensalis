package com.mistakebook.math

/**
 * 函数绘图用的表达式求值器（issue #54：函数图像）。
 *
 * ## 为什么不复用 calculator 的 ExpressionParser
 *
 * 那个求值器**故意拒绝变量**——`x` 会报「不是已支持的名称」，而且
 * `MathToolsTest` 把这条错误信息钉死了：它是给「算一个数」用的，严格
 * 才是它的价值。画图要的恰恰是**带变量**，还要接受学生最自然的写法
 * （`2x`、`3sin(x)`、`(x+1)(x-1)` 这种隐式乘法）。两者支持面不同，
 * 硬合并只会把计算器的严格性搞坏，所以这里单写一个。
 *
 * ## 支持面
 *
 * - 变量：`x`、`y`、`θ`（也认 `theta` / `t`）——`y` 是为隐函数方程
 *   （`x^2+y^2=1`）准备的，`θ` 是给极坐标（`r=1+cos(θ)`）；
 * - 常量 `pi` / `π` / `e`；
 * - 运算符 `+ - * / % ^`（也接受 `**`、`×`、`÷`、`−`）：`^` 右结合，且优先级高于一元负号
 *   （`-x^2` = `-(x^2)`，与数学写法一致）；
 * - 隐式乘法：`2x`、`3sin(x)`、`2(x+1)`、`(x+1)(x-1)`、`2pi`、`2θ`；
 * - 函数：sqrt cbrt root abs sin cos tan asin acos atan sinh cosh tanh exp
 *   ln log(以 10 为底) log2 floor ceil round sign；`log(x, 底数)` 可换底；
 * - 三角函数用**弧度制**（与 calculator 一致）。
 *
 * ## 求值失败的约定
 *
 * 语法错（无法识别的字符、括号不配对、不认识的名称）抛
 * [IllegalArgumentException] 并带位置信息——这类错要让人看见，模型可以
 * 据此改正表达式；**定义域之外与除零返回非有限值（NaN / ±Inf）**，
 * 交给绘图器断线处理（`ln(-1)`、`1/0` 只是曲线的一个断点，
 * 不是「表达式写错了」）。
 */
class ExpressionEvaluator private constructor(
    private val root: Node,
    /** 这个表达式用到了哪些变量：用于自动判断它是显函数、隐函数还是极坐标。 */
    val usesX: Boolean,
    val usesY: Boolean,
    val usesTheta: Boolean
) {

    /** 在 (x, y, θ) 处求值；没用到的变量传默认值即可。 */
    fun eval(x: Double = 0.0, y: Double = 0.0, theta: Double = 0.0): Double =
        root.eval(x, y, theta)

    companion object {
        private const val MAX_EXPRESSION_LENGTH = 512
        private const val MAX_NESTING_DEPTH = 64
        private val TWO_ARGUMENT_FUNCTIONS = setOf("log", "root", "pow")

        /** 解析表达式；语法错抛 [IllegalArgumentException]。 */
        fun parse(expression: String): ExpressionEvaluator {
            require(expression.length <= MAX_EXPRESSION_LENGTH) { "表达式太长了，请精简后再试" }
            require(expression.none { it == '\u0000' || it.isISOControl() }) { "表达式含有不可见的控制字符，请重新输入" }
            val normalized = expression
                .replace('×', '*')
                .replace('÷', '/')
                .replace('−', '-')
                .replace('⁄', '/')
            val parser = Parser(normalized)
            val root = parser.parseAll()
            return ExpressionEvaluator(root, parser.usesX, parser.usesY, parser.usesTheta)
        }
    }

    // ---- 语法树 ----

    private sealed interface Node {
        fun eval(x: Double, y: Double, theta: Double): Double
    }

    private class ConstNode(private val value: Double) : Node {
        override fun eval(x: Double, y: Double, theta: Double): Double = value
    }

    private class VarNode(private val slot: Int) : Node {
        override fun eval(x: Double, y: Double, theta: Double): Double = when (slot) {
            SLOT_X -> x
            SLOT_Y -> y
            else -> theta
        }
    }

    private class UnaryNode(private val negate: Boolean, private val child: Node) : Node {
        override fun eval(x: Double, y: Double, theta: Double): Double {
            val value = child.eval(x, y, theta)
            return if (negate) -value else value
        }
    }

    private class BinaryNode(
        private val op: Char,
        private val left: Node,
        private val right: Node
    ) : Node {
        override fun eval(x: Double, y: Double, theta: Double): Double {
            val a = left.eval(x, y, theta)
            val b = right.eval(x, y, theta)
            return when (op) {
                '+' -> a + b
                '-' -> a - b
                '*' -> a * b
                '/' -> a / b
                '%' -> a % b
                '^' -> power(a, b)
                else -> Double.NaN
            }
        }
    }

    private class CallNode(private val fn: (Double) -> Double, private val arg: Node) : Node {
        override fun eval(x: Double, y: Double, theta: Double): Double =
            fn(arg.eval(x, y, theta))
    }

    private class MultiCallNode(
        private val fn: (Double, Double) -> Double,
        private val first: Node,
        private val second: Node
    ) : Node {
        override fun eval(x: Double, y: Double, theta: Double): Double =
            fn(first.eval(x, y, theta), second.eval(x, y, theta))
    }

    private class Parser(private val src: String) {
        private var pos = 0
        private var depth = 0
        var usesX = false
            private set
        var usesY = false
            private set
        var usesTheta = false
            private set

        fun parseAll(): Node {
            val node = parseExpr()
            skipSpace()
            if (pos < src.length) {
                throw IllegalArgumentException("第 ${pos + 1} 个字符「${src[pos]}」看不懂")
            }
            return node
        }

        private fun skipSpace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun peek(): Char? {
            skipSpace()
            return src.getOrNull(pos)
        }

        private fun parseExpr(): Node {
            var node = parseTerm()
            while (true) {
                val c = peek() ?: return node
                if (c == '+' || c == '-') {
                    pos++
                    node = BinaryNode(c, node, parseTerm())
                } else {
                    return node
                }
            }
        }

        private fun parseTerm(): Node {
            var node = parseUnary()
            while (true) {
                val c = peek() ?: return node
                when {
                    c == '*' || c == '/' || c == '%' -> {
                        pos++
                        node = BinaryNode(c, node, parseUnary())
                    }
                    // 隐式乘法：2x、2(x+1)、(x+1)(x-1)、3sin(x)、2θ。
                    // 注意函数名后面的括号在 parsePrimary 里已经吃掉，
                    // 所以这里不会把 sin(x) 拆成 sin * (x)。
                    startsAtom(c) -> node = BinaryNode('*', node, parseUnary())
                    else -> return node
                }
            }
        }

        /** 该字符能否作为一个「原子」的开头（数字、变量、函数名、左括号）。 */
        private fun startsAtom(c: Char): Boolean =
            c == '(' || c.isDigit() || c == '.' || c.isLetter() || c == 'θ' || c == 'π'

        private fun parseUnary(): Node {
            val c = peek() ?: throw IllegalArgumentException("表达式在这里就结束了")
            if (c == '+') {
                pos++
                return parseUnary()
            }
            if (c == '-') {
                pos++
                // -x^2 必须是 -(x^2)：负号作用在一个「幂」上，而不是 ( -x )^2
                return UnaryNode(negate = true, child = parseUnary())
            }
            return parsePower()
        }

        private fun parsePower(): Node {
            val base = parsePrimary()
            var result = base
            while (true) {
                when (peek()) {
                    '^' -> {
                        pos++
                        result = BinaryNode('^', result, parseUnary())
                    }
                    '*' -> {
                        if (src.getOrNull(pos + 1) != '*') return result
                        pos += 2
                        result = BinaryNode('^', result, parseUnary())
                    }
                    '²', '³' -> {
                        pos++
                        result = BinaryNode('^', result, ConstNode(if (src[pos - 1] == '²') 2.0 else 3.0))
                    }
                    else -> return result
                }
            }
        }

        private inline fun <T> nested(block: () -> T): T {
            depth++
            if (depth > MAX_NESTING_DEPTH) throw IllegalArgumentException("括号或函数嵌套太深了，请拆成几个简单表达式")
            return try {
                block()
            } finally {
                depth--
            }
        }

        private fun parsePrimary(): Node {
            val c = peek() ?: throw IllegalArgumentException("表达式在这里就结束了")
            if (c == '(') {
                pos++
                return nested {
                    val inner = parseExpr()
                    if (peek() != ')') throw IllegalArgumentException("括号没有配对，请检查左右括号")
                    pos++
                    inner
                }
            }
            if (c.isDigit() || c == '.') return ConstNode(parseNumber())
            if (c.isLetter() || c == 'θ' || c == 'π') return parseName()
            throw IllegalArgumentException("第 ${pos + 1} 个字符「$c」看不懂")
        }

        private fun parseNumber(): Double {
            val start = pos
            while (pos < src.length && (src[pos].isDigit() || src[pos] == '.')) pos++
            // 科学计数法：1e-3、2.5E6
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                val after = src.getOrNull(pos + 1)
                val afterSign = src.getOrNull(pos + 2)
                if (after != null && (after.isDigit() || ((after == '+' || after == '-') &&
                            afterSign != null && afterSign.isDigit()))
                ) {
                    pos++
                    if (src[pos] == '+' || src[pos] == '-') pos++
                    while (pos < src.length && src[pos].isDigit()) pos++
                }
            }
            val text = src.substring(start, pos)
            return text.toDoubleOrNull()
                ?: throw IllegalArgumentException("「$text」不是一个数")
        }

        private fun parseName(): Node {
            // θ 是单字符名字：学生打不出 theta 时直接敲 θ
            if (src[pos] == 'θ' || src[pos] == 'π') {
                pos++
                if (src[pos - 1] == 'π') return ConstNode(Math.PI)
                usesTheta = true
                return VarNode(SLOT_THETA)
            }
            val start = pos
            // 名字里允许带数字：`log2` 是一个函数名，不能读成 `log` 后面跟个 2。
            // （数字开头的 `2e3` 走 parseNumber 的科学计数法分支，与这里无关。）
            while (pos < src.length && (src[pos].isLetter() || src[pos].isDigit())) pos++
            val raw = src.substring(start, pos)
            when (raw.lowercase()) {
                // 常量可以直接跟运算符；函数必须带括号
                "pi", "π" -> return ConstNode(Math.PI)
                "e" -> return ConstNode(Math.E)
                "x" -> {
                    usesX = true
                    return VarNode(SLOT_X)
                }
                "y" -> {
                    usesY = true
                    return VarNode(SLOT_Y)
                }
                // t 也认作 θ：极坐标/参数方程里两种写法都很常见
                "theta", "t" -> {
                    usesTheta = true
                    return VarNode(SLOT_THETA)
                }
            }
            if (peek() != '(') {
                throw IllegalArgumentException(
                    "不认识的名称「$raw」；请检查变量拼写，函数名后面要加括号，例如 sin(x)、log(x, 2)"
                )
            }
            pos++
            return nested {
                val arguments = mutableListOf(parseExpr())
                while (peek() == ',') {
                    pos++
                    arguments += parseExpr()
                }
                if (peek() != ')') throw IllegalArgumentException("函数 $raw 的括号没有配对，请检查逗号和括号")
                pos++
                val name = raw.lowercase()
                val single = FUNCTIONS[name]
                when {
                    single != null && arguments.size == 1 -> CallNode(single, arguments[0])
                    name == "log" && arguments.size == 2 ->
                        MultiCallNode(::logWithBase, arguments[0], arguments[1])
                    name == "root" && arguments.size == 2 ->
                        MultiCallNode(::root, arguments[0], arguments[1])
                    name == "pow" && arguments.size == 2 ->
                        MultiCallNode(::power, arguments[0], arguments[1])
                    name in TWO_ARGUMENT_FUNCTIONS ->
                        throw IllegalArgumentException("函数 $raw 需要两个参数，用逗号分隔，例如 log(x, 2)")
                    single != null ->
                        throw IllegalArgumentException("函数 $raw 只接受一个参数")
                    else -> throw IllegalArgumentException(
                        "暂不支持函数「$raw」；常用写法有 sin、cos、tan、abs、sqrt、ln、log(x, 2)、exp"
                    )
                }
            }
        }
    }
}

/** 变量槽位：语法树里存下标，求值按槽取（避免每个采样点分配 Map）。 */
private const val SLOT_X = 0
private const val SLOT_Y = 1
private const val SLOT_THETA = 2

private fun logWithBase(value: Double, base: Double): Double =
    if (base > 0.0 && base != 1.0) Math.log(value) / Math.log(base) else Double.NaN

private fun root(value: Double, degree: Double): Double {
    if (degree == 0.0 || !degree.isFinite()) return Double.NaN
    if (value < 0.0) {
        val integerDegree = degree == Math.floor(degree)
        return if (integerDegree && degree.toInt() % 2 != 0) -Math.pow(-value, 1.0 / degree) else Double.NaN
    }
    return Math.pow(value, 1.0 / degree)
}

/**
 * 函数表。
 *
 * 与 [power] 同理放文件级：语法树节点是嵌套类，读不到外层 companion 的成员。
 */
private val FUNCTIONS: Map<String, (Double) -> Double> = mapOf(
    "sqrt" to { v: Double -> Math.sqrt(v) },
    "cbrt" to { v: Double -> Math.cbrt(v) },
    "abs" to { v: Double -> Math.abs(v) },
    "sin" to { v: Double -> Math.sin(v) },
    "cos" to { v: Double -> Math.cos(v) },
    "tan" to { v: Double -> Math.tan(v) },
    "asin" to { v: Double -> Math.asin(v) },
    "acos" to { v: Double -> Math.acos(v) },
    "atan" to { v: Double -> Math.atan(v) },
    "arcsin" to { v: Double -> Math.asin(v) },
    "arccos" to { v: Double -> Math.acos(v) },
    "arctan" to { v: Double -> Math.atan(v) },
    "sinh" to { v: Double -> Math.sinh(v) },
    "cosh" to { v: Double -> Math.cosh(v) },
    "tanh" to { v: Double -> Math.tanh(v) },
    "exp" to { v: Double -> Math.exp(v) },
    "ln" to { v: Double -> Math.log(v) },
    "log" to { v: Double -> Math.log10(v) },
    "lg" to { v: Double -> Math.log10(v) },
    "log2" to { v: Double -> Math.log(v) / Math.log(2.0) },
    "floor" to { v: Double -> Math.floor(v) },
    "ceil" to { v: Double -> Math.ceil(v) },
    "round" to { v: Double -> Math.round(v).toDouble() },
    "sign" to { v: Double -> Math.signum(v) }
)

/**
 * 幂：负底数的分数次幂在实数域没有定义（`(-8)^(1/3)`）。
 *
 * `Math.pow(-8.0, 1.0/3)` 返回 NaN——这对**绘图**是正确行为（曲线在那里断开），
 * 但 `(-2)^3` 这类整数次幂必须算得出来。所以整数指数走连乘，其余交给 `Math.pow`。
 *
 * 放文件级而不是 companion 里：语法树节点是**嵌套类**，看不到外层 companion
 * 的成员（Kotlin 不允许隐式外层访问），放这里两侧都能直接用。
 */
private fun power(base: Double, exponent: Double): Double =
    if (exponent == Math.floor(exponent) && !exponent.isInfinite() &&
        Math.abs(exponent) <= 64
    ) {
        var result = 1.0
        val times = Math.abs(exponent).toInt()
        repeat(times) { result *= base }
        if (exponent < 0) 1.0 / result else result
    } else {
        Math.pow(base, exponent)
    }
