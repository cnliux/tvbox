package com.tvbox.app.spider

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class JarLoaderHashTest {
    @Test
    fun `verifyFile checks actual file bytes for sha256 and md5`() {
        val file = File.createTempFile("jar-hash", ".bin")
        try {
            file.writeBytes("hello".toByteArray(Charsets.UTF_8))
            assertTrue(
                JarLoader.verifyFile(
                    file,
                    "sha256",
                    "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
                ),
            )
            assertTrue(
                JarLoader.verifyFile(
                    file,
                    "md5",
                    "5d41402abc4b2a76b9719d911017c592",
                ),
            )
            assertFalse(JarLoader.verifyFile(file, "sha256", "deadbeef"))
            assertFalse(JarLoader.verifyFile(file, "sha256", ""))
        } finally {
            file.delete()
        }
    }
}
