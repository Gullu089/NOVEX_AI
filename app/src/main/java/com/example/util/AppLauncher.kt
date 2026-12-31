package com.example.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings

data class ActionResult(
    val confirmed: Boolean,
    val messageEn: String,
    val messageNe: String,
    val fallbackUsed: Boolean = false
)

/**
 * Safely launches Android apps, websites, searches, navigation, share sheets,
 * and clipboard copies using official Android Intents and PackageManager verification.
 * Never claims an app opened unless Android confirms startActivity succeeded.
 */
class AppLauncher(private val context: Context) {

    private data class AppSpec(
        val displayName: String,
        val packages: List<String>,
        val playStorePackage: String,
        val webFallback: String
    )

    private val appSpecs = mapOf(
        "youtube" to AppSpec(
            "YouTube",
            listOf("com.google.android.youtube"),
            "com.google.android.youtube",
            "https://www.youtube.com"
        ),
        "facebook" to AppSpec(
            "Facebook",
            listOf("com.facebook.katana", "com.facebook.lite"),
            "com.facebook.katana",
            "https://www.facebook.com"
        ),
        "tiktok" to AppSpec(
            "TikTok",
            listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
            "com.zhiliaoapp.musically",
            "https://www.tiktok.com"
        ),
        "instagram" to AppSpec(
            "Instagram",
            listOf("com.instagram.android"),
            "com.instagram.android",
            "https://www.instagram.com"
        ),
        "chrome" to AppSpec(
            "Chrome",
            listOf("com.android.chrome"),
            "com.android.chrome",
            "https://www.google.com"
        ),
        "maps" to AppSpec(
            "Google Maps",
            listOf("com.google.android.apps.maps"),
            "com.google.android.apps.maps",
            "https://maps.google.com"
        )
    )

    fun openApp(appKey: String): ActionResult {
        return when (appKey) {
            "settings" -> startIntentVerified(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                "Settings",
                "सेटिङ्स"
            )
            "camera" -> startIntentVerified(
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                "Camera",
                "क्यामेरा"
            )
            "gallery" -> openGallery()
            else -> {
                val spec = appSpecs[appKey] ?: return ActionResult(
                    confirmed = false,
                    messageEn = "I do not recognize that application.",
                    messageNe = "मैले त्यो एप चिन्न सकिन।"
                )
                openPackageOrFallback(spec)
            }
        }
    }

