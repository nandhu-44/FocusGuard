package com.focusguard.app.system

import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BuildIdentityTest {
    @Test fun onlyTheReleaseCertificateCountsAsOfficial() {
        assertEquals(BuildKind.OFFICIAL, BuildIdentity.kind(listOf(BuildIdentity.RELEASE_CERT_SHA256.uppercase())))
        assertEquals(BuildKind.UNOFFICIAL, BuildIdentity.kind(listOf("00".repeat(32))))
        assertEquals(BuildKind.UNOFFICIAL, BuildIdentity.kind(listOf(BuildIdentity.RELEASE_CERT_SHA256, "00".repeat(32))), "an extra signer is not official")
        assertEquals(BuildKind.UNKNOWN, BuildIdentity.kind(emptyList()))
    }

    @Test fun fingerprintsAreLowercaseSha256() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", BuildIdentity.fingerprint("abc".toByteArray()))
    }

    @Test fun theCheckedCertificateIsTheOnePublishedOnTheWebsite() {
        val page = File("../docs/start.html").readText()
        assertTrue(page.contains(">${BuildIdentity.RELEASE_CERT_SHA256}<"), "docs/start.html and the in-app check name the same certificate")
    }

    @Test fun testBuildsAreNeverCalledOfficial() {
        assertNotEquals(BuildKind.OFFICIAL, BuildIdentity.read(ApplicationProvider.getApplicationContext()))
    }
}
