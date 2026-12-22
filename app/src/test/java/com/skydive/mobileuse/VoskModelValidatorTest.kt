package com.skydive.mobileuse

import com.skydive.mobileuse.audio.VoskModelValidator
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoskModelValidatorTest {

    @Test
    fun rejectsZipSlipAndStripsRootPrefixSafely() {
        val root = Files.createTempDirectory("vosk_zip_test").toFile()
        try {
            assertTrue(VoskModelValidator.isSafeZipEntryPath(root, "am/final.mdl"))
            assertTrue(VoskModelValidator.isSafeZipEntryPath(root, "conf/mfcc.conf"))
            assertFalse(VoskModelValidator.isSafeZipEntryPath(root, "../evil.txt"))
            assertFalse(VoskModelValidator.isSafeZipEntryPath(root, "am/../../evil.txt"))
            assertFalse(VoskModelValidator.isSafeZipEntryPath(root, "/etc/passwd"))
            assertFalse(VoskModelValidator.isSafeZipEntryPath(root, ""))
            assertFalse(VoskModelValidator.isSafeZipEntryPath(root, "bad\u0000name"))

            assertNull(VoskModelValidator.stripTopLevelFolder("vosk-model-small-en-us-0.15", "vosk-model-small-en-us-0.15"))
            assertNull(VoskModelValidator.stripTopLevelFolder("vosk-model-small-en-us-0.15/", "vosk-model-small-en-us-0.15"))
            assertEquals(
                "am/final.mdl",
                VoskModelValidator.stripTopLevelFolder("vosk-model-small-en-us-0.15/am/final.mdl", "vosk-model-small-en-us-0.15"),
            )
            assertEquals(
                "graph/Gr.fst",
                VoskModelValidator.stripTopLevelFolder("graph/Gr.fst", "vosk-model-small-en-us-0.15"),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun validatesRequiredModelDirectories() {
        val modelDir = Files.createTempDirectory("vosk_model_dir").toFile()
        try {
            assertFalse(VoskModelValidator.hasRequiredModelDirs(modelDir))
            File(modelDir, "am").mkdirs()
            File(modelDir, "conf").mkdirs()
            File(modelDir, "graph").mkdirs()
            // Empty directories should not pass validation.
            assertFalse(VoskModelValidator.hasRequiredModelDirs(modelDir))

            File(modelDir, "am/final.mdl").writeText("x")
            File(modelDir, "conf/model.conf").writeText("x")
            assertFalse(VoskModelValidator.hasRequiredModelDirs(modelDir))

            File(modelDir, "graph/HCLr.fst").writeText("x")
            assertTrue(VoskModelValidator.hasRequiredModelDirs(modelDir))
        } finally {
            modelDir.deleteRecursively()
        }
    }
}
