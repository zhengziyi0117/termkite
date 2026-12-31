package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.ui.graphics.vector.ImageVector

internal fun remoteFileIcon(name: String, isDirectory: Boolean): ImageVector {
    if (isDirectory) return Icons.Rounded.Folder
    return when (name.substringAfterLast('.', "").lowercase()) {
        "sh", "zsh", "bash", "fish" -> Icons.Outlined.Terminal
        "kt", "kts", "rs", "ts", "tsx", "js", "jsx", "mjs", "cjs", "py", "go", "java", "c", "cc", "cpp", "h", "hpp",
        "cs", "swift", "rb", "php", "lua", "html", "htm", "css", "scss", "sql", "gradle" -> Icons.Outlined.Code
        "json", "jsonl", "yaml", "yml", "toml", "xml", "ini", "env", "conf", "cfg", "properties" -> Icons.Outlined.DataObject
        "md", "markdown", "mdx", "txt", "log", "csv" -> Icons.Outlined.Description
        "pdf" -> Icons.Outlined.PictureAsPdf
        "png", "jpg", "jpeg", "webp", "gif", "svg", "bmp", "heic", "heif", "avif" -> Icons.Outlined.Image
        "zip", "tar", "gz", "xz", "bz2", "7z", "apk" -> Icons.Outlined.FolderZip
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }
}
