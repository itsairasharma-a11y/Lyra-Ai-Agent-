package com.lyra.ai.core.tools.impl

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class GetDeviceStatusTool : LyraTool {
    override val name = "get_device_status"
    override val description = "Read real battery level, charging state, free storage, network status, and Android version."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = emptyList<ToolParameter>()

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult =
        withContext(Dispatchers.IO) {
            val bmIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = bmIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = bmIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
            val status = bmIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL

            val stat = StatFs(Environment.getDataDirectory().path)
            val freeGb = (stat.availableBytes / (1024.0 * 1024.0 * 1024.0))

            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val networkType = runCatching {
                val active = cm.activeNetwork
                val caps = cm.getNetworkCapabilities(active)
                when {
                    caps == null -> "Offline"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
                    else -> "Connected"
                }
            }.getOrDefault("Unknown")

            val summary = "Battery $pct% (${if (charging) "charging" else "discharging"}), Free storage ${"%.1f".format(freeGb)} GB, Network: $networkType, Android ${Build.VERSION.RELEASE}"
            ToolResult(ok = true, summary = summary, output = summary)
        }
}

class SetAlarmTool : LyraTool {
    override val name = "set_alarm"
    override val description = "Set an Android clock alarm using hour (0-23), minute (0-59), and optional label."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("hour", "24-hour format 0-23"),
        ToolParameter("minute", "0-59"),
        ToolParameter("label", "Short alarm label", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val hour = args["hour"]?.toIntOrNull()?.coerceIn(0, 23)
            ?: return ToolResult(false, "Hour invalid hai.")
        val minute = args["minute"]?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val label = args["label"].orEmpty().ifBlank { "LYRA Alarm" }

        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            val timeStr = "%02d:%02d".format(hour, minute)
            ToolResult(true, "Alarm set: $timeStr ($label)")
        }.getOrElse {
            ToolResult(false, "Alarm app nahi khul paya: ${it.message}")
        }
    }
}

class SearchContactsTool : LyraTool {
    override val name = "search_contacts"
    override val description = "Search saved phone contacts by name and return phone numbers."
    override val category = ToolCategory.COMMUNICATION
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("query", "Name or partial name to search")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult =
        withContext(Dispatchers.IO) {
            val query = args["query"]?.trim().orEmpty()
            if (query.isEmpty()) return@withContext ToolResult(false, "Search name khaali hai.")

            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                return@withContext ToolResult(false, "READ_CONTACTS permission missing hai.")
            }

            val matches = mutableListOf<String>()
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            val selectionArgs = arrayOf("%$query%")

            runCatching {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
                )?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    while (cursor.moveToNext() && matches.size < 8) {
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        val num = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                        if (name.isNotBlank() && num.isNotBlank()) {
                            matches.add("$name: $num")
                        }
                    }
                }
            }.onFailure {
                return@withContext ToolResult(false, "Contacts padhne me error: ${it.message}")
            }

            if (matches.isEmpty()) {
                ToolResult(true, "'$query' naam ka koi contact nahi mila.")
            } else {
                val output = matches.joinToString("\n")
                ToolResult(true, "${matches.size} contact mile:\n$output", output)
            }
        }
}

class OpenAppTool : LyraTool {
    override val name = "open_app"
    override val description = "Open an installed app by its name (e.g. YouTube, Settings, Chrome, WhatsApp)."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("app_name", "App display name or package name")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val target = args["app_name"]?.trim().orEmpty()
        if (target.isEmpty()) return ToolResult(false, "App ka naam khaali hai.")

        val pm = context.packageManager
        val directIntent = pm.getLaunchIntentForPackage(target)
        if (directIntent != null) {
            directIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(directIntent)
                ToolResult(true, "$target khol diya.")
            }.getOrElse { ToolResult(false, "App launch fail: ${it.message}") }
        }

        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcherIntent, 0)
        val match = apps.firstOrNull {
            val label = it.loadLabel(pm).toString()
            label.equals(target, ignoreCase = true) ||
                label.contains(target, ignoreCase = true) ||
                it.activityInfo.packageName.contains(target, ignoreCase = true)
        } ?: return ToolResult(false, "'$target' naam ka app phone me nahi mila.")

        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return ToolResult(false, "${match.loadLabel(pm)} launch nahi ho sakta.")
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launch)
            ToolResult(true, "${match.loadLabel(pm)} khol diya.")
        }.getOrElse { ToolResult(false, "App launch fail: ${it.message}") }
    }
}

class DraftSmsTool : LyraTool {
    override val name = "draft_sms"
    override val description = "Prepare an SMS draft in the user's messaging app. NEVER sends automatically."
    override val category = ToolCategory.COMMUNICATION
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("phone", "Recipient phone number"),
        ToolParameter("body", "SMS message text")
    )

    override fun previewAction(args: Map<String, String>): String {
        val phone = args["phone"].orEmpty()
        val body = args["body"].orEmpty()
        return "SMS draft to $phone:\n\"$body\"\n(Tum khud Send dabaoge.)"
    }

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val phone = args["phone"]?.trim().orEmpty()
        val body = args["body"]?.trim().orEmpty()
        if (!isValidPhoneNumber(phone)) return ToolResult(false, "Valid phone number missing ya invalid format hai.")

        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phone)}")).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolResult(true, "SMS draft khol diya ($phone). Send khud tap karo.")
        }.getOrElse {
            ToolResult(false, "SMS app open nahi hua: ${it.message}")
        }
    }
}

class CallPhoneTool : LyraTool {
    override val name = "call_phone"
    override val description = "Call a phone number (uses CALL_PHONE if granted, otherwise opens Dialer)."
    override val category = ToolCategory.COMMUNICATION
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("phone", "Phone number to call")
    )

    override fun previewAction(args: Map<String, String>): String =
        "Call number: ${args["phone"].orEmpty()}"

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val phone = args["phone"]?.trim().orEmpty()
        if (!isValidPhoneNumber(phone)) return ToolResult(false, "Valid phone number missing ya invalid format hai.")

        val hasCallPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:${Uri.encode(phone)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolResult(true, if (hasCallPerm) "Calling $phone" else "Dialer khola: $phone")
        }.getOrElse { ToolResult(false, "Call start fail: ${it.message}") }
    }
}

private val SAFE_PHONE_PATTERN = Regex("^[+0-9#*()\\s-]{3,24}$")

private fun isValidPhoneNumber(phone: String): Boolean =
    phone.isNotBlank() && SAFE_PHONE_PATTERN.matches(phone.trim())
