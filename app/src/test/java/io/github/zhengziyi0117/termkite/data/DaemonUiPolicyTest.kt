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

    @Test fun preservesOpaqueModelIdsContainingSpacesWhileRejectingFlagsAndControlChars() {
        val ctx = Json.decodeFromString<ChatContextInfoDto>(
            """{"supported_controls":["model","option"],"model_choices":[
                {"id":"Gemini Neon (High)","label":"Gemini Neon (High)"},
                {"id":"--unsafe","label":"Unsafe"},
                {"id":"bad\nid","label":"Newline"}
            ],"session_options":[
                {"id":"bad key","choices":[{"value":"v"}]},
                {"id":"thought_level","choices":[{"value":"Extra High","name":"Extra High"}]}
            ]}"""
        )
        val picker = DaemonUiPolicy.picker(ctx)
        assertEquals(listOf("Gemini Neon (High)"), picker.modelChoices.map { it.id })
        assertEquals(listOf("thought_level"), picker.sessionOptions.map { it.id })
        assertEquals(listOf("Extra High"), picker.sessionOptions.single().choices.map { it.value })
        assertTrue(DaemonUiPolicy.permitsControl("/model Gemini Neon (High)", listOf("model")))
    }

    @Test fun launchRequestEnforcesContinueLastSupportAndExclusiveResumeId() {
        assertTrue(DaemonUiPolicy.supportsContinueLast("codex"))
        assertTrue(DaemonUiPolicy.supportsContinueLast("agy"))
        assertTrue(DaemonUiPolicy.supportsContinueLast("acp:custom"))
        assertFalse(DaemonUiPolicy.supportsContinueLast("claude"))
        assertFalse(DaemonUiPolicy.supportsContinueLast("CLAUDE"))
        assertFalse(DaemonUiPolicy.supportsContinueLast(""))

        val codexContinue = DaemonUiPolicy.launchRequest("codex", "  ", continueLast = true)
        assertEquals("~", codexContinue.cwd)
        assertTrue(codexContinue.continueLast)
        assertEquals("", codexContinue.resumeSessionId)

        val claudeContinue = DaemonUiPolicy.launchRequest("claude", "/proj", continueLast = true)
        assertFalse(claudeContinue.continueLast)

        val explicitResume = DaemonUiPolicy.launchRequest(
            harness = "codex",
            cwd = "/proj",
            continueLast = true,
            resumeSessionId = "  thread-42  ",
        )
        assertEquals("thread-42", explicitResume.resumeSessionId)
        assertFalse(explicitResume.continueLast)

        val fresh = DaemonUiPolicy.freshSession("agy", "/proj")
        assertFalse(fresh.continueLast)
        assertEquals("", fresh.resumeSessionId)
    }
}
