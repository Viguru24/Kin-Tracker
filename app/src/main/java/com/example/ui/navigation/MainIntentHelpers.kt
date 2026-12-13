package com.example.ui.navigation

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.FamilyMember
import com.example.data.GeoUtils

internal fun openWhatsAppForMember(
    context: Context,
    member: FamilyMember,
    onFeedback: (String) -> Unit
) {
    val phone = member.phoneNumber
    if (phone.isBlank()) {
        onFeedback("No phone number set for ${member.name}. Set it in Settings.")
        return
    }
    val cleanPhone = GeoUtils.sanitizePhoneNumber(phone).trimStart('+')
    val url = "https://wa.me/$cleanPhone"
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        intent.setPackage("com.whatsapp")
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                intent.setPackage("com.whatsapp.w4b")
                context.startActivity(intent)
            } catch (_: Exception) {
                intent.setPackage(null)
                context.startActivity(intent)
            }
        }
    } catch (_: Exception) {
        onFeedback("Could not open WhatsApp link.")
    }
}

internal fun openGoogleMapsForMember(
    context: Context,
    member: FamilyMember,
    onSelectMember: (String) -> Unit,
    onFeedback: (String) -> Unit
) {
    if (member.x == 0.0 && member.y == 0.0) {
        onFeedback("No GPS coordinates available for ${member.name}")
        return
    }
    onSelectMember(member.id)
    val cleanName = member.name.replace(
        Regex("\\s*\\((You|Wife|Dad|Mama|Daughter|Older Daughter|Younger Daughter)\\)", RegexOption.IGNORE_CASE),
        ""
    ).trim()
    val gmmIntentUri = Uri.parse("geo:${member.y},${member.x}?q=${member.y},${member.x}(${Uri.encode(cleanName)})")
    val mapIntent = Intent(Intent.ACTION_VIEW, gmmIntentUri).apply {
        setPackage("com.google.android.apps.maps")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(mapIntent)
    } catch (_: Exception) {
        val webUri = Uri.parse("https://www.google.com/maps/search/?api=1&query=${member.y},${member.x}")
        try {
            val webIntent = Intent(Intent.ACTION_VIEW, webUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(webIntent)
        } catch (_: Exception) {
            onFeedback("Could not open Google Maps.")
        }
    }
}
