package dev.balearic

import dev.balearic.tools.Guard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardTest {
    private val roots = listOf("/sdcard/Balearic/", "/data/local/tmp/", "/data/user/0/dev.balearic/cache/uploads/")

    @Test fun allowsSandbox() {
        assertTrue(Guard.isPathAllowed("/sdcard/Balearic/test.db", null, roots))
        assertTrue(Guard.isPathAllowed("/sdcard/Balearic", null, roots))
        assertTrue(Guard.isPathAllowed("/data/local/tmp/app.apk", null, roots))
    }

    @Test fun blocksPersonalFiles() {
        assertFalse(Guard.isPathAllowed("/sdcard/DCIM/Camera/a.jpg", null, roots))
        assertFalse(Guard.isPathAllowed("/sdcard/Download/x.pdf", null, roots))
        assertFalse(Guard.isPathAllowed("/sdcard/BalearicEvil/x", null, roots))
    }

    @Test fun blocksTraversalAndRelative() {
        assertFalse(Guard.isPathAllowed("/sdcard/Balearic/../DCIM/a.jpg", null, roots))
        assertFalse(Guard.isPathAllowed("sdcard/Balearic/a", null, roots))
        assertFalse(Guard.isPathAllowed("/data/local/tmp/../../data/x", null, roots))
    }

    @Test fun runAsLimitedToThatApp() {
        assertTrue(Guard.isPathAllowed("/data/data/com.me.app/databases/db", "com.me.app", roots))
        assertTrue(Guard.isPathAllowed("/data/user/0/com.me.app/files/x", "com.me.app", roots))
        assertFalse(Guard.isPathAllowed("/data/data/com.other/files/x", "com.me.app", roots))
        assertFalse(Guard.isPathAllowed("/sdcard/DCIM/a.jpg", "com.me.app", roots))
    }
}
