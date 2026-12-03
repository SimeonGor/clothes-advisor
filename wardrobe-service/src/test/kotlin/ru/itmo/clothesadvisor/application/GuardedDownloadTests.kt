package ru.itmo.clothesadvisor.application

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import ru.itmo.clothesadvisor.application.wardrobe.guardedDownload
import ru.itmo.clothesadvisor.domain.AccessDeniedException

internal class GuardedDownloadTests {
    @Test
    fun `access revoked during suspended read discards downloaded bytes`() {
        // given
        val calls = mutableListOf<String>()
        val denied = AccessDeniedException()
        var revoked = false
        var returned: ByteArray? = null

        // when / then
        assertThatThrownBy {
            runBlocking {
                returned = guardedDownload(authorize = {
                    calls += "authorize"
                    if (revoked) throw denied
                }) {
                    calls += "read"
                    yield()
                    revoked = true
                    byteArrayOf(1, 2, 3)
                }
            }
        }.isSameAs(denied)
        assertThat(returned).isNull()
        assertThat(calls).containsExactly("authorize", "read", "authorize")
    }

    @Test
    fun `initial denial prevents external read`() {
        // given
        var reads = 0

        // when / then
        assertThatThrownBy {
            runBlocking {
                guardedDownload(authorize = { throw AccessDeniedException() }) {
                    reads += 1
                    byteArrayOf(1)
                }
            }
        }.isInstanceOf(AccessDeniedException::class.java)
        assertThat(reads).isZero()
    }

    @Test
    fun `allowed read reuses bytes after exactly two access checks`() {
        // given
        val bytes = byteArrayOf(1, 2, 3)
        var checks = 0

        // when
        val returned = runBlocking {
            guardedDownload(authorize = { checks += 1 }) {
                yield()
                bytes
            }
        }

        // then
        assertThat(returned).isSameAs(bytes)
        assertThat(checks).isEqualTo(2)
    }
}
