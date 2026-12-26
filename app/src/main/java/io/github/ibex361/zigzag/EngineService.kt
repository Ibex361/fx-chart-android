package io.github.ibex361.zigzag

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Runs the chart's Node engine (broker connections, candles, alerts, storage) as a foreground service in its own
 * process (":engine"). Node can start only once per process, so stopping or restarting the engine means ending
 * that process; the page in the main process simply reconnects.
 */
class EngineService : Service() {
    private var listener: NotifyListener? = null
    private val alertIds = AtomicInteger(1000)
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val expiryCheck = object : Runnable {
        override fun run() {
            if (Trial.expired(this@EngineService)) expire() else handler.postDelayed(this, 60_000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        Notif.ensureChannels(this)
        val n = Notif.engine(this, if (Trial.isTrial) "Live prices and alerts are running (trial ends ${Trial.endsText(this)})" else "Live prices and alerts are running")
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(FG_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(FG_ID, n)
        } catch (t: Throwable) {
            // Android refused a background start (a sticky restart with the app closed): the next time the app opens it starts again.
            Log.e(TAG, "could not enter the foreground", t)
            stopSelf()
            return START_NOT_STICKY
        }
        if (Trial.expired(this)) {
            expire()
            return START_NOT_STICKY
        }
        if (Trial.isTrial) { handler.removeCallbacks(expiryCheck); handler.postDelayed(expiryCheck, 60_000) }
        if (nodeStarted.compareAndSet(false, true)) {
            if (EngineGuard.allowStart(this)) launchEngine() else giveUp()
        }
        return START_STICKY
    }

    /** The trial build has passed its date: say so once and stop for good (the app shows the same message). */
    private fun expire() {
        handler.removeCallbacks(expiryCheck)
        Notif.trialEnded(this, "This trial ended on ${Trial.endsText(this)}.")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun giveUp() {
        Log.e(TAG, "engine started too often; giving up")
        Notif.problem(this, "It stopped several times in a row. Check your settings, then open the app.")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun launchEngine() {
        val settings = SecretStore(this).load()
        val port = settings[Schema.PORT]?.toIntOrNull() ?: Schema.DEFAULT_PORT
        val token = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val l = NotifyListener(token) { title, text ->
            if (Trial.expired(this)) handler.post { expire() } else Notif.alert(this, alertIds.incrementAndGet(), title, text)
        }.also { it.start() }
        listener = l

        if (settings[Schema.WAKELOCK] != "0") {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zigzag:engine").apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        Thread(null, {
            try {
                val root = EngineFiles.install(this)
                val env = ArrayList<String>()
                settings.forEach { (k, v) -> if (k in Schema.envKeys && v.isNotBlank()) env.add("$k=${v.trim()}") }
                env += listOf(
                    "PORT=$port",
                    "DATA_DIR=${File(filesDir, "data").path}",
                    "HOME=${filesDir.path}",
                    "TMPDIR=${cacheDir.path}",
                    "NODE_COMPILE_CACHE=${File(cacheDir, "nodecc").path}",
                    "NODE_COMPILE_CACHE_PORTABLE=1",
                    "NODE_OPTIONS=--max-old-space-size-percentage=30",
                    "FX_NOTIFY_URL=http://127.0.0.1:${l.port}/notify",
                    "FX_NOTIFY_TOKEN=$token",
                )
                val code = NodeBridge().start(arrayOf("node", File(root, "main.js").path), env.toTypedArray(), root.path)
                Log.e(TAG, "node exited with code $code")
            } catch (t: Throwable) {
                Log.e(TAG, "engine failed", t)
            }
            // Node is gone and cannot be started again in this process: end it. START_STICKY brings a fresh one
            // (EngineGuard stops a loop).
            Process.killProcess(Process.myPid())
        }, "node", 4L * 1024 * 1024).start()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(expiryCheck)
        listener?.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
        if (nodeStarted.get()) {
            // Ask Node to leave cleanly (server.js flushes on SIGTERM); end the process anyway after a moment.
            Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 2500)
            try {
                Os.kill(Os.getpid(), OsConstants.SIGTERM)
            } catch (t: Throwable) {
                Process.killProcess(Process.myPid())
            }
        }
    }

    companion object {
        private const val TAG = "FxEngine"
        const val ACTION_STOP = "io.github.ibex361.zigzag.STOP"
        private const val FG_ID = 1

        /** Node can start once per process, so this belongs to the process, not to a service instance. */
        private val nodeStarted = AtomicBoolean(false)

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, EngineService::class.java))
        }

        /** Ends the engine process, waits for its port to close, then starts a new one. Call from a background thread or not: it spawns its own. */
        fun restart(ctx: Context, oldPort: Int) {
            val app = ctx.applicationContext
            thread(name = "engine-restart", isDaemon = true) {
                app.stopService(Intent(app, EngineService::class.java))
                val until = System.currentTimeMillis() + 8000
                while (System.currentTimeMillis() < until && portOpen(oldPort)) Thread.sleep(200)
                Thread.sleep(600)
                EngineGuard.reset(app)
                try {
                    start(app)
                } catch (t: Throwable) {
                    Log.e(TAG, "could not restart the engine", t)
                }
            }
        }

        fun portOpen(port: Int): Boolean = try {
            Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 300); true }
        } catch (_: Exception) {
            false
        }
    }
}
