package app.helsing85.finance.core.sftp

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.net.Socket
import java.util.concurrent.TimeUnit
import org.junit.AfterClass
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * Against a throwaway `atmoz/sftp` container on 127.0.0.1:2222, which the test starts and removes. Skipped where
 * Docker or that image is missing; pull it with `docker pull atmoz/sftp` to run these.
 */
class SftpClientTest {
    private val client = SftpClient(timeoutMillis = 10_000)
    private val password = SftpLogin.Password("secret".toCharArray())
    private fun server(folder: String = "upload") = SftpServer("127.0.0.1", PORT, "test", folder)

    private fun trusted(): ServerKey = (client.test(server(), password, null) as SftpResult.UnknownServer).key

    @Test
    fun `a new server is shown with its fingerprint, and nothing is written`() {
        val result = client.test(server("upload/never"), password, null)
        assertThat(result).isInstanceOf(SftpResult.UnknownServer::class.java)
        val key = (result as SftpResult.UnknownServer).key
        val keygen = sh("ssh-keygen -lf /etc/ssh/ssh_host_${key.type.removePrefix("ssh-").substringBefore("-sha2")}_key.pub")
        assertThat(keygen).contains(key.fingerprint)
        assertThat(sh("ls /home/test/upload")).doesNotContain("never")
    }

    @Test
    fun `a trusted server takes the test file and leaves nothing behind`() {
        assertThat(client.test(server("upload/tested"), password, trusted())).isEqualTo(SftpResult.Done)
        assertThat(sh("ls -A /home/test/upload/tested")).isEmpty()
    }

    @Test
    fun `another key than the trusted one stops everything`() {
        val real = trusted()
        val other = ServerKey(real.type, SshKeys.generate("x").publicKey.split(' ')[1])
        val result = client.upload(server("upload/changed"), password, other, "a.txt") { ByteArrayInputStream(byteArrayOf(1)) }
        assertThat(result).isEqualTo(SftpResult.ChangedServer(real, other))
        assertThat(sh("ls /home/test/upload")).doesNotContain("changed")
    }

    @Test
    fun `a wrong password is a login failure`() {
        val result = client.test(server(), SftpLogin.Password("wrong".toCharArray()), trusted())
        assertThat((result as SftpResult.Failed).reason).isEqualTo(SftpFailure.LOGIN)
    }

    @Test
    fun `no server is a connection failure`() {
        val result = SftpClient(timeoutMillis = 3_000).test(SftpServer("127.0.0.1", 2299, "test"), password, null)
        assertThat((result as SftpResult.Failed).reason).isEqualTo(SftpFailure.CONNECT)
    }

    @Test
    fun `an upload creates the folders, replaces a file of the same name and leaves no part file`() {
        val key = trusted()
        val folder = server("upload/a/b")
        assertThat(client.upload(folder, password, key, "backup.zip") { ByteArrayInputStream("first".toByteArray()) }).isEqualTo(SftpResult.Done)
        assertThat(client.upload(folder, password, key, "backup.zip") { ByteArrayInputStream("second".toByteArray()) }).isEqualTo(SftpResult.Done)
        assertThat(sh("cat /home/test/upload/a/b/backup.zip")).isEqualTo("second")
        assertThat(sh("ls -A /home/test/upload/a/b")).isEqualTo("backup.zip")
    }

    @Test
    fun `an absolute folder works`() {
        val result = client.upload(server("/upload/abs"), password, trusted(), "x.csv") { ByteArrayInputStream("1;2".toByteArray()) }
        assertThat(result).isEqualTo(SftpResult.Done)
        assertThat(sh("cat /home/test/upload/abs/x.csv")).isEqualTo("1;2")
    }

    @Test
    fun `a folder the user may not write is a folder failure`() {
        val result = client.test(server("/forbidden"), password, trusted())
        assertThat((result as SftpResult.Failed).reason).isEqualTo(SftpFailure.FOLDER)
    }

    @Test
    fun `a generated key logs in once the server lists it`() {
        val key = SshKeys.generate("talarek@test")
        assertThat(key.publicKey).startsWith("ecdsa-sha2-nistp256 ")
        assertThat(key.publicKey).endsWith(" talarek@test")
        val login = SftpLogin.Key(key.privateKey)
        val serverKey = trusted()
        assertThat((client.test(server(), login, serverKey) as SftpResult.Failed).reason).isEqualTo(SftpFailure.LOGIN)
        authorize(key.publicKey)
        assertThat(client.upload(server("upload/keyed"), login, serverKey, "k.txt") { ByteArrayInputStream("k".toByteArray()) }).isEqualTo(SftpResult.Done)
    }

    companion object {
        private const val PORT = 2222
        private const val NAME = "talarek-sftp-test"
        private var started = false

        private fun run(vararg command: String, input: String? = null): Pair<Int, String> = try {
            val process = ProcessBuilder(*command).redirectErrorStream(true).start()
            process.outputStream.use { out -> input?.let { out.write(it.toByteArray()) } }
            val output = process.inputStream.bufferedReader().readText()
            if (!process.waitFor(120, TimeUnit.SECONDS)) process.destroyForcibly()
            process.exitValue() to output.trim()
        } catch (_: java.io.IOException) {
            -1 to ""
        }

        private fun sh(script: String): String = run("docker", "exec", NAME, "sh", "-c", script).second

        private fun authorize(publicKey: String) {
            run(
                "docker", "exec", "-i", NAME, "sh", "-c",
                "mkdir -p /home/test/.ssh && cat >> /home/test/.ssh/authorized_keys && chown -R test /home/test/.ssh " +
                    "&& chmod 700 /home/test/.ssh && chmod 600 /home/test/.ssh/authorized_keys",
                input = publicKey + "\n",
            )
        }

        @BeforeClass
        @JvmStatic
        fun startServer() {
            assumeTrue("Docker with the atmoz/sftp image", run("docker", "image", "inspect", "atmoz/sftp").first == 0)
            run("docker", "rm", "-f", NAME)
            val (code, _) = run("docker", "run", "-d", "--rm", "--name", NAME, "-p", "127.0.0.1:$PORT:22", "atmoz/sftp", "test:secret:::upload")
            assumeTrue("the test server starts", code == 0)
            started = true
            val end = System.currentTimeMillis() + 30_000
            while (System.currentTimeMillis() < end) {
                val banner = runCatching { Socket("127.0.0.1", PORT).use { it.soTimeout = 2_000; it.getInputStream().read() } }.getOrNull()
                if (banner != null && banner > 0) return
                Thread.sleep(300)
            }
            error("the test server did not answer")
        }

        @AfterClass
        @JvmStatic
        fun stopServer() {
            if (started) run("docker", "rm", "-f", NAME)
        }
    }
}
