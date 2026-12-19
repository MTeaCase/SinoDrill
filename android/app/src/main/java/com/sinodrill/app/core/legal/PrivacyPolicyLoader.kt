package com.sinodrill.app.core.legal

import android.content.Context
import com.sinodrill.app.core.model.PrivacyPolicy
import kotlinx.serialization.json.Json

object PrivacyPolicyLoader {
    private val json = Json { ignoreUnknownKeys = true }

    fun loadFromAssets(context: Context): PrivacyPolicy {
        return runCatching {
            context.assets.open("legal/privacy_policy.json").bufferedReader().use {
                json.decodeFromString<PrivacyPolicy>(it.readText())
            }
        }.getOrDefault(
            PrivacyPolicy(
                policyVersion = 1,
                title = "SinoDrill（文言精练）隐私协议",
                summary = "SinoDrill 坚持离线优先、零广告、零追踪：你的学习记录默认仅保存在本机，不强制注册账号。"
            )
        )
    }
}