    private fun openGallery(): ActionResult {
        val galleryIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_GALLERY)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartActivity(galleryIntent)) {
            return ActionResult(
                confirmed = true,
                messageEn = "Opening Gallery.",
                messageNe = "ग्यालेरी खोल्दै छु।"
            )
        }
        val photosPackages = listOf("com.google.android.apps.photos", "com.sec.android.gallery3d")
        val pm = context.packageManager
        for (pkg in photosPackages) {
            val intent = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent != null && tryStartActivity(intent)) {
                return ActionResult(
                    confirmed = true,
                    messageEn = "Opening Gallery.",
                    messageNe = "ग्यालेरी खोल्दै छु।"
                )
            }
        }
        return ActionResult(
            confirmed = false,
            messageEn = "No supported gallery application was found on this device.",
            messageNe = "यो डिभाइसमा ग्यालेरी एप भेटिएन।"
        )
    }

    private fun openPackageOrFallback(spec: AppSpec): ActionResult {
        val pm = context.packageManager
        for (pkg in spec.packages) {
            val launchIntent = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launchIntent != null && tryStartActivity(launchIntent)) {
                return ActionResult(
                    confirmed = true,
                    messageEn = "Opening ${spec.displayName}.",
                    messageNe = "${spec.displayName} खोल्दै छु।"
                )
            }
        }

        // Not installed -> try Play Store page
        val storeIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=${spec.playStorePackage}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (tryStartActivity(storeIntent)) {
            return ActionResult(
                confirmed = true,
                fallbackUsed = true,
                messageEn = "${spec.displayName} is not installed. Opening its Play Store page.",
                messageNe = "${spec.displayName} इन्स्टल गरिएको छैन। प्ले स्टोर पेज खोल्दै छु।"
            )
        }

        // Final fallback -> official website
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(spec.webFallback))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (tryStartActivity(webIntent)) {
            return ActionResult(
                confirmed = true,
                fallbackUsed = true,
                messageEn = "${spec.displayName} is not installed. Opening its official website.",
                messageNe = "${spec.displayName} इन्स्टल गरिएको छैन। आधिकारिक वेबसाइट खोल्दै छु।"
            )
        }

        return ActionResult(
            confirmed = false,
            messageEn = "Android could not confirm opening ${spec.displayName}.",
            messageNe = "एन्ड्रोइडले ${spec.displayName} खोल्न पुष्टि गर्न सकेन।"
        )
    }

    fun openWebsite(rawUrl: String): ActionResult {
        val parsed = runCatching { Uri.parse(rawUrl.trim()) }.getOrNull()
        val scheme = parsed?.scheme?.lowercase()
        if (parsed == null || (scheme != "https" && scheme != "http") || parsed.host.isNullOrBlank()) {
            return ActionResult(
                confirmed = false,
                messageEn = "That website address is invalid.",
                messageNe = "त्यो वेबसाइट ठेगाना मान्य छैन।"
            )
        }
        val intent = Intent(Intent.ACTION_VIEW, parsed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (tryStartActivity(intent)) {
            ActionResult(
                confirmed = true,
                messageEn = "Opening ${parsed.host}.",
                messageNe = "${parsed.host} खोल्दै छु।"
            )
        } else {
            ActionResult(
                confirmed = false,
                messageEn = "No browser was available to open that website.",
                messageNe = "वेबसाइट खोल्न कुनै ब्राउजर उपलब्ध छैन।"
            )
        }
    }

    fun searchGoogle(query: String): ActionResult {
        val encoded = Uri.encode(query.trim())
        val url = "https://www.google.com/search?q=$encoded"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (tryStartActivity(intent)) {
            ActionResult(
                confirmed = true,
                messageEn = "Searching Google for \"$query\".",
                messageNe = "गुगलमा \"$query\" खोज्दै छु।"
            )
        } else {
            ActionResult(
                confirmed = false,
                messageEn = "Could not open Google Search.",
                messageNe = "गुगल खोज खोल्न सकिएन।"
            )
        }
    }

    fun openMaps(destination: String): ActionResult {
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(destination.trim())}")
        val mapsIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartActivity(mapsIntent)) {
            return ActionResult(
                confirmed = true,
                messageEn = "Opening Google Maps for $destination.",
                messageNe = "$destination को लागि गुगल म्याप्स खोल्दै छु।"
            )
        }
        return openWebsite("https://www.google.com/maps/search/?api=1&query=${Uri.encode(destination.trim())}")
    }

    fun openCoordinatesOnMap(lat: Double, lon: Double, label: String): ActionResult {
        val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(label)})")
        val mapsIntent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (tryStartActivity(mapsIntent)) {
            ActionResult(
                confirmed = true,
                messageEn = "Opening current location on Maps.",
                messageNe = "म्याप्समा हालको स्थान खोल्दै छु।"
            )
        } else {
            openWebsite("https://www.google.com/maps/search/?api=1&query=$lat,$lon")
        }
    }

    fun shareText(text: String): ActionResult {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(shareIntent, "Share via NOVEX")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (tryStartActivity(chooser)) {
            ActionResult(
                confirmed = true,
                messageEn = "Share sheet opened.",
                messageNe = "सेयर मेनु खोलियो।"
            )
        } else {
            ActionResult(
                confirmed = false,
                messageEn = "Unable to open share menu.",
                messageNe = "सेयर मेनु खोल्न सकिएन।"
            )
        }
    }

    fun copyText(text: String): ActionResult {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return ActionResult(
                confirmed = false,
                messageEn = "Clipboard service is unavailable.",
                messageNe = "क्लिपबोर्ड सेवा उपलब्ध छैन।"
            )
        clipboard.setPrimaryClip(ClipData.newPlainText("NOVEX", text))
        return ActionResult(
            confirmed = true,
            messageEn = "Copied to clipboard.",
            messageNe = "क्लिपबोर्डमा कपी गरियो।"
        )
    }

    private fun startIntentVerified(intent: Intent, nameEn: String, nameNe: String): ActionResult {
        return if (tryStartActivity(intent)) {
            ActionResult(
                confirmed = true,
                messageEn = "Opening $nameEn.",
                messageNe = "$nameNe खोल्दै छु।"
            )
        } else {
            ActionResult(
                confirmed = false,
                messageEn = "Android could not confirm opening $nameEn.",
                messageNe = "एन्ड्रोइडले $nameNe खोल्न पुष्टि गर्न सकेन।"
            )
        }
    }

    private fun tryStartActivity(intent: Intent): Boolean {
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
