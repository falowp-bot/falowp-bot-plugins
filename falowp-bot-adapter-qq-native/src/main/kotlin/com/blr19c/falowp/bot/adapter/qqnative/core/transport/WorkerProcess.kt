package com.blr19c.falowp.bot.adapter.qqnative.core.transport

import com.blr19c.falowp.bot.adapter.qqnative.core.QQNativeAccount
import com.blr19c.falowp.bot.adapter.qqnative.core.history.HistoryStores
import com.blr19c.falowp.bot.adapter.qqnative.core.history.MessageHistory
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeMessage
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.NativeBridge
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.NativeRuntime
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.NativeSession
import com.blr19c.falowp.bot.adapter.qqnative.core.notice.QQNativeNotice
import com.blr19c.falowp.bot.adapter.qqnative.core.session.OnlinePeriod
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeSessionPhase
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import com.blr19c.falowp.bot.adapter.qqnative.core.storage.NativeStorage
import com.blr19c.falowp.bot.system.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import tools.jackson.core.exc.StreamReadException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.BufferedWriter
import java.lang.ProcessBuilder
import java.lang.Runnable
import java.lang.Runtime
import java.lang.System
import java.lang.Thread
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermissions
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

internal fun qqDataDirectory(): Path = (System.getenv("FALOWP_QQ_DATA_DIR")?.takeIf { it.isNotBlank() }?.let { Path.of(it) }
    ?: Path.of("data", "qq-native")).toAbsolutePath().normalize()

internal typealias WorkerCall = suspend (String, Map<String, Any>) -> JsonNode

/**
 * 管理Electron子进程及请求关联，处理回调、退出和重启
 */
