package ru.itmo.clothesadvisor.observability

import java.io.IOException
import java.net.ConnectException
import java.nio.file.NoSuchFileException
import java.util.concurrent.ExecutionException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class FailureDiagnosticsTests {
    @Test
    fun `wrapped IO failures retain a useful cause without messages or suppressed payloads`() {
        // given
        val secret = "Bearer secret-token https://photos/private?signature=secret data:image/jpeg;base64,private prompt"
        val cause = ConnectException(secret).apply { addSuppressed(IllegalStateException(secret)) }
        val failure = ExecutionException(secret, IOException(secret, cause))

        // when
        val diagnostic = FailureDiagnostics.describe(failure)

        // then
        assertThat(diagnostic).contains("ExecutionException -> IOException -> ConnectException", "connection failed", "FailureDiagnosticsTests")
        assertThat(diagnostic).doesNotContain(secret, "Bearer", "https://", "base64", "prompt")
        assertThat(FailureDiagnostics.describe(NoSuchFileException(secret))).contains("file or directory missing").doesNotContain(secret)
    }

    @Test
    fun `unknown failure details stay private and cyclic causes terminate`() {
        // given
        val first = IllegalStateException("token=private")
        val second = IllegalArgumentException("photo=private", first)
        first.initCause(second)

        // when
        val diagnostic = FailureDiagnostics.describe(first)

        // then
        assertThat(diagnostic).contains("IllegalStateException -> IllegalArgumentException", "exception message withheld")
        assertThat(diagnostic).doesNotContain("private", "token=", "photo=")
    }

    @Test
    fun `location never prints arbitrary method file or URL text`() {
        // given
        val secret = "https://photos/private?token=secret"
        val failure = IllegalStateException(secret).apply {
            stackTrace = arrayOf(StackTraceElement(secret, secret, secret, 42))
        }

        // when
        val diagnostic = FailureDiagnostics.describe(failure)

        // then
        assertThat(diagnostic).isEqualTo("IllegalStateException: exception message withheld")
        failure.stackTrace = arrayOf(StackTraceElement(javaClass.name, secret, secret, 42))
        assertThat(FailureDiagnostics.describe(failure)).contains(":42").doesNotContain(secret)
    }
}
