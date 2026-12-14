package com.nchat.app.contract

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The native CameraX modules must move together so their Java and JNI pieces stay compatible. */
class CameraXVersionContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "app/build.gradle").isFile }

    @Test
    fun cameraModulesStayOnThe16KbAlignedStableRelease() {
        val gradle = File(root, "app/build.gradle").readText()
        val dependencies = Regex("""implementation\s+['"]androidx\.camera:([^:]+):([^'"]+)['"]""")
            .findAll(gradle)
            .associate { it.groupValues[1] to it.groupValues[2] }

        assertEquals(
            "all five CameraX modules must be declared together",
            setOf("camera-core", "camera-camera2", "camera-lifecycle", "camera-view", "camera-video"),
            dependencies.keys
        )
        assertEquals("keep every CameraX module on the tested stable release", setOf("1.7.0"), dependencies.values.toSet())
    }
}
