package dev.simvane.app.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import dev.simvane.core.telco.Operator
import dev.simvane.core.telco.PrefixRouter

/**
 * Hardware SIM / eSIM slot metadata read from Android's [SubscriptionManager].
 */
data class DetectedDeviceSim(
    val subscriptionId: Int,
    val slotIndex: Int,
    val isEmbedded: Boolean,
    val isDefaultData: Boolean,
    val carrierLabel: String,
    val operator: Operator?,
    val phoneNumberHint: String?,
) {
    val slotLabel: String
        get() = if (isEmbedded) "eSIM" else "SIM ${slotIndex + 1}"

    val roleLabel: String
        get() = if (isDefaultData) "Main Data" else if (isEmbedded) "Backup eSIM" else "Backup SIM"
}

data class DeviceSimScanResult(
    val permissionGranted: Boolean,
    val sims: List<DetectedDeviceSim>,
)

interface SimHardwareDetector {
    fun scan(): DeviceSimScanResult
}

object NoOpSimHardwareDetector : SimHardwareDetector {
    override fun scan(): DeviceSimScanResult = DeviceSimScanResult(
        permissionGranted = false,
        sims = emptyList(),
    )
}

/**
 * Reads active physical SIM and eSIM subscriptions on Android API 26+.
 * Gracefully degrades if `READ_PHONE_STATE` has not been granted yet.
 */
class AndroidSimHardwareDetector(
    private val appContext: Context,
) : SimHardwareDetector {

    @SuppressLint("MissingPermission")
    override fun scan(): DeviceSimScanResult {
        val granted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED

        if (!granted) {
            return DeviceSimScanResult(permissionGranted = false, sims = emptyList())
        }

        val subManager = appContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            ?: return DeviceSimScanResult(permissionGranted = true, sims = emptyList())

        val defaultDataSubId = SubscriptionManager.getDefaultDataSubscriptionId()
        val activeList = runCatching { subManager.activeSubscriptionInfoList.orEmpty() }
            .getOrDefault(emptyList())

        val detected = activeList
            .sortedBy { it.simSlotIndex }
            .map { info ->
                val rawCarrier = info.carrierName?.toString()?.trim()
                    .orEmpty()
                    .ifBlank { info.displayName?.toString()?.trim().orEmpty() }
                val phoneHint = extractPhoneNumberHint(subManager, info)
                val operator = inferOperator(info, rawCarrier, phoneHint)
                val isEmbedded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.isEmbedded
                } else {
                    false
                }
                DetectedDeviceSim(
                    subscriptionId = info.subscriptionId,
                    slotIndex = info.simSlotIndex.coerceAtLeast(0),
                    isEmbedded = isEmbedded,
                    isDefaultData = info.subscriptionId == defaultDataSubId,
                    carrierLabel = rawCarrier.ifBlank { operator?.displayName ?: "SIM ${info.simSlotIndex + 1}" },
                    operator = operator,
                    phoneNumberHint = phoneHint,
                )
            }

        return DeviceSimScanResult(permissionGranted = true, sims = detected)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun extractPhoneNumberHint(
        subManager: SubscriptionManager,
        info: SubscriptionInfo,
    ): String? {
        val raw = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                subManager.getPhoneNumber(info.subscriptionId)
            } else {
                info.number
            }
        }.getOrNull()?.trim().orEmpty()
        val digits = raw.filter { it.isDigit() }
        return if (digits.length >= 10) PrefixRouter.normalizeMsisdn(digits) else null
    }

    @Suppress("DEPRECATION")
    private fun inferOperator(
        info: SubscriptionInfo,
        carrierLabel: String,
        phoneHint: String?,
    ): Operator? {
        // 1. Phone prefix is most accurate (distinguishes by.U from Telkomsel)
        if (!phoneHint.isNullOrBlank()) {
            PrefixRouter.detectOperator(phoneHint)?.let { return it }
        }

        val lower = carrierLabel.lowercase()
        when {
            "by.u" in lower || "byu" in lower -> return Operator.BYU
            "telkomsel" in lower || "simpati" in lower || "kartu as" in lower || "halo" in lower -> return Operator.TELKOMSEL
            "indosat" in lower || "im3" in lower || "ioh" in lower || "ooredoo" in lower || "mentari" in lower -> return Operator.IM3
        }

        // 2. Fallback to MCC/MNC (Indonesia MCC = 510)
        val mcc: String
        val mnc: String
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mcc = info.mccString.orEmpty()
            mnc = info.mncString.orEmpty()
        } else {
            mcc = info.mcc.toString()
            mnc = info.mnc.toString().padStart(2, '0')
        }
        if (mcc == "510") {
            return when (mnc) {
                "10" -> Operator.TELKOMSEL
                "01", "21" -> Operator.IM3
                else -> null
            }
        }
        return null
    }
}
