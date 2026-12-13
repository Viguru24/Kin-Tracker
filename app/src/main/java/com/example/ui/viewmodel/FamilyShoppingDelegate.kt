package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import com.example.data.ActivityLog
import com.example.data.FamilyMember
import com.example.data.FamilyRepository
import com.example.data.IdentityUtils
import com.example.data.ShoppingItem
import com.example.ui.CloudSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class FamilyShoppingDelegate(
    private val application: Application,
    private val repository: FamilyRepository,
    private val scope: CoroutineScope,
    private val cloudSyncManager: CloudSyncManager
) {
    fun addShoppingItem(name: String, memberId: String, memberName: String) {
        scope.launch {
            if (name.isBlank()) return@launch
            val cleanKey = name.lowercase().trim()
            val cleanKeyNormalized = cleanKey.replace("[^a-z0-9]".toRegex(), "")
            try {
                val prefs = application.getSharedPreferences("shopping_deletions", Context.MODE_PRIVATE)
                prefs.edit().remove(cleanKey).remove(cleanKeyNormalized).apply()
            } catch (_: Exception) {}

            val item = ShoppingItem(name = name.trim(), addedByMemberId = memberId, addedByMemberName = memberName, timestamp = System.currentTimeMillis())
            repository.insertShoppingItem(item)
            cloudSyncManager.unmarkShoppingItemDeletedInCloud(name.trim())
            repository.insertLog(ActivityLog(memberId = memberId, memberName = memberName, actionText = "added '$name' to the shopping list", iconName = "check_in"))
        }
    }

    fun toggleShoppingItem(item: ShoppingItem) {
        scope.launch {
            val updated = item.copy(isChecked = !item.isChecked, timestamp = System.currentTimeMillis())
            repository.updateShoppingItem(updated)
            val action = if (updated.isChecked) "marked '${item.name}' as purchased" else "marked '${item.name}' as active"
            repository.insertLog(ActivityLog(memberId = "system", memberName = "Shopping List", actionText = action, iconName = "check_in"))
        }
    }

    fun deleteShoppingItem(item: ShoppingItem) {
        scope.launch {
            val cleanKey = item.name.lowercase().trim()
            val cleanKeyNormalized = cleanKey.replace("[^a-z0-9]".toRegex(), "")
            try {
                val prefs = application.getSharedPreferences("shopping_deletions", Context.MODE_PRIVATE)
                prefs.edit()
                    .putLong(cleanKey, System.currentTimeMillis())
                    .putLong(cleanKeyNormalized, System.currentTimeMillis())
                    .apply()
            } catch (_: Exception) {}

            val allItems = repository.getShoppingItemsOnce()
            for (i in allItems) {
                val iNorm = i.name.lowercase().replace("[^a-z0-9]".toRegex(), "").trim()
                if (i.id == item.id || iNorm == cleanKeyNormalized || i.name.equals(item.name, ignoreCase = true)) {
                    repository.deleteShoppingItem(i)
                }
            }

            cloudSyncManager.removeShoppingItemFromCloud(item.name)
            repository.insertLog(ActivityLog(memberId = "system", memberName = "Shopping List", actionText = "removed '${item.name}' from the shopping list", iconName = "away"))
        }
    }
}

internal fun deduplicateAndSortFamilyMembers(
    list: List<FamilyMember>,
    myNameStr: String,
    myUuidStr: String
): List<FamilyMember> {
    val myCanonicalKey = IdentityUtils.getCanonicalPersonKey(myNameStr, myUuidStr)
    val myCloudIdVal = "device_" + myNameStr.lowercase().replace("\\s".toRegex(), "") + "_" + myUuidStr

    val hasMe = list.any { it.id == "me" }
    val filtered = list.filter { m ->
        if (m.id == "me") return@filter true
        if (hasMe) {
            if (m.id == myCloudIdVal || (myUuidStr.length >= 4 && m.id.endsWith("_$myUuidStr"))) return@filter false
            if (IdentityUtils.getCanonicalPersonKey(m.name, m.id) == myCanonicalKey) return@filter false
        }
        true
    }

    val seenCanonicalKeys = mutableSetOf<String>()
    val deduped = mutableListOf<FamilyMember>()

    filtered.firstOrNull { it.id == "me" }?.let { meMember ->
        seenCanonicalKeys.add(myCanonicalKey)
        deduped.add(meMember)
    }

    val sortedList = filtered.sortedWith(
        compareByDescending<FamilyMember> { it.id.startsWith("device_") }
            .thenByDescending { m ->
                val isSecondaryTab = m.name.contains("tab", ignoreCase = true) ||
                    m.name.contains("tablet", ignoreCase = true) ||
                    m.name.contains("ipad", ignoreCase = true) ||
                    m.id.contains("tab", ignoreCase = true)
                !isSecondaryTab
            }
            .thenByDescending { it.lastActive }
    )
    for (m in sortedList) {
        if (m.id == "me") continue
        val key = IdentityUtils.getCanonicalPersonKey(m.name, m.id)
        if (seenCanonicalKeys.add(key)) deduped.add(m)
    }
    return deduped
}
