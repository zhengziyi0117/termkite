package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.SftpFileContentDto
import io.github.zhengziyi0117.termkite.nativecore.SftpWriteResultDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Shared, unit-testable state holder for remote text file viewing & editing
 * across both SftpScreen and ChatRemoteFileViewerSheet.
 *
 * Safety invariants:
 * - [readError] and [saveError] are strictly separated: a save error NEVER replaces or
 *   unmounts the editor, and NEVER discards [draftText].
 * - Saving requires an attached editor (non-null text snapshot from the editor) so a detached
 *   view reference can NEVER silently write an empty string and truncate the remote file.
 * - Intentional clearing of a file (attached editor returning `""`) IS allowed.
 * - Non-UTF8 (lossy-decoded), truncated, binary, or symlink files are read-only to prevent
 *   silent encoding corruption or breaking symlinks.
 */
data class RemoteFileEditorUiState(
    val loading: Boolean = true,
    val content: SftpFileContentDto? = null,
    val readError: String? = null,
    val saveError: String? = null,
    val statusNotice: String? = null,
    val editMode: Boolean = false,
    val saving: Boolean = false,
    val draftText: String = "",
) {
    val readOnlyReason: String?
        get() {
            val c = content ?: return null
            return when {
                c.isBinary -> "二进制文件不支持文本编辑"
                c.truncated -> "文件过大仅加载了前段预览，不支持直接保存"
                c.isLossyUtf8 -> "检测到非 UTF-8 编码，已锁定为只读以防覆盖破坏原编码"
                c.isSymlink -> "目标为符号链接，已锁定为只读以防破坏链接关系"
                else -> null
            }
        }

    val canEdit: Boolean
        get() = content != null && readOnlyReason == null
}

class RemoteFileEditorController(
    private val readFile: suspend () -> Result<SftpFileContentDto>,
    private val writeFile: suspend (content: String, expectedMtime: Long, expectedSize: Long) -> Result<SftpWriteResultDto>,
) {
    private val _state = MutableStateFlow(RemoteFileEditorUiState())
    val state: StateFlow<RemoteFileEditorUiState> = _state.asStateFlow()

    suspend fun load() {
        _state.value = RemoteFileEditorUiState(loading = true)
        readFile()
            .onSuccess { dto ->
                _state.value = RemoteFileEditorUiState(
                    loading = false,
                    content = dto,
                    draftText = dto.content,
                )
            }
            .onFailure { err ->
                _state.value = RemoteFileEditorUiState(
                    loading = false,
                    readError = err.message ?: "读取远端文件失败",
                )
            }
    }

    fun enterEditMode(): Boolean {
        val current = _state.value
        if (!current.canEdit) {
            _state.update { it.copy(saveError = current.readOnlyReason ?: "当前文件不可编辑") }
            return false
        }
        _state.update {
            it.copy(
                editMode = true,
                saveError = null,
                statusNotice = null,
                draftText = it.content?.content ?: it.draftText,
            )
        }
        return true
    }

    fun cancelEditMode() {
        _state.update {
            it.copy(
                editMode = false,
                saveError = null,
                draftText = it.content?.content.orEmpty(),
            )
        }
    }

    fun clearSaveError() {
        _state.update { it.copy(saveError = null) }
    }

    /**
     * Attempts to save the current editor contents.
     *
     * @param editorTextSnapshot Must come from an attached editor (`controller.readTextOrNull()`).
     *   Passing `null` indicates the editor is detached/unavailable and is ALWAYS rejected to
     *   prevent accidental truncation. Passing `""` when attached intentionally saves an empty file.
     */
    suspend fun save(editorTextSnapshot: String?): Boolean {
        val current = _state.value
        val base = current.content
        if (current.saving) return false
        if (!current.editMode || base == null || !current.canEdit) {
            _state.update { it.copy(saveError = current.readOnlyReason ?: "当前未处于可保存编辑状态") }
            return false
        }
        if (editorTextSnapshot == null) {
            _state.update { it.copy(saveError = "编辑器尚未就绪，已阻止保存以保护远端原文件") }
            return false
        }

        // Persist the exact draft before attempting network I/O so retry sends identical text.
        _state.update {
            it.copy(
                saving = true,
                saveError = null,
                statusNotice = null,
                draftText = editorTextSnapshot,
            )
        }

        val expectedMtime = if (base.modifiedSec > 0L) base.modifiedSec else -1L
        val expectedSize = base.size

        val res = writeFile(editorTextSnapshot, expectedMtime, expectedSize)
        return res.fold(
            onSuccess = { writeResult ->
                _state.update { st ->
                    val updatedDto = base.copy(
                        content = editorTextSnapshot,
                        size = writeResult.size,
                        modifiedSec = if (writeResult.modifiedSec > 0L) writeResult.modifiedSec else base.modifiedSec,
                    )
                    st.copy(
                        saving = false,
                        editMode = false,
                        content = updatedDto,
                        draftText = editorTextSnapshot,
                        saveError = null,
                        statusNotice = "已安全保存 (${writeResult.size} B)",
                    )
                }
                true
            },
            onFailure = { err ->
                // Keep editMode=true, keep editor mounted, keep draftText intact for safe retry!
                _state.update { st ->
                    st.copy(
                        saving = false,
                        editMode = true,
                        draftText = editorTextSnapshot,
                        saveError = err.message ?: "保存失败，远端原文件未受影响",
                        statusNotice = null,
                    )
                }
                false
            },
        )
    }
}
