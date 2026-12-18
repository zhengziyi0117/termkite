package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class DaemonUiPolicyTest {
    @Test fun onlyDetectedHarnessesAreSelectable() {
        val probe = Json.decodeFromString<AiProbeDto>("""{"installed":true,"installed_harnesses":["codex","unsupported"],"acp_providers":["acp:local","codex","acp:local"]}""")
        assertEquals(listOf("codex","acp:local"),DaemonUiPolicy.launchable(probe))
        assertTrue(DaemonUiPolicy.launchable(probe.copy(installed=false)).isEmpty())
        assertTrue(DaemonUiPolicy.launchable(AiProbeDto(installed=true)).isEmpty())
    }

    @Test fun approvalsNeedBothTargetAndExactLiveRequestAndQuestionsUseSnapshotTarget() {
        val s = AiChatSnapshotDto(targetId="x",pendingApproval=PendingApprovalDto(targetId="x", requestId="r"))
        assertTrue(DaemonUiPolicy.permitsDecision("x",s,"r","allow"))
        assertFalse(DaemonUiPolicy.permitsDecision("y",s,"r","allow"))
        assertFalse(DaemonUiPolicy.permitsDecision("x",s,"old","deny"))
        assertFalse(DaemonUiPolicy.permitsDecision("x",s.copy(pendingApproval=s.pendingApproval?.copy(targetId="y")),"r","allow"))
        val q=s.copy(pendingApproval=null,pendingQuestion=PendingQuestionDto(requestId="q"))
        assertTrue(DaemonUiPolicy.permitsDecision("x",q,"q","answer"))
        assertFalse(DaemonUiPolicy.permitsDecision("y",q,"q","answer"))
        assertFalse(DaemonUiPolicy.permitsDecision("x",q,"q","allow"))
    }

    @Test fun usesOnlyCurrentProviderControlsAndExactOpaqueOptions() {
        val ctx=Json.decodeFromString<ChatContextInfoDto>("""{"supported_controls":["mode"],"available_models":["hidden"],"session_options":[{"id":"mode","choices":[{"value":"Case-Sensitive"}]},{"id":"fake","choices":[{"value":"hidden"}]}]}""")
        val picker=DaemonUiPolicy.picker(ctx)
        assertTrue(picker.modelChoices.isEmpty())
        assertEquals(listOf("Case-Sensitive"), picker.sessionOptions.single().choices.map { it.value })
        assertFalse(DaemonUiPolicy.permitsControl("/model demo --reasoning=high", listOf("model")))
        assertTrue(DaemonUiPolicy.permitsControl("/model --reasoning=high", listOf("effort")))
        assertFalse(DaemonUiPolicy.permitsControl("/history", emptyList()))
        assertTrue(DaemonUiPolicy.permitsControl("/diff", emptyList()))
    }
}
