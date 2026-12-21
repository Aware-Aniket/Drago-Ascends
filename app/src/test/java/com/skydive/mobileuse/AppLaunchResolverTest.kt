package com.skydive.mobileuse

import com.skydive.mobileuse.accessibility.AppLaunchResolver
import com.skydive.mobileuse.accessibility.LaunchableApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLaunchResolverTest {

    private val installed = listOf(
        LaunchableApp(label = "Settings", packageName = "com.android.settings"),
        LaunchableApp(label = "YouTube", packageName = "com.google.android.youtube"),
        LaunchableApp(label = "YouTube Music", packageName = "com.google.android.apps.youtube.music"),
        LaunchableApp(label = "Chrome", packageName = "com.android.chrome"),
        LaunchableApp(label = "PhonePe", packageName = "com.phonepe.app"),
        LaunchableApp(label = "Notes Pro", packageName = "com.example.notespro"),
    )

    @Test
    fun resolvesAliasesExactPrefixSubstringAndPackageNames() {
        assertEquals("com.android.settings", AppLaunchResolver.resolvePackage("settings", installed))
        assertEquals("com.google.android.youtube", AppLaunchResolver.resolvePackage("yt", installed))
        assertEquals("com.google.android.youtube", AppLaunchResolver.resolvePackage("YouTube", installed))
        assertEquals("com.android.chrome", AppLaunchResolver.resolvePackage("browser", installed))
        assertEquals("com.google.android.apps.youtube.music", AppLaunchResolver.resolvePackage("youtube mu", installed))
        assertEquals("com.example.notespro", AppLaunchResolver.resolvePackage("notes", installed))
        assertEquals("com.phonepe.app", AppLaunchResolver.resolvePackage("PhonePe", installed))
        assertEquals("com.android.settings", AppLaunchResolver.resolvePackage("com.android.settings", installed))
    }

    @Test
    fun returnsNullForMissingOrBlankApps() {
        assertNull(AppLaunchResolver.resolvePackage("", installed))
        assertNull(AppLaunchResolver.resolvePackage("   ", installed))
        assertNull(AppLaunchResolver.resolvePackage("NonExistentAppXYZ", installed))
        assertNull(AppLaunchResolver.resolvePackage("youtube", emptyList()))
    }
}
