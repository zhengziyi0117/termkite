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
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteFileIconTest {
    @Test
    fun directoryWinsOverExtension() {
        assertEquals(Icons.Rounded.Folder, remoteFileIcon("docs.zip", isDirectory = true))
    }

    @Test
    fun fileTypesUseTheLastExtensionIgnoringCase() {
        assertEquals(Icons.Outlined.Code, remoteFileIcon("app.test.ts", false))
        assertEquals(Icons.Outlined.Terminal, remoteFileIcon("start.SH", false))
        assertEquals(Icons.Outlined.DataObject, remoteFileIcon(".env", false))
        assertEquals(Icons.Outlined.PictureAsPdf, remoteFileIcon("report.PDF", false))
        assertEquals(Icons.Outlined.Image, remoteFileIcon("cover.PnG", false))
        assertEquals(Icons.Outlined.Description, remoteFileIcon("README.md", false))
        assertEquals(Icons.Outlined.FolderZip, remoteFileIcon("data.tar.gz", false))
        assertEquals(Icons.AutoMirrored.Outlined.InsertDriveFile, remoteFileIcon("sh", false))
        assertEquals(Icons.AutoMirrored.Outlined.InsertDriveFile, remoteFileIcon("api.ts.unknown", false))
    }
}
