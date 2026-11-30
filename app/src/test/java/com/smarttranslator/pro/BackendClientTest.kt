package com.smarttranslator.pro

import com.smarttranslator.pro.data.net.BackendClient
import com.smarttranslator.pro.data.net.BackendException
import com.smarttranslator.pro.data.net.BackendTranslateRequest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.InetAddress

/** Ελέγχει την πραγματική επικοινωνία HTTP με ένα τοπικό HTTPS server (MockWebServer). */
class BackendClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: BackendClient

    @Before
    fun setUp() {
        val localhost = InetAddress.getByName("localhost").canonicalHostName
        val cert = HeldCertificate.Builder().addSubjectAlternativeName(localhost).build()
        val serverCerts = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val clientCerts = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        server.start()
        val http = OkHttpClient.Builder()
            .sslSocketFactory(clientCerts.sslSocketFactory(), clientCerts.trustManager)
            .build()
        client = BackendClient(http)
    }

    @After
    fun tearDown() = server.shutdown()

    private fun base() = server.url("/").toString().trimEnd('/')

    @Test
    fun translate_success_sendsTokenAndParses() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"translatedText":"Hello","detectedSource":"el","provider":"deepl"}"""))
        val r = client.translate(base(), "secret", BackendTranslateRequest("Γεια", "auto", "en"))
        assertEquals("Hello", r.translatedText)
        assertEquals("el", r.detectedSource)
        val req = server.takeRequest()
        assertEquals("/v1/translate", req.path)
        assertEquals("secret", req.getHeader("X-App-Token"))
        assertTrue(req.body.readUtf8().contains("\"target\":\"en\""))
    }

    @Test
    fun translate_unauthorized() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"bad token"}"""))
        expectKind(BackendException.Kind.UNAUTHORIZED) { client.translate(base(), "x", BackendTranslateRequest("a", "en", "el")) }
    }

    @Test
    fun translate_quota() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(456))
        expectKind(BackendException.Kind.QUOTA) { client.translate(base(), "", BackendTranslateRequest("a", "en", "el")) }
    }

    @Test
    fun translate_badJson() = runBlocking {
        server.enqueue(MockResponse().setBody("<html>oops</html>"))
        expectKind(BackendException.Kind.BAD_RESPONSE) { client.translate(base(), "", BackendTranslateRequest("a", "en", "el")) }
    }

    @Test
    fun notConfigured_whenNotHttps() = runBlocking {
        expectKind(BackendException.Kind.NOT_CONFIGURED) { client.translate("http://example.com", "", BackendTranslateRequest("a", "en", "el")) }
        expectKind(BackendException.Kind.NOT_CONFIGURED) { client.translate("", "", BackendTranslateRequest("a", "en", "el")) }
    }

    @Test
    fun unreachable_isNoInternet() = runBlocking {
        val url = base()
        server.shutdown()
        try {
            client.translate(url, "", BackendTranslateRequest("a", "en", "el"))
            fail("expected exception")
        } catch (e: BackendException) {
            assertTrue(e.kind == BackendException.Kind.NO_INTERNET || e.kind == BackendException.Kind.TIMEOUT)
        }
    }

    @Test
    fun health_ok() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"ok":true,"provider":"libre","version":"1.0"}"""))
        val h = client.health(base(), "")
        assertTrue(h.ok)
        assertEquals("libre", h.provider)
        assertEquals("GET", server.takeRequest().method)
    }

    @Test
    fun statusMapping() {
        assertEquals(BackendException.Kind.UNAUTHORIZED, BackendClient.kindFor(403))
        assertEquals(BackendException.Kind.QUOTA, BackendClient.kindFor(429))
        assertEquals(BackendException.Kind.BAD_REQUEST, BackendClient.kindFor(400))
        assertEquals(BackendException.Kind.SERVER, BackendClient.kindFor(502))
    }

    private suspend fun expectKind(kind: BackendException.Kind, block: suspend () -> Unit) {
        try {
            block()
            fail("expected $kind")
        } catch (e: BackendException) {
            assertEquals(kind, e.kind)
        }
    }
}
