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

object TextbookLabels {
    private val FULL_NAMES = mapOf(
        "g7a" to "七年级上册",
        "g7b" to "七年级下册",
        "g8a" to "八年级上册",
        "g8b" to "八年级下册",
        "g9a" to "九年级上册",
        "g9b" to "九年级下册",
        "hs_req1" to "高中必修上册",
        "hs_req2" to "高中必修下册",
        "hs_opt1" to "选择性必修上册",
        "hs_opt2" to "选择性必修中册",
        "hs_opt3" to "选择性必修下册"
    )

    private val SHORT_NAMES = mapOf(
        "g7a" to "七上",
        "g7b" to "七下",
        "g8a" to "八上",
        "g8b" to "八下",
        "g9a" to "九上",
        "g9b" to "九下",
        "hs_req1" to "必修上",
        "hs_req2" to "必修下",
        "hs_opt1" to "选必上",
        "hs_opt2" to "选必中",
        "hs_opt3" to "选必下"
    )

    fun fullLabel(volume: String): String = FULL_NAMES[volume] ?: volume
    fun shortLabel(volume: String): String = SHORT_NAMES[volume] ?: volume
}
