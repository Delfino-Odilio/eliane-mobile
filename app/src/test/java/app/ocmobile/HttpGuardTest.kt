package app.ocmobile

import app.ocmobile.data.HttpGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** HTTP público bloqueado; HTTPS e rede local/privada/Tailscale livres. */
class HttpGuardTest {
    @Test fun httpsAlwaysAllowed() {
        assertTrue(HttpGuard.isSafe("https://api.example.com/v1"))
        assertTrue(HttpGuard.isSafe("https://8.8.8.8:4096"))
    }

    @Test fun publicHttpBlocked() {
        assertFalse(HttpGuard.isSafe("http://api.example.com/v1"))
        assertFalse(HttpGuard.isSafe("http://8.8.8.8:4096"))
        assertFalse(HttpGuard.isSafe("http://172.32.0.5:4096")) // fora de 172.16/12
        assertFalse(HttpGuard.isSafe("http://100.128.0.5:4096")) // fora de 100.64/10
        assertFalse(HttpGuard.isSafe("http://192.169.0.5:4096"))
        assertFalse(HttpGuard.isSafe("ftp://192.168.0.5"))
        assertFalse(HttpGuard.isSafe(""))
    }

    @Test fun localHttpAllowed() {
        assertTrue(HttpGuard.isSafe("http://127.0.0.1:4096"))
        assertTrue(HttpGuard.isSafe("http://localhost:4096"))
        assertTrue(HttpGuard.isSafe("http://192.168.0.5:4096"))
        assertTrue(HttpGuard.isSafe("http://10.0.0.5:11434/v1"))
        assertTrue(HttpGuard.isSafe("http://172.16.0.5:4096"))
        assertTrue(HttpGuard.isSafe("http://172.31.255.5:4096"))
        assertTrue(HttpGuard.isSafe("http://169.254.1.5:4096"))
        assertTrue(HttpGuard.isSafe("http://100.64.0.5:4096")) // Tailscale
        assertTrue(HttpGuard.isSafe("http://100.127.255.5:4096"))
        assertTrue(HttpGuard.isSafe("http://laptop.local:4096"))
        assertTrue(HttpGuard.isSafe("http://laptop:4096"))
        assertTrue(HttpGuard.isSafe("192.168.1.20:11434")) // sem esquema, como digitado
    }

    @Test fun ipv6LocalAllowedPublicBlocked() {
        assertTrue(HttpGuard.isSafe("http://[::1]:4096"))
        assertTrue(HttpGuard.isSafe("http://[fe80::1]:4096"))
        assertTrue(HttpGuard.isSafe("http://[fd00::5]:4096"))
        assertTrue(HttpGuard.isSafe("http://[::ffff:192.168.0.5]:4096"))
        assertFalse(HttpGuard.isSafe("http://[2606:4700:4700::1111]:4096"))
        assertFalse(HttpGuard.isSafe("http://[::ffff:8.8.8.8]:4096"))
    }
}
