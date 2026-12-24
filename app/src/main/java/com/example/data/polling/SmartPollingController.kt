package com.example.data.polling

import com.example.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Computes smart polling decisions purely so every rule is 100% deterministic & unit-testable.
 */
object SmartPollingPolicy {
    const val DEFAULT_POLL_INTERVAL_SEC = 5
    const val LOW_RATE_LIMIT_THRESHOLD = 100
    const val CRITICAL_RATE_LIMIT_THRESHOLD = 20

    data class Inputs(
        val isScreenActive: Boolean,
        val isAppForeground: Boolean,
        val isAutoRefreshEnabled: Boolean,
        val hasCompletedInitialFetch: Boolean,
        val hasActiveItems: Boolean,
        val baseIntervalSeconds: Int,
        val rateLimitRemaining: Int,
        val rateLimitResetEpochSec: Long,
        val nowEpochSec: Long = System.currentTimeMillis() / 1000L
    )

    sealed class Decision {
        data object Stop : Decision()
        data class PollAfterMillis(val delayMillis: Long, val reason: String) : Decision()
    }

    fun evaluate(input: Inputs): Decision {
        if (!input.isScreenActive) return Decision.Stop
        if (!input.isAppForeground) return Decision.Stop
        if (!input.isAutoRefreshEnabled) return Decision.Stop
        if (!input.hasCompletedInitialFetch) return Decision.Stop
        if (!input.hasActiveItems) return Decision.Stop

        val baseSec = input.baseIntervalSeconds.coerceIn(5, 120)
        return when {
            input.rateLimitRemaining <= 0 && input.rateLimitResetEpochSec > input.nowEpochSec -> {
                val waitSec = (input.rateLimitResetEpochSec - input.nowEpochSec).coerceAtLeast(15L)
                Decision.PollAfterMillis(waitSec * 1000L, "rate_limit_exhausted")
            }
            input.rateLimitRemaining in 1..CRITICAL_RATE_LIMIT_THRESHOLD -> {
                val backedOff = (baseSec * 6L).coerceAtLeast(30L)
                Decision.PollAfterMillis(backedOff * 1000L, "rate_limit_critical_backoff")
            }
            input.rateLimitRemaining in (CRITICAL_RATE_LIMIT_THRESHOLD + 1)..LOW_RATE_LIMIT_THRESHOLD -> {
                val backedOff = (baseSec * 3L).coerceAtLeast(15L)
                Decision.PollAfterMillis(backedOff * 1000L, "rate_limit_low_backoff")
            }
            else -> {
                Decision.PollAfterMillis(baseSec * 1000L, "active_runs_normal")
            }
        }
    }
}

/**
 * Guarantees at most ONE active polling coroutine per screen.
 * Immediately cancels on stop/background/dispose/completion/timer-reset.
 */
class SmartPollingController(
    private val tag: String,
    private val scope: CoroutineScope,
    private val onLog: (String) -> Unit = { msg ->
        if (BuildConfig.DEBUG) {
            runCatching { android.util.Log.d("GitDeckPolling", "[$tag] $msg") }
        }
    }
) {
    private var pollingJob: Job? = null
    private var currentKey: String? = null

    val isRunning: Boolean
        get() = pollingJob?.isActive == true

    /**
     * Re-evaluates polling policy and starts/restarts or stops the single polling job.
     * Passing [forceResetTimer] = true restarts the delay timer cleanly after a manual refresh.
     */
    fun update(
        key: String,
        policyInputs: () -> SmartPollingPolicy.Inputs,
        forceResetTimer: Boolean = false,
        pollAction: suspend () -> Unit
    ) {
        val decision = SmartPollingPolicy.evaluate(policyInputs())
        if (decision is SmartPollingPolicy.Decision.Stop) {
            stop("policy_stop")
            return
        }

        // Prevent duplicate timers on recomposition when already running for same key
        if (!forceResetTimer && pollingJob?.isActive == true && currentKey == key) {
            return
        }

        stop(if (forceResetTimer) "timer_reset" else "restart_for_$key")
        currentKey = key
        onLog("START key=$key initial=${(decision as SmartPollingPolicy.Decision.PollAfterMillis).delayMillis}ms reason=${decision.reason}")

        pollingJob = scope.launch {
            try {
                while (isActive) {
                    val step = SmartPollingPolicy.evaluate(policyInputs())
                    if (step !is SmartPollingPolicy.Decision.PollAfterMillis) {
                        onLog("STOP inside loop key=$key (conditions no longer met)")
                        break
                    }
                    delay(step.delayMillis)
                    if (!isActive) break
                    val recheck = SmartPollingPolicy.evaluate(policyInputs())
                    if (recheck !is SmartPollingPolicy.Decision.PollAfterMillis) {
                        onLog("STOP before fetch key=$key (conditions changed during delay)")
                        break
                    }
                    onLog("POLL key=$key reason=${recheck.reason}")
                    pollAction()
                }
            } finally {
                if (currentKey == key) {
                    currentKey = null
                }
                onLog("STOPPED key=$key")
            }
        }
    }

    fun stop(reason: String = "manual") {
        val wasActive = pollingJob?.isActive == true
        pollingJob?.cancel()
        pollingJob = null
        currentKey = null
        if (wasActive) {
            onLog("CANCEL reason=$reason")
        }
    }
}
