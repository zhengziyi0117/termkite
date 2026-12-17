package io.github.zhengziyi0117.termkite.ui.components

import io.github.zhengziyi0117.termkite.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiStatusTextTest {
    @Test
    fun mapsKnownDaemonPhrases() {
        assertEquals(AiStatusLabel(R.string.ai_thinking), daemonStatusLabel("正在思考…"))
        assertEquals(AiStatusLabel(R.string.status_ai_turn_interrupted), daemonStatusLabel("任务已中断"))
        assertEquals(AiStatusLabel(R.string.status_ai_process_exit_code, "-9"), daemonStatusLabel("进程已退出 (-9)"))
    }

    @Test
    fun preservesProviderDetailsAndUnknownText() {
        val providerError = "工具回传 50% — do not replace %1\$s"
        assertEquals(
            AiStatusLabel(R.string.status_ai_request_failed, providerError),
            daemonStatusLabel("请求失败: $providerError"),
        )
        assertEquals(
            AiStatusLabel(R.string.status_ai_waiting_approval, "shell/tool"),
            daemonStatusLabel("等待审批 · shell/tool"),
        )
        assertNull(daemonStatusLabel(providerError))
        assertNull(daemonStatusLabel("日志: 正在思考…"))
        assertNull(daemonStatusLabel(""))
    }
}
