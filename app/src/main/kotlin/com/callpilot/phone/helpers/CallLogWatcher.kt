package com.callpilot.phone.helpers

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.helpers.PERMISSION_READ_CALL_LOG
import org.fossify.commons.helpers.ensureBackgroundThread
import com.callpilot.phone.extensions.config
import com.callpilot.phone.models.Events
import com.callpilot.phone.models.RecentCall
import org.greenrobot.eventbus.EventBus
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

object CallLogWatcher {
    private val observerRegistered = AtomicBoolean(false)
    private const val TAG = "CallLogWatcher"
    private val lastCallLogId = AtomicInteger(-1)

    private val handler = Handler(Looper.getMainLooper())
    private var checkRunnable: Runnable? = null

    fun ensureRegistered(context: Context) {
        if (!observerRegistered.compareAndSet(false, true)) return
        if (!context.hasPermission(PERMISSION_READ_CALL_LOG)) {
            observerRegistered.set(false)
            return
        }
        try {
            val appContext = context.applicationContext
            val resolver = appContext.contentResolver

            // Initialize lastCallLogId in the background
            ensureBackgroundThread {
                val recentsHelper = RecentsHelper(appContext)
                ContactsCache.getContacts(appContext) { contacts ->
                    val latest = recentsHelper.getLatestCallLogEntry(contacts)
                    if (latest != null) {
                        lastCallLogId.set(latest.id)
                        Log.d(TAG, "Initialized lastCallLogId to ${latest.id}")
                    }
                }
            }

            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
                    checkRunnable?.let { handler.removeCallbacks(it) }
                    val r = Runnable {
                        checkForUpdates(appContext)
                    }
                    checkRunnable = r
                    handler.postDelayed(r, 200L)
                }
            }
            resolver.registerContentObserver(
                android.provider.CallLog.Calls.CONTENT_URI,
                true,
                observer
            )
            Log.d(TAG, "Global CallLog observer registered successfully")
        } catch (e: Exception) {
            observerRegistered.set(false)
            Log.e(TAG, "Failed to register global CallLog observer", e)
        }
    }

    private fun checkForUpdates(context: Context) {
        ensureBackgroundThread {
            val recentsHelper = RecentsHelper(context)
            ContactsCache.getContacts(context) { contacts ->
                val prevId = lastCallLogId.get()
                if (prevId != -1) {
                    val newEntries = recentsHelper.getNewCallLogEntriesSince(prevId, contacts)
                    if (newEntries.isNotEmpty()) {
                        lastCallLogId.set(newEntries.last().id)
                        Log.d(TAG, "Detected ${newEntries.size} new call log entries")
                        newEntries.forEach { entry ->
                            EventBus.getDefault().post(Events.NewCallLogAdded(entry))
                            updateCacheWithNewCall(context, entry)
                        }
                        FrequentContactsShortcutHelper.refresh(context)
                        return@getContacts
                    }
                }
                val latest = recentsHelper.getLatestCallLogEntry(contacts)
                if (latest != null) {
                    lastCallLogId.set(latest.id)
                    if (prevId != -1) {
                        Log.d(TAG, "Call log changed (id=${latest.id}, prev=$prevId), posting RefreshCallLog")
                        EventBus.getDefault().post(Events.RefreshCallLog)
                    }
                } else {
                    lastCallLogId.set(-1)
                    Log.d(TAG, "Call log is empty, posting RefreshCallLog")
                    EventBus.getDefault().post(Events.RefreshCallLog)
                }
            }
        }
    }

    private fun updateCacheWithNewCall(context: Context, newCall: RecentCall) {
        val recentsHelper = RecentsHelper(context)
        val cached = recentsHelper.getCachedRecentCalls().toMutableList()
        if (cached.any { it.id == newCall.id || it.groupedCalls?.any { g -> g.id == newCall.id } == true }) {
            return
        }
        val top = cached.firstOrNull()
        if (context.config.groupSubsequentCalls && top != null && RecentsHelper.canGroupConsecutively(top, newCall)) {
            val merged = ArrayList<RecentCall>(1 + (top.groupedCalls?.size ?: 1)).apply {
                add(newCall.copy(groupedCalls = null))
                if (top.groupedCalls != null) {
                    addAll(top.groupedCalls.map { it.copy(groupedCalls = null) })
                } else {
                    add(top.copy(groupedCalls = null))
                }
            }
            cached[0] = newCall.copy(groupedCalls = merged)
        } else {
            cached.add(0, newCall.copy(groupedCalls = null))
        }
        recentsHelper.cacheRecentCalls(cached)
    }
}
