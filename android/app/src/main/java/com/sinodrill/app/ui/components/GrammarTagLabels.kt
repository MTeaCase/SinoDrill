package com.sinodrill.app.ui.components

object GrammarTagLabels {
    private val LABELS = mapOf(
        "tongjia" to "通假字",
        "gujin_yiyi" to "古今异义",
        "pianyi_fuci" to "偏义复词",
        "cilei_huoyong" to "词类活用",
        "ming_zuo_dong" to "名作动",
        "ming_zuo_zhuang" to "名作状",
        "xing_zuo_dong" to "形作动",
        "xing_zuo_ming" to "形作名",
        "dong_zuo_ming" to "动作名",
        "shidong" to "使动用法",
        "yidong" to "意动用法",
        "weidong" to "为动用法",
        "panduanju" to "判断句",
        "beidongju" to "被动句",
        "shenglueju" to "省略句",
        "daozhuangju" to "倒装句",
        "binyu_qianzhi" to "宾语前置",
        "dingyu_houzhi" to "定语后置",
        "zhuangyu_houzhi" to "状语后置",
        "zhuwei_daozhuang" to "主谓倒装",
        "guding_jushi" to "固定句式",
        "xuci_usage" to "虚词用法",
        "special_syntax" to "特殊句式",
        "shici_usage" to "实词"
    )

    fun labelFor(tag: String): String = LABELS[tag] ?: tag
}
