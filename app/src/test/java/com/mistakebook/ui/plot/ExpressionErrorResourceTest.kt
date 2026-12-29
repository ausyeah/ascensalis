package com.mistakebook.ui.plot

import com.mistakebook.R
import com.mistakebook.math.PlotCurve
import org.junit.Assert.assertEquals
import org.junit.Test

class ExpressionErrorResourceTest {

    @Test
    fun `expression errors use localized nontechnical resources`() {
        val cases = listOf(
            IllegalArgumentException("表达式太长了") to R.string.plotter_error_too_long,
            IllegalArgumentException("表达式包含控制字符") to R.string.plotter_error_control_character,
            IllegalArgumentException("嵌套太深") to R.string.plotter_error_nesting,
            IllegalArgumentException("等号右边是空的") to R.string.plotter_error_empty_rhs,
            IllegalArgumentException("等号左边是空的") to R.string.plotter_error_empty_lhs,
            IllegalArgumentException("括号没有配对") to R.string.plotter_error_parentheses,
            IllegalArgumentException("不认识的名称 q") to R.string.plotter_error_unknown_name,
            IllegalArgumentException("暂不支持函数 foo") to R.string.plotter_error_unsupported_function,
            IllegalArgumentException("log 需要两个参数") to R.string.plotter_error_two_arguments,
            IllegalArgumentException("sin 只接受一个参数") to R.string.plotter_error_one_argument,
            IllegalArgumentException("极坐标的 r 不能用 x") to R.string.plotter_error_polar_variable,
            IllegalArgumentException("表达式在这里就结束了") to R.string.plotter_error_incomplete,
            IllegalArgumentException("不是一个数") to R.string.plotter_error_number,
            IllegalArgumentException("看不懂这个符号") to R.string.plotter_error_symbol,
            IllegalArgumentException("其他错误") to R.string.plotter_error_generic
        )
        cases.forEach { (error, expected) ->
            assertEquals(error.message, expected, expressionErrorResource(error))
        }
    }

    @Test
    fun `parser failures reach their matching error resources`() {
        val errors = listOf(
            "y=" to R.string.plotter_error_empty_rhs,
            "=x" to R.string.plotter_error_empty_lhs,
            "sin(x" to R.string.plotter_error_parentheses,
            "x+q" to R.string.plotter_error_unknown_name,
            "unknown(x)" to R.string.plotter_error_unsupported_function,
            "root(x)" to R.string.plotter_error_two_arguments,
            "sin(x, y)" to R.string.plotter_error_one_argument,
            "r=x+1" to R.string.plotter_error_polar_variable,
            "x*" to R.string.plotter_error_incomplete
        )
        errors.forEach { (expression, expected) ->
            val error = runCatching { PlotCurve.parse(expression) }.exceptionOrNull()
            assertEquals(expression, expected, expressionErrorResource(error as IllegalArgumentException))
        }
    }
}
