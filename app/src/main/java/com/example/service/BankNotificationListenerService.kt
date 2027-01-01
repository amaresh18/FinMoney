package com.example.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.data.bank.BankTransactionParser

class BankNotificationListenerService : NotificationListenerService() {

    companion object {
        private const val TAG = "BankNotifListener"

        private var instance: BankNotificationListenerService? = null

        fun getInstance(): BankNotificationListenerService? = instance

        /**
         * Rebinds service or triggers active notifications scan with self-healing capability.
         */
        fun requestRebindService(context: Context) {
            try {
                if (instance != null) {
                    instance?.scanActiveNotifications(context)
                } else {
                    val cn = ComponentName(context, BankNotificationListenerService::class.java)
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                        requestRebind(cn)
                    }
                    // Self-healing fallback for OEM task killers (MIUI, ColorOS, Samsung, etc.):
                    // Toggling component state re-triggers Android NotificationManagerService's internal registerListener
                    val pm = context.packageManager
                    pm.setComponentEnabledSetting(
                        cn,
                        android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        android.content.pm.PackageManager.DONT_KILL_APP
                    )
                    pm.setComponentEnabledSetting(
                        cn,
                        android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        android.content.pm.PackageManager.DONT_KILL_APP
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Request rebind failed: ${e.message}")
            }
        }

        /**
         * Cancels original status bar notification when approved or rejected by user.
         */
        fun cancelOriginalNotification(sbnKey: String) {
            if (sbnKey.isBlank()) return
            try {
                instance?.cancelNotification(sbnKey)
                Log.d(TAG, "Cancelled notification with key: $sbnKey")
            } catch (e: Exception) {
                Log.w(TAG, "Could not cancel notification $sbnKey: ${e.message}")
            }
        }

        // Packages to monitor for financial transactions & RCS/WhatsApp Banking
        private val MONITORED_PACKAGES = setOf(
            // SMS & RCS Apps
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms",
            "com.oneplus.mms",
            "com.miui.smsextra",
            "com.coloros.mms",
            "com.vivo.mms",
            "com.transsion.message",
            "com.whatsapp",
            "com.whatsapp.w4b",
            "com.airtel.myairtel",
            "com.google.android.talk",
            "com.truecaller",

            // UPI, Fintech & Wallet Apps
            "com.google.android.apps.nbu.paisa.user", // Google Pay
            "com.phonepe.app",                       // PhonePe
            "net.one97.paytm",                       // Paytm
            "com.dreamplug.androidapp",              // CRED
            "in.org.npci.upiapp",                    // BHIM UPI
            "in.amazon.mShop.android.shopping",      // Amazon Pay
            "money.jupiter",                         // Jupiter
            "co.fi.money",                           // Fi Money
            "com.sodexo.pass.india",                 // Pluxee (Sodexo)
            "com.freecharge.android",                // Freecharge
            "com.mobikwik_new",                      // MobiKwik
            "com.navi.app",                          // Navi
            "com.groww.app",                         // Groww
            "com.slice.app",                         // Slice
            "com.supermoney.app",                    // Super.money
            "com.tata.neu",                          // Tata Neu
            "in.fampay",                             // FamPay
            "com.niyo.bank",                         // Niyo
            "com.postpe.app",                        // PostPe
            "com.onecard.app",                       // OneCard
            "com.pop.club",                          // Pop
            "com.shriram.app",                       // Shriram
            "com.jio.myjio",                          // JioFinance

            // Major Indian Bank Apps (Push alert notifications)
            "com.snapwork.hdfc",                     // HDFC Bank
            "com.sbi.lotusintouch",                  // SBI YONO
            "com.csam.icici.bank.imobile",           // ICICI iMobile
            "com.axis.mobile",                       // Axis Mobile
            "com.msf.kbank.mobile",                  // Kotak 811
            "com.pnb.pnbone",                        // PNB ONE
            "com.bankofbaroda.mconnect",             // bob World
            "com.canarabank.mobility",               // Canara ai1
            "com.idfcfirstbank.optimus",             // IDFC FIRST Bank
            "com.indusind.indusmobile",              // IndusInd
            "com.federalbank.fedmobile",             // FedMobile
            "com.rblbank.mobank",                    // RBL
            "com.aubank.mobilebanking",              // AU 0101
            "com.equitasbank.mobile",                // Equitas
            "com.ujjivan.mobile",                    // Ujjivan
            "com.bandhanbank.mobile",                // Bandhan
            "com.boi.mobile",                        // BOI
            "com.centralbank.mobile",                // Central Bank
            "com.iob.mobile",                        // IOB
            "com.kvb.mobile",                        // KVB
            "com.sib.mobile",                        // South Indian Bank
            "com.karnatakabank.mobile",              // Karnataka Bank
            "com.cub.mobile",                        // City Union
            "com.dhanlaxmi.mobile",                  // Dhanlaxmi
            "com.jkbank.mobile",                     // J&K Bank
            "com.bajaj.finserv",                     // Bajaj Finserv

            // Email Apps (instant bank/card transaction alert emails)
            "com.google.android.gm",                 // Gmail
            "com.microsoft.office.outlook",          // Microsoft Outlook
            "com.yahoo.mobile.client.android.mail",  // Yahoo Mail
            "com.samsung.android.email.provider",    // Samsung Email
            "ch.protonmail.android",                 // Proton Mail
            "com.readdle.spark",                     // Spark Mail
            "com.google.android.apps.inbox",         // Inbox fallback
            "com.fsck.k9",                           // K-9 Mail
            "net.thunderbird.android"                // Thunderbird
        )

        private const val EVENT_TIME_BUCKET_MS = 15_000L

        internal fun isEmailPackage(packageName: String): Boolean {
            val lower = packageName.lowercase()
            return lower == "com.google.android.gm" ||
                lower == "com.microsoft.office.outlook" ||
                lower.contains("mail") ||
                lower.contains("outlook") ||
                lower.contains("thunderbird")
        }

        internal fun isMonitoredFinancialPackage(packageName: String): Boolean {
            return MONITORED_PACKAGES.contains(packageName) ||
                packageName.contains("messaging", ignoreCase = true) ||
                packageName.contains("message", ignoreCase = true) ||
                packageName.contains("sms", ignoreCase = true) ||
                packageName.contains("mms", ignoreCase = true) ||
                packageName.contains("bank", ignoreCase = true) ||
                packageName.contains("whatsapp", ignoreCase = true) ||
                packageName.contains("upi", ignoreCase = true) ||
                packageName.contains("finance", ignoreCase = true) ||
                isEmailPackage(packageName)
        }

        internal fun hasStrictSettledTransactionVerb(lowerBody: String): Boolean {
            return lowerBody.contains("debited from") ||
                lowerBody.contains("debited by") ||
                lowerBody.contains("debited for") ||
                lowerBody.contains("debited with") ||
                lowerBody.contains("credited to your") ||
                lowerBody.contains("credited to a/c") ||
                lowerBody.contains("credited to account") ||
                lowerBody.contains("credited with") ||
                lowerBody.contains("credited by") ||
                lowerBody.contains("is debited") ||
                lowerBody.contains("has been debited") ||
                lowerBody.contains("was debited") ||
                lowerBody.contains("auto-debited") ||
                lowerBody.contains("auto debited") ||
                lowerBody.contains("is credited") ||
                lowerBody.contains("has been credited") ||
                lowerBody.contains("was credited") ||
                lowerBody.contains("spent on") ||
                lowerBody.contains("withdrawn from") ||
                lowerBody.contains("deducted from") ||
                lowerBody.contains("charged to") ||
                lowerBody.contains("paid to ") ||
                lowerBody.contains("paid ₹") ||
                lowerBody.contains("paid rs") ||
                lowerBody.contains("paid inr") ||
                lowerBody.contains("sent ₹") ||
                lowerBody.contains("sent rs") ||
                lowerBody.contains("sent inr") ||
                lowerBody.contains("received ₹") ||
                lowerBody.contains("received rs") ||
                lowerBody.contains("received inr") ||
                lowerBody.contains("received from") ||
                lowerBody.contains("refund credited") ||
                lowerBody.contains("cashback credited") ||
                lowerBody.contains("upi ref") ||
                lowerBody.contains("autopay")
        }

        /**
         * Builds a content- and time-bucket-aware deduplication key so that thread-reusing
         * apps (Google Messages, Samsung Messages, WhatsApp, Gmail) never silently drop
         * follow-up transaction notifications sharing the same Android sbn.key.
         */
        internal fun buildNotificationEventKey(
            sbnKey: String,
            title: String,
            body: String,
            postTimeMs: Long
        ): String {
            val normalized = "$title\n$body"
                .lowercase()
                .replace(Regex("""\s+"""), " ")
                .trim()
            val digest = try {
                java.security.MessageDigest.getInstance("SHA-256")
                    .digest(normalized.toByteArray(Charsets.UTF_8))
                    .take(8)
                    .joinToString("") { "%02x".format(it) }
            } catch (_: Exception) {
                normalized.hashCode().toString()
            }
            val bucket = (postTimeMs / EVENT_TIME_BUCKET_MS).coerceAtLeast(0L)
            return "${sbnKey.ifBlank { "no_key" }}|$bucket|$digest"
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        Log.i(TAG, "BankNotificationListenerService successfully connected to Android OS.")
        BankSyncManager.updateListenerConnectionStatus(true)
        scanActiveNotifications(applicationContext)

        // NotificationListenerService is bound and kept alive by Android OS NotificationManagerService.
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        instance = null
        Log.i(TAG, "BankNotificationListenerService disconnected. Triggering self-healing rebind...")
        BankSyncManager.updateListenerConnectionStatus(false)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            try {
                val cn = ComponentName(applicationContext, BankNotificationListenerService::class.java)
                requestRebind(cn)
            } catch (e: Exception) {
                Log.e(TAG, "Self-healing rebind failed on disconnection: ${e.message}")
            }
        }
    }

    /**
     * Scans currently visible notifications in the status bar to catch any missed bank alerts.
     */
    fun scanActiveNotifications(context: Context) {
        try {
            val activeNotifs = activeNotifications ?: return
            Log.d(TAG, "Scanning ${activeNotifs.size} active notifications in status bar drawer")
            for (sbn in activeNotifs) {
                processStatusBarNotification(sbn, context)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error scanning active notifications: ${e.message}")
        }
    }

    private val processedNotificationKeys = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        // 1. Ignore ongoing / progress notifications (e.g. background music, call in progress, downloading)
        if (sbn.isOngoing || (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) {
            Log.d(TAG, "Ignoring ongoing notification from ${sbn.packageName}")
            return
        }

        // 2. Skip group summary notifications ONLY if they carry no actionable transaction text
        val isGroupSummary = (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0

        // 3. Ignore active progress bar notifications (e.g. UPI transfer in progress before final completion)
        val extras = sbn.notification.extras
        if (extras != null && extras.containsKey(Notification.EXTRA_PROGRESS)) {
            val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
            val indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
            if (max > 0 || indeterminate) {
                Log.d(TAG, "Ignoring in-progress notification from ${sbn.packageName}")
                return
            }
        }

        // 4. Handle notifications posted while device is locked (Keyguard active)
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        val isLocked = keyguardManager?.isKeyguardLocked == true
        if (isLocked) {
            Log.d(TAG, "Device is locked (keyguard active). Capturing financial notification from ${sbn.packageName}")
        }

        processStatusBarNotification(sbn, applicationContext, isGroupSummary = isGroupSummary)
    }

    private fun processStatusBarNotification(
        sbn: StatusBarNotification,
        context: Context,
        isGroupSummary: Boolean = (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
    ) {
        val packageName = sbn.packageName ?: return

        try {
            val notification = sbn.notification ?: return
            var (title, fullBody) = extractAllNotificationText(notification)

            // If lock screen privacy masks notification text, fallback to publicVersion
            if (fullBody.isBlank() && notification.publicVersion != null) {
                val (pubTitle, pubBody) = extractAllNotificationText(notification.publicVersion)
                if (pubBody.isNotBlank()) {
                    title = pubTitle
                    fullBody = pubBody
                }
            }

            if (fullBody.isBlank()) return

            // Content- and time-bucket-aware deduplication so follow-up SMS/emails in the
            // same thread (same sbn.key) are always captured immediately.
            val eventKey = buildNotificationEventKey(sbn.key, title, fullBody, sbn.postTime)
            synchronized(processedNotificationKeys) {
                if (processedNotificationKeys.contains(eventKey)) {
                    Log.d(TAG, "Ignoring duplicate notification event: $eventKey")
                    return
                }
            }

            val lowerBody = "$title $fullBody".lowercase()
            val hasStrictSettledVerb = hasStrictSettledTransactionVerb(lowerBody)
            val isOsTaggedPromo = notification.category == Notification.CATEGORY_PROMO ||
                notification.category == Notification.CATEGORY_RECOMMENDATION
            if (isOsTaggedPromo && !hasStrictSettledVerb) {
                Log.d(TAG, "Ignoring OS-tagged promo/recommendation notification from $packageName")
                return
            }

            val hasCurrencyAndAccountHint = (lowerBody.contains("₹") || lowerBody.contains("rs") ||
                lowerBody.contains("inr") || lowerBody.contains("usd") || lowerBody.contains("$")) &&
                (lowerBody.contains("a/c") || lowerBody.contains("account") ||
                    lowerBody.contains("acct") || lowerBody.contains("card") ||
                    lowerBody.contains("bal") ||
                    Regex("""(?:xx|\*\*|x)\d{3,4}\b""").containsMatchIn(lowerBody))

            val isFinancialContent = BankTransactionParser.isFinancialMessage(fullBody, title) ||
                TransactionParser.isFinancialText(fullBody, title) ||
                (hasCurrencyAndAccountHint && hasStrictSettledVerb)

            // Only drop group summaries when they are generic counts (e.g. "3 new messages")
            // without explicit settled financial content.
            if (isGroupSummary && !(isFinancialContent && hasStrictSettledVerb)) {
                Log.d(TAG, "Ignoring non-actionable group summary notification from $packageName")
                return
            }

            val isEmailPkg = isEmailPackage(packageName)
            val isMonitoredPkg = isMonitoredFinancialPackage(packageName)

            // For email apps, only enqueue notifications that actually carry financial content
            // so personal emails and newsletters don't flood the background worker.
            if (isEmailPkg && !isFinancialContent) {
                return
            }

            if (!isMonitoredPkg && !isFinancialContent) {
                if (com.example.BuildConfig.DEBUG &&
                    (packageName.contains("message") || packageName.contains("sms") || packageName.contains("bank") || packageName.contains("pay") || isEmailPkg)
                ) {
                    NotificationRawLogger.logRawNotification(sbn, title, fullBody, isMonitoredPkg, isFinancialContent)
                }
                return
            }

            synchronized(processedNotificationKeys) {
                processedNotificationKeys.add(eventKey)
                while (processedNotificationKeys.size > 200) {
                    val iterator = processedNotificationKeys.iterator()
                    if (iterator.hasNext()) {
                        iterator.next()
                        iterator.remove()
                    }
                }
            }

            if (com.example.BuildConfig.DEBUG) {
                // Print full raw dump to Logcat in debug builds only
                NotificationRawLogger.logRawNotification(sbn, title, fullBody, isMonitoredPkg, isFinancialContent)
                Log.d(TAG, "Intercepted notification from $packageName ($title):\n$fullBody")
            }

            BankSyncManager.enqueueNotification(
                context = context,
                title = title.ifBlank { "Bank Alert" },
                text = fullBody,
                packageName = packageName,
                timestamp = sbn.postTime,
                sbnKey = sbn.key
            )

        } catch (e: Exception) {
            Log.e(TAG, "Error handling notification: ${e.message}", e)
        }
    }

    /**
     * Deep extraction of notification text from standard fields, BigTextStyle, InboxStyle, and
     * MessagingStyle (used by Google Messages, Samsung Messages, WhatsApp, and RCS apps).
     */
    private fun extractAllNotificationText(notification: Notification): Pair<String, String> {
        val extras = notification.extras ?: return Pair("", "")

        val textPieces = mutableListOf<String>()

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
            ?: ""

        extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let { textPieces.add(it) }
        extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let { textPieces.add(it) }
        extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let { textPieces.add(it) }
        extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let { textPieces.add(it) }
        extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let { textPieces.add(it) }
        notification.tickerText?.toString()?.takeIf { it.isNotBlank() }?.let { textPieces.add(it) }

        // InboxStyle line array
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        textLines?.forEach { line ->
            line?.toString()?.takeIf { it.isNotBlank() }?.let { textPieces.add(it) }
        }

        // MessagingStyle messages extraction for Google Messages, RCS, WhatsApp.
        // Prefer the LATEST message in EXTRA_MESSAGES so newly arrived bank alerts in an
        // existing sender thread aren't overshadowed by older messages in the same thread.
        val messagingExtracted = mutableListOf<String>()
        val messagingKeys = listOf(
            Notification.EXTRA_MESSAGES,
            "android.messages"
        )
        for (key in messagingKeys) {
            try {
                val rawObj = extras.get(key) ?: continue
                val items: List<*> = when (rawObj) {
                    is Array<*> -> rawObj.toList()
                    is List<*> -> rawObj
                    else -> listOf(rawObj)
                }

                for (item in items) {
                    if (item == null) continue
                    when (item) {
                        is android.os.Bundle -> {
                            val msgText = item.getCharSequence("text")?.toString() ?: item.getString("text")
                            val msgSender = item.getCharSequence("sender")?.toString() ?: item.getString("sender")
                            if (!msgText.isNullOrBlank()) {
                                messagingExtracted.add(
                                    if (!msgSender.isNullOrBlank()) "$msgSender: $msgText" else msgText
                                )
                            }
                        }
                        is Notification.MessagingStyle.Message -> {
                            val msgText = item.text?.toString()
                            val msgSender = item.senderPerson?.name?.toString() ?: item.sender?.toString()
                            if (!msgText.isNullOrBlank()) {
                                messagingExtracted.add(
                                    if (!msgSender.isNullOrBlank()) "$msgSender: $msgText" else msgText
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error reading messaging extra $key: ${e.message}")
            }
        }

        val latestMessagingBody = messagingExtracted.lastOrNull()?.takeIf { it.isNotBlank() }

        // If MessagingStyle has a clear latest message, return it with title immediately so
        // older SMS messages in the same bank sender thread don't pollute amount/merchant parsing.
        if (latestMessagingBody != null) {
            val freshBody = listOf(title, latestMessagingBody)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString("\n")
            return Pair(title, freshBody)
        }

        // Fallback key-set scan for any hidden text/title fields (Gmail, custom bank apps, OEMs)
        try {
            for (key in extras.keySet()) {
                val value = extras.get(key) ?: continue
                if (key.contains("title", ignoreCase = true) ||
                    key.contains("text", ignoreCase = true) ||
                    key.contains("message", ignoreCase = true) ||
                    key.contains("body", ignoreCase = true) ||
                    key.contains("sub", ignoreCase = true)) {
                    when (value) {
                        is CharSequence -> value.toString().takeIf { it.isNotBlank() }?.let { textPieces.add(it) }
                        is String -> value.takeIf { it.isNotBlank() }?.let { textPieces.add(it) }
                    }
                }
            }
        } catch (e: Exception) {
            // ignore
        }

        val fullBody = listOf(title)
            .plus(textPieces)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n")

        return Pair(title, fullBody)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        // No action needed on removal
    }
}
