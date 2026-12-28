package com.engcamera.util

import org.junit.Assert.assertEquals
import org.junit.Test

class SaveFolderTest {
    @Test fun savePathIncludesVolumeAndExactFolder() {
        assertEquals(MediaSaver.SaveFolder("external_primary", "DCIM/Camera/"), MediaSaver.saveFolder(null))
        assertEquals(MediaSaver.SaveFolder("external_primary", "DCIM/水印相机/"),
            MediaSaver.parseFolder("primary:DCIM/水印相机"))
        assertEquals(MediaSaver.SaveFolder("abcd-1234", "工作_1/"),
            MediaSaver.parseFolder("ABCD-1234:工作_1/"))
        assertEquals("", MediaSaver.parseFolder(null).volume)
    }
}
