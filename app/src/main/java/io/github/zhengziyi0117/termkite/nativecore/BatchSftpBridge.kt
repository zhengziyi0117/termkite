package io.github.zhengziyi0117.termkite.nativecore

/** JNI operates on a specific SSH session and the exact attributes captured in the file listing. */
internal object BatchSftpBridge {
    init {
        System.loadLibrary("termkite_core")
    }

    @JvmStatic
    external fun checkedItem(
        session: Long,
        path: String,
        kind: Int,
        size: Long,
        modified: Long,
        local: String,
        lease: String,
    ): String
}
