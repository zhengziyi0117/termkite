package io.github.zhengziyi0117.termkite.nativecore

import kotlinx.serialization.Serializable

@Serializable
internal data class AiAccountsDto(val state: String, val tools: List<AccountToolDto> = emptyList())

@Serializable
internal data class AccountToolDto(
    val tool: String,
    val available: Boolean,
    val active: String,
    val applied: Boolean,
    val profiles: List<AccountProfileDto>,
)

@Serializable
internal data class AccountProfileDto(val name: String, val label: String, val oauth: Boolean)
