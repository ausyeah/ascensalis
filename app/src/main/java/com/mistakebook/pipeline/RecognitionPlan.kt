package com.mistakebook.pipeline

/**
 * 一次识别的执行路线。
 *
 * 由 [RecognitionPlan.decide] 依据设置与当前配置纯函数式地产出，
 * [RecognitionEngine] 只负责执行，不自己拍脑袋——分支集中一处才可单测。
 */
sealed interface RecognitionPlan {

    /** 本地读取纯文本 PDF，不调用远程 OCR。 */
    object Mineru : RecognitionPlan

    /** 用**当前默认/会话大模型**直连看图，输出结构化题目。 */
    object LlmDirect : RecognitionPlan

    /**
     * 自动回落链：MinerU 优先，失败后用当前多模态大模型整理同一张原图。
     *
     * 依次尝试 [routes] 里的每一条，**中途失败不中断**；
     * 全部失败才由执行层报错。
     */
    data class Chain(val routes: List<Route>) : RecognitionPlan

    /**
     * 两条路都走不通，[reason] 是把两条路都说清楚的用户可读原因。
     * 不抛异常：这是「配置不满足」而不是「执行出错」，交给调用方
     * 以任务失败的形式落库展示（与其它失败同一套 UI）。
     */
    data class Unavailable(val reason: String) : RecognitionPlan

    /** 链里的一条具体路线。 */
    enum class Route {
        /** MinerU 文档解析（逐字抽文字 + LaTeX）。 */
        MINERU,

        CURRENT_LLM
    }

    companion object {

        /**
         * 识别路线决策（**纯函数，可 JVM 单测**）。
         *
         * 统一自动策略：同时配置 MinerU 与大模型时先 MinerU、再大模型；
         * 只有大模型时原图直连；两者都未配置时给出可操作的提示。
         * 不再读取旧的识别方式或独立识图模型设置。
         */
        fun decide(
            mineruConfigured: Boolean,
            llmConfigured: Boolean
        ): RecognitionPlan = when {
            mineruConfigured && llmConfigured ->
                Chain(listOf(Route.MINERU, Route.CURRENT_LLM))
            mineruConfigured -> Unavailable(
                "MinerU 已配置，还需要在设置中配置支持多模态的大模型来整理识别结果。"
            )
            llmConfigured -> LlmDirect
            else -> Unavailable(
                "请先在设置中配置 MinerU Key 或多模态大模型，再开始识别。"
            )
        }
    }
}
