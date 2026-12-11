package app.glacier.root

import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Runs shell commands through `su`. Every call starts a short-lived su process that exits
 * when the commands finish, so nothing stays resident between operations.
 */
object RootShell {

    data class Result(val exitCode: Int, val stdout: String, val stderr: String) {
        val isSuccess: Boolean get() = exitCode == 0
    }

    /** Must be called off the main thread. */
    fun run(vararg commands: String, timeoutSeconds: Long = 60): Result = run(commands.toList(), timeoutSeconds)

    fun run(commands: List<String>, timeoutSeconds: Long = 60): Result = exec("su", commands, timeoutSeconds)

    /** Runs commands in a normal (non-root) shell. Must be called off the main thread. */
    fun runUnprivileged(commands: List<String>, timeoutSeconds: Long = 60): Result =
        exec("sh", commands, timeoutSeconds)

    private fun exec(shell: String, commands: List<String>, timeoutSeconds: Long): Result {
        val process = try {
            ProcessBuilder(shell).start()
        } catch (e: Exception) {
            return Result(-1, "", e.message ?: "su not found")
        }
        val out = StringBuilder()
        val err = StringBuilder()
        val outReader = thread(name = "su-out") {
            runCatching { process.inputStream.bufferedReader().forEachLine { out.appendLine(it) } }
        }
        val errReader = thread(name = "su-err") {
            runCatching { process.errorStream.bufferedReader().forEachLine { err.appendLine(it) } }
        }
        return try {
            process.outputStream.bufferedWriter().use { w ->
                for (c in commands) {
                    w.write(c)
                    w.newLine()
                }
                w.write("exit")
                w.newLine()
            }
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroy()
                return Result(-1, out.toString(), "timeout")
            }
            outReader.join(1000)
            errReader.join(1000)
            Result(process.exitValue(), out.toString(), err.toString())
        } catch (e: Exception) {
            process.destroy()
            Result(-1, out.toString(), e.message ?: "error")
        }
    }

    fun isRootAvailable(): Boolean {
        val r = run("id", timeoutSeconds = 15)
        return r.isSuccess && r.stdout.contains("uid=0")
    }

    /** Escapes a value for safe use as a single shell argument. */
    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
