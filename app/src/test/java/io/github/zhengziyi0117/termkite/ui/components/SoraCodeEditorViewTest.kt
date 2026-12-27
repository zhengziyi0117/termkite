package io.github.zhengziyi0117.termkite.ui.components

import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class SoraCodeEditorViewTest {
    @Test
    fun dragAndPinchKeepTheSheetOutUntilUpOrCancel() {
        for (end in listOf(MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL)) {
            val events = listOf(
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_POINTER_DOWN,
                MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_MOVE, end,
            )
            assertEquals(listOf(true, null, null, null, null, false), events.map(::editorDisallowInterceptRequest))
        }
    }
}