internal class WorkerProcess(
    private val onMessage: (QQNativeMessage, QQNativeAccount) -> Unit,
    private val onNotice: (QQNativeNotice, QQNativeAccount) -> Unit,
    private val needsNoticeDetails: (String) -> Boolean = { true }
) : Log {
    private val json = JsonMapper.builder().build()
    private val terminal = setOf(QQNativeSessionPhase.KICKED, QQNativeSessionPhase.ERROR)

    @Volatile
    var status = QQNativeStatus(QQNativeSessionPhase.PREPARING, "正在准备 Linux NTQQ")
        private set

    @Volatile
    private var account: String? = null
    private var input: BufferedWriter? = null

    @Volatile
    private var runtime: NativeRuntime? = null

    @Volatile
    private var session: NativeSession? = null
    private var revision = ""

    @Volatile
    private var restarting = false

    @Volatile
    private var shuttingDown = false

    private var stopWorker: (() -> Unit)? = null
    private var lastKick: TimeSource.Monotonic.ValueTimeMark? = null
    private val storage by lazy { NativeStorage.current }
    private val scanRequired by lazy { storage.record("require-scan") }

    @Volatile
    private var forceScan = false

    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonNode>>()
    private lateinit var period: OnlinePeriod
    private lateinit var history: MessageHistory

    private var onReady: () -> Unit = {}

    fun start(onReady: () -> Unit = {}) {
        this.onReady = onReady
        thread(isDaemon = true, name = "qq-native") {
            runCatching { supervise() }.onFailure {
                status = QQNativeStatus(QQNativeSessionPhase.ERROR, "启动失败：${it.message}")
                log().error("QQNative 启动失败", it)
            }
        }
    }

    private fun supervise() {
        check(System.getProperty("os.name") == "Linux") { "需要 Linux NTQQ 运行环境" }
        val root = storage.root
        Files.createDirectories(
            root,
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
        )
        FileChannel.open(root.resolve("runtime.lock"), CREATE, WRITE).use { channel ->
            checkNotNull(channel.tryLock()) { "此目录已被另一个 QQNative 实例使用" }.use {
                period = OnlinePeriod(storage.record("online-since"))
                history = runBlocking(Dispatchers.IO) { HistoryStores.open(storage) }
                val scripts = Files.createTempDirectory(root, ".scripts.")
                try {
                    for (name in listOf(
                        "install-linux.sh",
                        "start-linux.sh",
                        "worker.cjs",
                        "native-rpc.cjs",
                        "packet-bridge.cjs",
                        "native/packet-linux-arm64.node",
                        "native/packet-linux-x64.node",
                        "media-tools.sh"
                    )) {
                        checkNotNull(javaClass.getResourceAsStream("/qq-native/core/$name")).use { stream ->
                            Files.createDirectories(scripts.resolve(name).parent)
                            Files.copy(stream, scripts.resolve(name))
                        }
                    }
                    while (!shuttingDown) {
                        runCatching { runWorker(root, scripts) }.onFailure { log().warn("QQNative 子进程退出", it) }
                        if (shuttingDown) break
                        if (restarting) {
                            restarting = false
                            continue
                        }
                        if (status.phase == QQNativeSessionPhase.KICKED) {
                            val requireScan = forceScan
                            val message = if (requireScan) "短时间内多次被强制下线，已暂停自动登录，正在准备二维码"
                            else "QQ 账号已被强制下线，10 秒后尝试重新登录"
                            status = QQNativeStatus(QQNativeSessionPhase.KICKED, message)
                            Thread.sleep(if (requireScan) 2000 else 10_000)
                        } else {
                            status = QQNativeStatus(QQNativeSessionPhase.RETRYING, "QQ 连接已断开，30 秒后自动重试")
                            Thread.sleep(30_000)
                        }
                    }
                } finally {
                    scripts.toFile().deleteRecursively()
                }
            }
        }
    }

    private fun runWorker(root: Path, scripts: Path) {
        WorkerEvents().use { events -> runWorker(root, scripts, events) }
    }

    private fun runWorker(root: Path, scripts: Path, events: WorkerEvents) {
        status = QQNativeStatus(QQNativeSessionPhase.PREPARING, "正在准备 NTQQ 并连接登录服务")
        val process =
            ProcessBuilder("sh", scripts.resolve("start-linux.sh").toString(), root.toString(), scripts.toString())
                .apply { environment()["FALOWP_QQ_EVENTS"] = events.path.toString() }
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val stopProcess = Runnable {
            process.descendants().toList().asReversed().forEach { it.destroy() }
            process.destroy()
        }
        val shutdown = Thread {
            shuttingDown = true
            stopProcess.run()
            runtime?.close()
        }
        Runtime.getRuntime().addShutdownHook(shutdown)
        try {
            synchronized(this) {
                revision = UUID.randomUUID().toString()
                input = process.outputWriter()
                //启动脚本之下还有xvfb-run和Electron。仅停止脚本不会关闭事件连接
                stopWorker = {
                    val handles = process.descendants().toList().asReversed() + process.toHandle()
                    thread(isDaemon = true, name = "qq-native-stop") {
                        //关闭输入后Electron主动退出，让外层脚本回收子进程并清理临时目录
                        runCatching { process.outputStream.close() }.onFailure { log().debug("QQNative 输入已关闭", it) }
                        Thread.sleep(3000)
                        handles.filter { it.isAlive }.forEach { it.destroyForcibly() }
                    }
                }
            }
            events.read(process) { line ->
                readEvent(line)?.let(::dispatchSafely)
            }
            if (process.isAlive && status.phase !in terminal) stopProcess.run()
            val exit = process.waitFor()
            check(exit == 0 || status.phase in terminal) { "退出码 $exit" }
        } finally {
            stopProcess.run()
            //JVM退出期间不能移除关闭钩子。此时子进程随宿主停止，保留在线起点
            val workerExited = try {
                Runtime.getRuntime().removeShutdownHook(shutdown)
            } catch (_: IllegalStateException) {
                false
            }
            synchronized(this) {
                if (workerExited) interruptOnline()
                session?.close()
                session = null
                runtime?.close()
                runtime = null
                stopWorker = null
                account = null
                input = null
                pending.values.forEach { it.completeExceptionally(IllegalStateException("NTQQ 会话已关闭")) }
                pending.clear()
            }
        }
    }

    /**
     * 跳过损坏的事件数据，避免中断会话
     */
    private fun readEvent(line: String): JsonNode? {
        if (!line.startsWith("@falowp ")) return null
        val event = try {
            json.readTree(line.substring(8))
        } catch (_: StreamReadException) {
            log().warn("QQNative 收到无法解析的子进程数据，已跳过（长度 {}）", line.length)
            return null
        }
        if (event == null || !event.isObject || !event.path("type").isString) {
            log().warn("QQNative 收到无效的子进程事件，已跳过")
            return null
        }
        return event
    }

    /**
     * 单条业务事件失败不影响后续回调和请求回执
     */
    private fun dispatchSafely(event: JsonNode) {
        try {
            dispatch(event)
        } catch (error: Exception) {
            if (event.path("type").asString("") == "hostReady") throw error
            pending.remove(event.path("request").asString(""))?.completeExceptionally(error)
            log().warn("QQNative 事件处理失败：type={}，name={}",
                event.path("type").asString(""), event.path("name").asString(""), error)
        }
    }

    private fun dispatch(event: JsonNode) {
        fun field(key: String) = event.path(key).asString("")
        when (field("type")) {
            "hostReady" -> {
                lateinit var active: NativeSession
                val raw: WorkerCall = { op, args ->
                    check(session === active && !restarting && status.phase !in terminal) { "QQ 会话已结束" }
                    request(op, null, args)
                }
                active = NativeSession(NativeBridge(raw), event, { updated ->
                    updateStatus(active, updated)
                }, { account -> openAccount(active, account) }, beforeOnline = {
                    checkNotNull(runtime).prepare()
                }, requireScan = forceScan || scanRequired.read() != null)
                session = active
                active.start()
            }

            "nativeEvent" -> {
                session?.event(event)
                runtime?.event(event)
            }

            "failed" -> synchronized(this) {
                interruptOnline()
                status = QQNativeStatus(QQNativeSessionPhase.ERROR, "NTQQ 初始化失败")
            }
            "result" -> pending.remove(field("request"))?.let { reply ->
                if (event.path("ok").asBoolean(false)) reply.complete(event.path("data"))
                else reply.completeExceptionally(IllegalStateException(field("error")))
            }

        }
    }

    /**
     * 强制下线是明确的中断信号。其他错误仅在消息连接已经建立后才中断计时
     */
    private fun interruptOnline(kicked: Boolean = false) {
        if (shuttingDown || restarting) return
        if (kicked || status.phase == QQNativeSessionPhase.ONLINE) period.disconnected()
    }

    /**
     * 旧会话的异步回调不能覆盖新会话，补全昵称也不重复触发上线流程
     */
    private fun updateStatus(active: NativeSession, updated: QQNativeStatus) {
        synchronized(this) {
            if (session !== active || shuttingDown || restarting || status.phase in terminal) return
            if (updated.phase in terminal) {
                interruptOnline(kicked = updated.phase == QQNativeSessionPhase.KICKED)
                status = updated
                account = null
                log().warn("QQNative 会话已中断，阶段={}", updated.phase)
                stopWorker?.invoke()
                if (updated.phase == QQNativeSessionPhase.KICKED) {
                    if (lastKick?.let { it.elapsedNow() < 5.minutes } == true) {
                        forceScan = true
                        scanRequired.write(byteArrayOf(1))
                    }
                    lastKick = TimeSource.Monotonic.markNow()
                }
                return
            }
            if (updated.phase != QQNativeSessionPhase.ONLINE) {
                if (updated.phase == QQNativeSessionPhase.RECONNECTING) interruptOnline()
                status = updated
                return
            }
            val id = checkNotNull(updated.accountId)
            val alreadyOnline = status.phase == QQNativeSessionPhase.ONLINE && status.accountId == id
            if (alreadyOnline && status.nickname == updated.nickname && !period.retryDue) return
            val recovered = status.phase == QQNativeSessionPhase.RECONNECTING
            if (!alreadyOnline && !recovered) {
                scanRequired.delete()
                forceScan = false
            }
            status = updated.copy(onlineSince = period.online(id))
            if (alreadyOnline || recovered) return
            runtime?.start()
        }
        onReady()
    }

    @Synchronized
    private fun openAccount(owner: NativeSession, event: JsonNode) {
        check(session === owner && !restarting && status.phase !in terminal) { "QQ 会话已结束" }
        val id = event.path("id").asString()
        lateinit var active: NativeRuntime
        val raw: WorkerCall = { op, args ->
            check(runtime === active && account == id) { "QQ 会话已离线或账号已变更" }
            request(op, id, args)
        }
        account = id
        val inbox = HistoryStores.inbox(storage, id)
        active = NativeRuntime(
            raw, event,
            { message -> onMessage(message, boundAccount(id, active)) },
            { notice -> onNotice(notice, boundAccount(id, active)) },
            history, inbox, startImmediately = false, needsNoticeDetails = needsNoticeDetails
        )
        runtime?.close()
        runtime = active
    }

    private fun boundAccount(id: String, active: NativeRuntime): QQNativeAccount {
        check(account == id && runtime === active) { "QQ 会话已离线或账号已变更" }
        val nickname = status.takeIf { it.accountId == id }?.nickname.orEmpty().ifBlank { id }
        return active.account(nickname) {
            check(account == id && runtime === active) { "QQ 会话已离线或账号已变更" }
        }
    }

    @Synchronized
    fun restartRevision(id: String): String? {
        val current = runtime ?: return null
        if (status.phase != QQNativeSessionPhase.ONLINE || account != id || restarting || stopWorker == null) return null
        return revision.takeIf { current.diagnostics.restriction == null }
    }

    /**
     * 仅重启确认时的工作进程，由监护线程在原进程退出后接管，不清除设备或登录记录
     */
    @Synchronized
    fun restart(id: String, expected: String): Boolean {
        if (restartRevision(id) != expected) return false
        val stop = stopWorker ?: return false
        restarting = true
        account = null
        status = QQNativeStatus(QQNativeSessionPhase.RETRYING, "正在重启 NTQQ")
        stop()
        return true
    }

    @Synchronized
    fun snapshot(): QQNativeStatus = status.copy(restricted = runtime?.diagnostics?.restriction != null)

    fun account(id: String): QQNativeAccount = boundAccount(id, checkNotNull(runtime) { "QQ 会话尚未就绪" })

    private suspend fun request(operation: String, selfId: String?, args: Map<String, Any>): JsonNode =
        withContext(Dispatchers.IO) {
            val id = UUID.randomUUID().toString()
            val reply = CompletableDeferred<JsonNode>()
            try {
                synchronized(this) {
                    check(!restarting && (selfId == null || account == selfId)) { "QQ 会话已离线或账号已变更" }
                    val pipe = checkNotNull(input)
                    pending[id] = reply
                    val command = mapOf("type" to operation, "request" to id, "args" to args)
                    pipe.write(json.writeValueAsString(command))
                    pipe.newLine()
                    pipe.flush()
                }
                return@withContext withTimeout(120_000.milliseconds) { reply.await() }
            } finally {
                pending.remove(id)
            }
        }
}
